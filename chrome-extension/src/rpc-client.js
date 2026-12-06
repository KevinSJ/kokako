export const NATIVE_HOST_NAME = "dev.kokako.native_host";
export const DEFAULT_RPC_URL = "http://127.0.0.1:9090/api/rpc";

function defaultSendNativeMessage() {
  const runtime = globalThis.chrome?.runtime;
  if (!runtime || typeof runtime.sendNativeMessage !== "function") {
    return null;
  }
  return (hostName, message) =>
    new Promise((resolve, reject) => {
      try {
        let settled = false;
        const maybePromise = runtime.sendNativeMessage(hostName, message, (reply) => {
          if (settled) return;
          settled = true;
          const err = runtime.lastError;
          if (err) {
            reject(new Error(err.message || String(err)));
          } else {
            resolve(reply);
          }
        });
        if (maybePromise && typeof maybePromise.then === "function") {
          maybePromise.then(
            (res) => {
              if (!settled) {
                settled = true;
                resolve(res);
              }
            },
            (err) => {
              if (!settled) {
                settled = true;
                reject(err);
              }
            },
          );
        }
      } catch (err) {
        reject(err);
      }
    });
}

export class KokakoRpcClient {
  constructor({
    transport = "auto",
    rpcUrl = DEFAULT_RPC_URL,
    sendNativeMessage = null,
    fetchImpl = null,
  } = {}) {
    this.transport = transport;
    this.rpcUrl = rpcUrl;
    this._sendNativeMessage = sendNativeMessage || defaultSendNativeMessage();
    this._fetch = fetchImpl || (typeof globalThis.fetch === "function" ? globalThis.fetch.bind(globalThis) : null);
    this.lastTransport = "offline";
    this.lastNativeError = null;
    this._nextId = 1;
  }

  configure({ transport, rpcUrl } = {}) {
    if (transport) this.transport = transport;
    if (rpcUrl) this.rpcUrl = rpcUrl;
  }

  async call(method, params = {}) {
    const payload = {
      jsonrpc: "2.0",
      id: this._nextId++,
      method,
      params,
    };

    const mode = this.transport || "auto";
    if (mode === "native" || mode === "auto") {
      if (this._sendNativeMessage) {
        try {
          const nativeReply = await this._sendNativeMessage(NATIVE_HOST_NAME, payload);
          this.lastNativeError = null;
          if (nativeReply && nativeReply.error) {
            // If host itself ran and desktop returned RPC error, unwrap error cleanly;
            // only fall back on transport unreachability (-32001) when in auto mode.
            if (mode === "auto" && nativeReply.error.code === -32001) {
              this.lastNativeError = nativeReply.error.message;
            } else {
              this.lastTransport = "native";
              throw new Error(`${nativeReply.error.message} (${nativeReply.error.code})`);
            }
          } else if (nativeReply && "result" in nativeReply) {
            this.lastTransport = "native";
            return nativeReply.result;
          }
        } catch (err) {
          this.lastNativeError = err?.message || String(err);
          if (mode === "native") {
            this.lastTransport = "offline";
            throw err;
          }
        }
      } else if (mode === "native") {
        this.lastTransport = "offline";
        throw new Error("chrome.runtime.sendNativeMessage is unavailable in this environment");
      }
    }

    if (!this._fetch) {
      this.lastTransport = "offline";
      throw new Error("No HTTP fetch implementation available for JSON-RPC fallback");
    }

    let response;
    try {
      response = await this._fetch(this.rpcUrl, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Accept: "application/json",
        },
        body: JSON.stringify(payload),
      });
    } catch (err) {
      this.lastTransport = "offline";
      throw err;
    }

    if (!response.ok) {
      this.lastTransport = "offline";
      throw new Error(`HTTP RPC ${response.status}: ${response.statusText || "Request failed"}`);
    }

    const body = await response.json();
    if (body.error) {
      this.lastTransport = "http";
      throw new Error(`${body.error.message} (${body.error.code})`);
    }
    this.lastTransport = "http";
    return body.result;
  }

  ping() {
    return this.call("system.ping");
  }

  getStatus() {
    return this.call("system.status");
  }

  listFlows(params = {}) {
    return this.call("flows.list", params);
  }

  clearFlows() {
    return this.call("flows.clear");
  }

  listMocks() {
    return this.call("mocks.list");
  }

  createMock(params) {
    return this.call("mocks.create", params);
  }

  createMockFromFlow(params) {
    return this.call("mocks.createFromFlow", params);
  }

  updateTempMock(params) {
    return this.call("mocks.updateTemp", params);
  }

  toggleTempMock(id) {
    return this.call("mocks.toggleTemp", { id });
  }

  deleteTempMock(id) {
    return this.call("mocks.deleteTemp", { id });
  }

  activateGroup(id) {
    return this.call("mocks.activateGroup", { id });
  }

  listHeaderRules() {
    return this.call("headers.list");
  }

  upsertHeaderRule(rule) {
    return this.call("headers.upsert", rule);
  }

  toggleHeaderRule(id) {
    return this.call("headers.toggle", { id });
  }

  deleteHeaderRule(id) {
    return this.call("headers.delete", { id });
  }

  listExclusions() {
    return this.call("exclusions.list");
  }

  addExclusion(pattern, note = "") {
    return this.call("exclusions.add", { pattern, note });
  }

  deleteExclusion(id) {
    return this.call("exclusions.delete", { id });
  }

  setMode(params) {
    return this.call("proxy.setMode", params);
  }
}
