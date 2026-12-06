import { DEFAULT_RPC_URL, KokakoRpcClient } from "./rpc-client.js";
import { syncHeaderRulesToChromeDnr } from "./dnr-sync.js";

const DEFAULT_SETTINGS = {
  transport: "auto",
  rpcUrl: DEFAULT_RPC_URL,
  proxyEnabled: false,
  proxyHost: "127.0.0.1",
  proxyPort: 4272,
  bypassList: ["<-loopback>", "127.0.0.1", "localhost"],
  syncDnr: true,
};

const rpcClient = new KokakoRpcClient();

async function loadSettings() {
  const stored = await chrome.storage.local.get("kokakoSettings");
  return { ...DEFAULT_SETTINGS, ...(stored?.kokakoSettings || {}) };
}

async function saveSettings(partial) {
  const current = await loadSettings();
  const next = { ...current, ...partial };
  await chrome.storage.local.set({ kokakoSettings: next });
  rpcClient.configure({ transport: next.transport, rpcUrl: next.rpcUrl });
  return next;
}

async function applyChromeProxy(settings) {
  if (!chrome.proxy?.settings) return;
  if (!settings.proxyEnabled) {
    await chrome.proxy.settings.clear({ scope: "regular" });
    return;
  }
  const port = Number(settings.proxyPort) || 4272;
  const host = settings.proxyHost || "127.0.0.1";
  const bypassList = Array.isArray(settings.bypassList) && settings.bypassList.length
    ? settings.bypassList
    : DEFAULT_SETTINGS.bypassList;

  await chrome.proxy.settings.set({
    scope: "regular",
    value: {
      mode: "fixed_servers",
      rules: {
        singleProxy: { scheme: "http", host, port },
        bypassList,
      },
    },
  });
}

async function updateBadgeAndDnr(settings) {
  try {
    const [status, mocks, headers] = await Promise.all([
      rpcClient.getStatus(),
      rpcClient.listMocks(),
      rpcClient.listHeaderRules(),
    ]);
    const activeTempMocks = (mocks.tempMocks || []).filter((m) => m.enabled).length;
    const activeHeaders = (headers.rules || []).filter((r) => r.enabled).length;
    const totalActive = activeTempMocks + activeHeaders;

    await chrome.action.setBadgeText({ text: totalActive > 0 ? String(totalActive) : "" });
    await chrome.action.setBadgeBackgroundColor({ color: "#6366F1" });

    await syncHeaderRulesToChromeDnr(headers.rules || [], settings.syncDnr !== false);
    return { status, transport: rpcClient.lastTransport };
  } catch (_err) {
    await chrome.action.setBadgeText({ text: "!" });
    await chrome.action.setBadgeBackgroundColor({ color: "#EF4444" });
    return { status: null, transport: "offline" };
  }
}

async function init() {
  const settings = await loadSettings();
  rpcClient.configure({ transport: settings.transport, rpcUrl: settings.rpcUrl });
  await applyChromeProxy(settings);
  await updateBadgeAndDnr(settings);
}

chrome.runtime.onInstalled.addListener(() => {
  init();
});

chrome.runtime.onStartup.addListener(() => {
  init();
});

chrome.runtime.onMessage.addListener((message, _sender, sendResponse) => {
  (async () => {
    const settings = await loadSettings();
    rpcClient.configure({ transport: settings.transport, rpcUrl: settings.rpcUrl });

    switch (message?.type) {
      case "GET_SETTINGS": {
        sendResponse({
          ok: true,
          settings,
          transport: rpcClient.lastTransport,
          lastNativeError: rpcClient.lastNativeError,
        });
        break;
      }

      case "SAVE_SETTINGS": {
        const next = await saveSettings(message.settings || {});
        if (typeof message.settings?.proxyEnabled === "boolean" || message.settings?.proxyPort || message.settings?.proxyHost) {
          await applyChromeProxy(next);
        }
        const badgeState = await updateBadgeAndDnr(next);
        sendResponse({
          ok: true,
          settings: next,
          transport: badgeState.transport,
          lastNativeError: rpcClient.lastNativeError,
        });
        break;
      }

      case "SET_PROXY": {
        const next = await saveSettings({
          proxyEnabled: Boolean(message.enabled),
          proxyHost: message.host || settings.proxyHost,
          proxyPort: Number(message.port) || settings.proxyPort,
        });
        await applyChromeProxy(next);
        sendResponse({ ok: true, settings: next });
        break;
      }

      case "SYNC_DNR": {
        const headers = await rpcClient.listHeaderRules();
        const res = await syncHeaderRulesToChromeDnr(headers.rules || [], settings.syncDnr !== false);
        sendResponse({ ok: true, result: res, transport: rpcClient.lastTransport });
        break;
      }

      case "RPC": {
        const result = await rpcClient.call(message.method, message.params || {});
        if (
          message.method === "headers.upsert" ||
          message.method === "headers.toggle" ||
          message.method === "headers.delete" ||
          message.method === "mocks.create" ||
          message.method === "mocks.createFromFlow" ||
          message.method === "mocks.toggleTemp" ||
          message.method === "mocks.deleteTemp"
        ) {
          await updateBadgeAndDnr(settings);
        }
        sendResponse({
          ok: true,
          result,
          transport: rpcClient.lastTransport,
          lastNativeError: rpcClient.lastNativeError,
        });
        break;
      }

      default:
        sendResponse({ ok: false, error: `Unknown message type: ${message?.type}` });
    }
  })().catch((err) => {
    sendResponse({
      ok: false,
      error: err?.message || String(err),
      transport: rpcClient.lastTransport,
      lastNativeError: rpcClient.lastNativeError,
    });
  });
  return true;
});
