let currentTabHost = "";
let currentTabUrl = "";
let currentSettings = {};
let lastDiffMode = false;

function sendBg(payload) {
  return new Promise((resolve) => {
    chrome.runtime.sendMessage(payload, (resp) => {
      if (chrome.runtime.lastError) {
        resolve({ ok: false, error: chrome.runtime.lastError.message });
      } else {
        resolve(resp || { ok: false, error: "Empty response" });
      }
    });
  });
}

async function rpc(method, params = {}) {
  const res = await sendBg({ type: "RPC", method, params });
  updateConnectionBadge(res.transport || (res.ok ? "http" : "offline"), res.ok ? null : res.error);
  if (!res.ok) {
    throw new Error(res.error || "RPC call failed");
  }
  return res.result;
}

function showToast(msg) {
  const el = document.getElementById("toast");
  el.textContent = msg;
  el.classList.add("visible");
  clearTimeout(showToast._timer);
  showToast._timer = setTimeout(() => el.classList.remove("visible"), 2600);
}

function updateConnectionBadge(transport, errMsg) {
  const pill = document.getElementById("connPill");
  const label = document.getElementById("connLabel");
  pill.classList.remove("ok", "warn", "err", "info");
  if (transport === "native") {
    pill.classList.add("ok");
    label.textContent = "Native RPC";
  } else if (transport === "http") {
    pill.classList.add("info");
    label.textContent = "HTTP RPC";
  } else {
    pill.classList.add("err");
    label.textContent = "Offline";
    if (errMsg) pill.title = errMsg;
  }
}

