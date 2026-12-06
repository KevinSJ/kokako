import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";

import { buildDnrRulesFromHeaderRules, syncHeaderRulesToChromeDnr } from "../src/dnr-sync.js";
import { KokakoRpcClient, NATIVE_HOST_NAME } from "../src/rpc-client.js";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const extRoot = path.resolve(__dirname, "..");

test("manifest.json is valid MV3 with required permissions, icons, popup, and devtools", () => {
  const manifest = JSON.parse(fs.readFileSync(path.join(extRoot, "manifest.json"), "utf8"));
  assert.equal(manifest.manifest_version, 3);
  assert.equal(manifest.name, "Kokako Companion");
  for (const perm of ["nativeMessaging", "declarativeNetRequest", "proxy", "storage"]) {
    assert.ok(manifest.permissions.includes(perm), `Expected permission ${perm}`);
  }
  assert.equal(manifest.background.service_worker, "src/background.js");
  assert.equal(manifest.action.default_popup, "src/popup.html");
  assert.equal(manifest.devtools_page, "src/devtools.html");

  for (const iconPath of Object.values(manifest.icons)) {
    assert.ok(fs.existsSync(path.join(extRoot, iconPath)), `Missing icon file ${iconPath}`);
  }
});

test("KokakoRpcClient uses Native Messaging when available and falls back to HTTP RPC in auto mode", async () => {
  let nativeCalled = false;
  const nativeClient = new KokakoRpcClient({
    transport: "auto",
    sendNativeMessage: async (hostName, payload) => {
      nativeCalled = true;
      assert.equal(hostName, NATIVE_HOST_NAME);
      assert.equal(payload.jsonrpc, "2.0");
      assert.equal(payload.method, "system.ping");
      return { jsonrpc: "2.0", id: payload.id, result: { pong: true, version: "0.1.0" } };
    },
    fetchImpl: async () => {
      throw new Error("HTTP fallback should not run when Native Messaging succeeds");
    },
  });

  const pingRes = await nativeClient.ping();
  assert.equal(nativeCalled, true);
  assert.equal(nativeClient.lastTransport, "native");
  assert.equal(pingRes.pong, true);

  let fetchedBody = null;
  const fallbackClient = new KokakoRpcClient({
    transport: "auto",
    rpcUrl: "http://127.0.0.1:9999/api/rpc",
    sendNativeMessage: async () => {
      throw new Error("Specified native messaging host not found.");
    },
    fetchImpl: async (url, init) => {
      assert.equal(url, "http://127.0.0.1:9999/api/rpc");
      fetchedBody = JSON.parse(init.body);
      return {
        ok: true,
        status: 200,
        json: async () => ({
          jsonrpc: "2.0",
          id: fetchedBody.id,
          result: { workMode: "normal", proxyPort: 4272 },
        }),
      };
    },
  });

  const statusRes = await fallbackClient.getStatus();
  assert.equal(fallbackClient.lastTransport, "http");
  assert.equal(fetchedBody.method, "system.status");
  assert.equal(statusRes.proxyPort, 4272);
});

test("KokakoRpcClient propagates errors cleanly in strict native mode and HTTP error mode", async () => {
  const strictNative = new KokakoRpcClient({
    transport: "native",
    sendNativeMessage: async () => {
      throw new Error("Native host missing");
    },
    fetchImpl: async () => {
      throw new Error("HTTP must not be called in strict native mode");
    },
  });

  await assert.rejects(() => strictNative.ping(), /Native host missing/);
  assert.equal(strictNative.lastTransport, "offline");

  const rpcErrClient = new KokakoRpcClient({
    transport: "http",
    fetchImpl: async () => ({
      ok: true,
      status: 200,
      json: async () => ({
        jsonrpc: "2.0",
        id: 1,
        error: { code: -32601, message: "Method not found" },
      }),
    }),
  });

  await assert.rejects(() => rpcErrClient.call("unknown.method"), /Method not found \(-32601\)/);
});

test("buildDnrRulesFromHeaderRules converts Kokako HeaderRules to valid Chrome DNR rules and syncs dynamically", async () => {
  const rules = [
    {
      id: "r1",
      target: "REQUEST",
      operation: "SET",
      urlPattern: "*api.example.com*",
      headerName: "X-Debug-Env",
      headerValue: "staging",
      enabled: true,
    },
    {
      id: "r2",
      target: "RESPONSE",
      operation: "REMOVE",
      urlPattern: "regex:^https://cdn\\.example\\.com/",
      headerName: "X-Frame-Options",
      headerValue: "",
      enabled: true,
    },
    {
      id: "r3",
      target: "REQUEST",
      operation: "APPEND",
      urlPattern: "v1/items",
      headerName: "Accept",
      headerValue: "application/vnd.kokako+json",
      enabled: true,
    },
    {
      id: "r4",
      target: "REQUEST",
      operation: "SET",
      urlPattern: "*",
      headerName: "X-Disabled",
      headerValue: "skip",
      enabled: false,
    },
  ];

  const dnrRules = buildDnrRulesFromHeaderRules(rules, 1000);
  assert.equal(dnrRules.length, 3);

  assert.equal(dnrRules[0].id, 1000);
  assert.deepEqual(dnrRules[0].action, {
    type: "modifyHeaders",
    requestHeaders: [{ header: "X-Debug-Env", operation: "set", value: "staging" }],
  });
  assert.equal(dnrRules[0].condition.urlFilter, "*api.example.com*");

  assert.equal(dnrRules[1].id, 1001);
  assert.deepEqual(dnrRules[1].action, {
    type: "modifyHeaders",
    responseHeaders: [{ header: "X-Frame-Options", operation: "remove" }],
  });
  assert.equal(dnrRules[1].condition.regexFilter, "^https://cdn\\.example\\.com/");

  assert.equal(dnrRules[2].action.requestHeaders[0].operation, "append");
  assert.equal(dnrRules[2].condition.urlFilter, "*v1/items*");

  let removedIds = null;
  let addedRules = null;
  const mockDnrApi = {
    getDynamicRules: async () => [{ id: 1000 }, { id: 1001 }, { id: 9999 }],
    updateDynamicRules: async ({ removeRuleIds, addRules }) => {
      removedIds = removeRuleIds;
      addedRules = addRules;
    },
  };

  const syncRes = await syncHeaderRulesToChromeDnr(rules, true, mockDnrApi, 1000);
  assert.equal(syncRes.synced, 3);
  assert.deepEqual(removedIds, [1000, 1001]);
  assert.equal(addedRules.length, 3);
});