function escapeHtml(str) {
  return String(str ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function populateActiveTabDefaults() {
  return new Promise((resolve) => {
    chrome.tabs.query({ active: true, currentWindow: true }, (tabs) => {
      const urlStr = tabs?.[0]?.url || "";
      currentTabUrl = urlStr;
      try {
        const parsed = new URL(urlStr);
        currentTabHost = parsed.host;
        document.getElementById("tabHostHint").textContent = parsed.host || "Active tab";
        const urlField = document.getElementById("mockUrl");
        if (!urlField.value) {
          urlField.value = `${parsed.host}${parsed.pathname || "/"}`;
        }
      } catch (_e) {
        document.getElementById("tabHostHint").textContent = "Desktop RPC";
      }
      resolve();
    });
  });
}

async function refreshAll() {
  const settingsResp = await sendBg({ type: "GET_SETTINGS" });
  if (settingsResp.ok && settingsResp.settings) {
    currentSettings = settingsResp.settings;
    document.getElementById("cfgTransport").value = currentSettings.transport || "auto";
    document.getElementById("cfgRpcUrl").value = currentSettings.rpcUrl || "http://127.0.0.1:9090/api/rpc";
    document.getElementById("chkChromeProxy").checked = Boolean(currentSettings.proxyEnabled);
    document.getElementById("chkSyncDnr").checked = currentSettings.syncDnr !== false;
  }

  try {
    const [status, mocks, headers] = await Promise.all([
      rpc("system.status"),
      rpc("mocks.list"),
      rpc("headers.list"),
    ]);

    document.getElementById("proxyPortLabel").textContent = String(status.proxyPort || 4272);
    document.getElementById("selWorkMode").value = status.workMode || "normal";
    lastDiffMode = Boolean(status.diffMode);
    document.getElementById("btnToggleDiff").textContent = `Diff: ${lastDiffMode ? "On" : "Off"}`;

    if (currentSettings.proxyPort !== status.proxyPort && status.proxyPort) {
      currentSettings.proxyPort = status.proxyPort;
    }

    renderGroupsAndMocks(mocks);
    renderHeaderRules(headers.rules || []);
    await refreshFlows();
  } catch (err) {
    showToast(`Cannot reach Kokako: ${err.message}`);
  }
}

function renderGroupsAndMocks(mocks) {
  const sel = document.getElementById("activeGroupSelect");
  const groups = mocks.groups || [];
  sel.innerHTML = `<option value="">-- Deactivate Group --</option>`;
  for (const g of groups) {
    const opt = document.createElement("option");
    opt.value = g.id;
    opt.textContent = `${g.name} (${g.childCount})`;
    if (g.id === mocks.activatedGroupId) opt.selected = true;
    sel.appendChild(opt);
  }

  const listEl = document.getElementById("tempMockList");
  const temps = mocks.tempMocks || [];
  if (!temps.length) {
    listEl.innerHTML = `<div class="empty">No temporary mocks yet. Use the form above or capture a flow.</div>`;
    return;
  }

  listEl.innerHTML = temps
    .map(
      (item) => `
      <div class="list-item">
        <div class="item-main">
          <div class="item-title">${escapeHtml(item.name)}</div>
          <div class="item-sub">
            <span class="badge badge-code">${item.data?.response?.code || 200}</span>
            ${escapeHtml(item.data?.request?.method || "ANY")} ${escapeHtml(item.data?.request?.url || "")}
          </div>
        </div>
        <div class="item-actions">
          <input type="checkbox" data-action="toggle-mock" data-id="${escapeHtml(item.id)}" ${item.enabled ? "checked" : ""} />
          <button class="btn btn-sm btn-danger" data-action="delete-mock" data-id="${escapeHtml(item.id)}" type="button">✕</button>
        </div>
      </div>`,
    )
    .join("");
}

function renderHeaderRules(rules) {
  document.getElementById("hdrCountPill").textContent = `${rules.length} rule${rules.length === 1 ? "" : "s"}`;
  const listEl = document.getElementById("headerRuleList");
  if (!rules.length) {
    listEl.innerHTML = `<div class="empty">No header rules configured. Add a rule above.</div>`;
    return;
  }

  listEl.innerHTML = rules
    .map((r) => {
      const targetBadge = r.target === "RESPONSE" ? "badge-resp" : "badge-req";
      const opText = r.operation === "REMOVE" ? "REMOVE" : `${r.operation}: ${r.headerValue}`;
      return `
        <div class="list-item">
          <div class="item-main">
            <div class="item-title">
              <span class="badge ${targetBadge}">${escapeHtml(r.target)}</span>
              ${escapeHtml(r.headerName)}
            </div>
            <div class="item-sub">${escapeHtml(opText)} • url: ${escapeHtml(r.urlPattern)}</div>
          </div>
          <div class="item-actions">
            <input type="checkbox" data-action="toggle-hdr" data-id="${escapeHtml(r.id)}" ${r.enabled ? "checked" : ""} />
            <button class="btn btn-sm btn-danger" data-action="delete-hdr" data-id="${escapeHtml(r.id)}" type="button">✕</button>
          </div>
        </div>`;
    })
    .join("");
}

async function refreshFlows() {
  const hostOnly = document.getElementById("chkHostOnly").checked;
  const params = { limit: 35 };
  if (hostOnly && currentTabHost) {
    params.host = currentTabHost;
  }
  const data = await rpc("flows.list", params);
  const flows = data.flows || [];
  const listEl = document.getElementById("flowList");
  if (!flows.length) {
    listEl.innerHTML = `<div class="empty">No captured flows match the current filter.</div>`;
    return;
  }

  listEl.innerHTML = flows
    .map(
      (f) => `
      <div class="list-item">
        <div class="item-main">
          <div class="item-title">
            <span class="badge badge-code">${f.statusCode || 0}</span>
            <span class="badge ${f.source === "mock" ? "badge-req" : "badge-resp"}">${escapeHtml(f.source)}</span>
            ${escapeHtml(f.method)} ${escapeHtml(f.path || "/")}
          </div>
          <div class="item-sub">${escapeHtml(f.host)} • ${f.durationMs || 0}ms</div>
        </div>
        <div class="item-actions">
          <button class="btn btn-sm" data-action="mock-flow" data-id="${escapeHtml(f.id)}" type="button">Mock</button>
          <button class="btn btn-sm" data-action="excl-host" data-host="${escapeHtml(f.host)}" type="button">Excl</button>
        </div>
      </div>`,
    )
    .join("");
}

function setupEventHandlers() {
  // Tabs
  document.querySelectorAll(".tab-btn").forEach((btn) => {
    btn.addEventListener("click", () => {
      document.querySelectorAll(".tab-btn").forEach((b) => b.classList.remove("active"));
      document.querySelectorAll(".tab-panel").forEach((p) => p.classList.remove("active"));
      btn.classList.add("active");
      document.getElementById(`tab-${btn.dataset.tab}`).classList.add("active");
    });
  });

  document.getElementById("btnUseCurrentUrl").addEventListener("click", () => {
    if (!currentTabUrl) return;
    try {
      const u = new URL(currentTabUrl);
      document.getElementById("mockUrl").value = `${u.host}${u.pathname}`;
    } catch (_e) {
      document.getElementById("mockUrl").value = currentTabUrl;
    }
  });

  document.getElementById("btnFormatBody").addEventListener("click", () => {
    const area = document.getElementById("mockBody");
    try {
      area.value = JSON.stringify(JSON.parse(area.value), null, 2);
    } catch (e) {
      showToast(`Invalid JSON body: ${e.message}`);
    }
  });

  document.getElementById("btnCreateMock").addEventListener("click", async () => {
    const urlPattern = document.getElementById("mockUrl").value.trim();
    if (!urlPattern) {
      showToast("Enter a URL pattern or regex");
      return;
    }
    let responseHeaders = { "Content-Type": "application/json" };
    try {
      const rawHdrs = document.getElementById("mockRespHeaders").value.trim();
      if (rawHdrs) responseHeaders = JSON.parse(rawHdrs);
    } catch (e) {
      showToast(`Invalid Response Headers JSON: ${e.message}`);
      return;
    }

    try {
      await rpc("mocks.create", {
        mode: document.getElementById("mockTarget").value,
        method: document.getElementById("mockMethod").value,
        urlPattern,
        statusCode: Number(document.getElementById("mockStatus").value) || 200,
        responseHeaders,
        responseBody: document.getElementById("mockBody").value,
      });
      showToast("Mock created in Kokako");
      await refreshAll();
    } catch (err) {
      showToast(err.message);
    }
  });

  document.getElementById("activeGroupSelect").addEventListener("change", async (e) => {
    try {
      await rpc("mocks.activateGroup", { id: e.target.value || null });
      showToast(e.target.value ? "Activated mock group" : "Deactivated mock group");
      await refreshAll();
    } catch (err) {
      showToast(err.message);
    }
  });

  document.getElementById("tempMockList").addEventListener("click", async (e) => {
    const target = e.target;
    const action = target.dataset?.action;
    const id = target.dataset?.id;
    if (!action || !id) return;
    try {
      if (action === "toggle-mock") {
        await rpc("mocks.toggleTemp", { id });
      } else if (action === "delete-mock") {
        await rpc("mocks.deleteTemp", { id });
        showToast("Deleted temporary mock");
      }
      await refreshAll();
    } catch (err) {
      showToast(err.message);
    }
  });

  document.getElementById("btnHeaderHostWildcard").addEventListener("click", () => {
    if (currentTabHost) {
      document.getElementById("hdrUrl").value = `*${currentTabHost}*`;
    }
  });

  document.querySelectorAll(".chip[data-hname]").forEach((chip) => {
    chip.addEventListener("click", () => {
      document.getElementById("hdrName").value = chip.dataset.hname;
      document.getElementById("hdrValue").value = chip.dataset.hval;
      document.getElementById("hdrTarget").value = chip.dataset.target || "REQUEST";
      document.getElementById("hdrOp").value = "SET";
    });
  });

  document.getElementById("btnAddHeader").addEventListener("click", async () => {
    const headerName = document.getElementById("hdrName").value.trim();
    if (!headerName) {
      showToast("Header name is required");
      return;
    }
    try {
      await rpc("headers.upsert", {
        target: document.getElementById("hdrTarget").value,
        operation: document.getElementById("hdrOp").value,
        urlPattern: document.getElementById("hdrUrl").value.trim() || "*",
        headerName,
        headerValue: document.getElementById("hdrValue").value,
        enabled: true,
      });
      document.getElementById("hdrName").value = "";
      document.getElementById("hdrValue").value = "";
      showToast(`Saved header rule for ${headerName}`);
      await refreshAll();
    } catch (err) {
      showToast(err.message);
    }
  });

  document.getElementById("headerRuleList").addEventListener("click", async (e) => {
    const target = e.target;
    const action = target.dataset?.action;
    const id = target.dataset?.id;
    if (!action || !id) return;
    try {
      if (action === "toggle-hdr") {
        await rpc("headers.toggle", { id });
      } else if (action === "delete-hdr") {
        await rpc("headers.delete", { id });
        showToast("Deleted header rule");
      }
      await refreshAll();
    } catch (err) {
      showToast(err.message);
    }
  });

  document.getElementById("chkHostOnly").addEventListener("change", () => refreshFlows());
  document.getElementById("btnRefreshFlows").addEventListener("click", () => refreshFlows());
  document.getElementById("btnClearFlows").addEventListener("click", async () => {
    await rpc("flows.clear");
    showToast("Cleared flows");
    await refreshAll();
  });

  document.getElementById("flowList").addEventListener("click", async (e) => {
    const btn = e.target;
    const action = btn.dataset?.action;
    if (action === "mock-flow") {
      try {
        await rpc("mocks.createFromFlow", { flowId: btn.dataset.id, mode: "temp" });
        showToast("Created Temp Mock from flow");
        await refreshAll();
      } catch (err) {
        showToast(err.message);
      }
    } else if (action === "excl-host") {
      try {
        await rpc("exclusions.add", { pattern: btn.dataset.host, note: "Added from Chrome" });
        showToast(`Excluded ${btn.dataset.host}`);
      } catch (err) {
        showToast(err.message);
      }
    }
  });

  document.getElementById("btnSaveConn").addEventListener("click", async () => {
    const transport = document.getElementById("cfgTransport").value;
    const rpcUrl = document.getElementById("cfgRpcUrl").value.trim() || "http://127.0.0.1:9090/api/rpc";
    const resp = await sendBg({
      type: "SAVE_SETTINGS",
      settings: { transport, rpcUrl },
    });
    updateConnectionBadge(resp.transport || "offline", resp.lastNativeError);
    if (resp.transport && resp.transport !== "offline") {
      showToast(`Connected via ${resp.transport.toUpperCase()} RPC`);
      await refreshAll();
    } else {
      showToast(resp.lastNativeError || "Could not connect to Kokako");
    }
  });

  document.getElementById("chkChromeProxy").addEventListener("change", async (e) => {
    const enabled = e.target.checked;
    const port = Number(document.getElementById("proxyPortLabel").textContent) || 4272;
    await sendBg({ type: "SET_PROXY", enabled, host: "127.0.0.1", port });
    showToast(enabled ? `Chrome proxy set to 127.0.0.1:${port}` : "Chrome system proxy restored");
  });

  document.getElementById("chkSyncDnr").addEventListener("change", async (e) => {
    const resp = await sendBg({ type: "SAVE_SETTINGS", settings: { syncDnr: e.target.checked } });
    showToast(e.target.checked ? "Chrome DNR header mirror enabled" : "Chrome DNR header mirror disabled");
    if (!resp.ok) showToast(resp.error);
  });

  document.getElementById("selWorkMode").addEventListener("change", async (e) => {
    try {
      await rpc("proxy.setMode", { workMode: e.target.value });
      showToast(`Work mode: ${e.target.value}`);
    } catch (err) {
      showToast(err.message);
    }
  });

  document.getElementById("btnToggleDiff").addEventListener("click", async () => {
    try {
      const next = !lastDiffMode;
      await rpc("proxy.setMode", { diffMode: next });
      lastDiffMode = next;
      document.getElementById("btnToggleDiff").textContent = `Diff: ${next ? "On" : "Off"}`;
      showToast(next ? "Diff mode enabled" : "Diff mode disabled");
    } catch (err) {
      showToast(err.message);
    }
  });

  const extId = chrome.runtime.id;
  document.getElementById("extIdText").textContent = extId;
  document.getElementById("installCmdInput").value = `./chrome-extension/native-host/install-native-host.sh ${extId}`;
  document.getElementById("btnCopyInstallCmd").addEventListener("click", async () => {
    const text = document.getElementById("installCmdInput").value;
    await navigator.clipboard.writeText(text);
    showToast("Copied Native Host install command");
  });
}

document.addEventListener("DOMContentLoaded", async () => {
  setupEventHandlers();
  await populateActiveTabDefaults();
  await refreshAll();
});
