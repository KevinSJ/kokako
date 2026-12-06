const capturedRequests = [];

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

function showPanelToast(msg) {
  const el = document.getElementById("panelToast");
  el.textContent = msg;
  el.classList.add("visible");
  clearTimeout(showPanelToast._timer);
  showPanelToast._timer = setTimeout(() => el.classList.remove("visible"), 2600);
}

function updateConn(res) {
  const pill = document.getElementById("panelConnPill");
  const lbl = document.getElementById("panelConnLabel");
  pill.classList.remove("ok", "info", "err");
  if (res.transport === "native") {
    pill.classList.add("ok");
    lbl.textContent = "Native RPC";
  } else if (res.transport === "http" && res.ok) {
    pill.classList.add("info");
    lbl.textContent = "HTTP RPC";
  } else {
    pill.classList.add("err");
    lbl.textContent = "Offline";
  }
}

function escapeHtml(str) {
  return String(str ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function renderCaptured() {
  const q = document.getElementById("pFilter").value.trim().toLowerCase();
  const listEl = document.getElementById("panelReqList");
  const filtered = capturedRequests.filter(
    (item) => !q || item.url.toLowerCase().includes(q) || item.method.toLowerCase().includes(q),
  );
  if (!filtered.length) {
    listEl.innerHTML = `<div class="empty">No matching requests captured yet.</div>`;
    return;
  }

  listEl.innerHTML = filtered
    .map(
      (item) => `
      <div class="list-item">
        <div class="item-main">
          <div class="item-title">
            <span class="badge badge-code">${item.status || 200}</span>
            <span class="badge badge-req">${escapeHtml(item.method)}</span>
            ${escapeHtml(item.url)}
          </div>
          <div class="item-sub">${item.durationMs}ms • ${Object.keys(item.respHeaders).length} response headers</div>
        </div>
        <div class="item-actions">
          <button class="btn btn-sm btn-primary" data-mock-idx="${item.id}" type="button">Send as Mock</button>
        </div>
      </div>`,
    )
    .join("");
}

chrome.devtools.network.onRequestFinished.addListener((entry) => {
  const reqUrl = entry.request?.url || "";
  if (!reqUrl.startsWith("http://") && !reqUrl.startsWith("https://")) return;

  const respHeaders = {};
  for (const h of entry.response?.headers || []) {
    if (h.name) respHeaders[h.name] = h.value || "";
  }

  const rec = {
    id: `${Date.now()}-${capturedRequests.length}`,
    method: entry.request?.method || "GET",
    url: reqUrl,
    status: entry.response?.status || 200,
    durationMs: Math.round(entry.time || 0),
    respHeaders,
    body: null,
  };

  entry.getContent((content) => {
    rec.body = content ?? "";
  });

  capturedRequests.unshift(rec);
  if (capturedRequests.length > 100) capturedRequests.pop();
  renderCaptured();
});

document.getElementById("pFilter").addEventListener("input", renderCaptured);
document.getElementById("btnClearPanel").addEventListener("click", () => {
  capturedRequests.length = 0;
  renderCaptured();
});

document.getElementById("panelReqList").addEventListener("click", async (e) => {
  const id = e.target?.dataset?.mockIdx;
  if (!id) return;
  const item = capturedRequests.find((r) => r.id === id);
  if (!item) return;

  let urlPattern = item.url;
  try {
    const parsed = new URL(item.url);
    urlPattern = `${parsed.host}${parsed.pathname}`;
  } catch (_e) {
    // keep raw url
  }

  const res = await sendBg({
    type: "RPC",
    method: "mocks.create",
    params: {
      mode: "temp",
      method: item.method,
      urlPattern,
      statusCode: item.status || 200,
      responseHeaders: item.respHeaders,
      responseBody: item.body ?? "{}",
    },
  });
  updateConn(res);
  showPanelToast(res.ok ? `Mocked ${item.method} ${urlPattern} in Kokako` : res.error);
});

document.getElementById("btnPanelAddHdr").addEventListener("click", async () => {
  const headerName = document.getElementById("pHdrName").value.trim();
  if (!headerName) {
    showPanelToast("Enter a header name");
    return;
  }
  const res = await sendBg({
    type: "RPC",
    method: "headers.upsert",
    params: {
      target: document.getElementById("pHdrTarget").value,
      operation: document.getElementById("pHdrOp").value,
      urlPattern: document.getElementById("pHdrUrl").value.trim() || "*",
      headerName,
      headerValue: document.getElementById("pHdrVal").value,
      enabled: true,
    },
  });
  updateConn(res);
  if (res.ok) {
    document.getElementById("pHdrName").value = "";
    document.getElementById("pHdrVal").value = "";
    showPanelToast(`Synced header rule ${headerName} to Kokako & Chrome DNR`);
  } else {
    showPanelToast(res.error);
  }
});

(async () => {
  const res = await sendBg({ type: "RPC", method: "system.ping", params: {} });
  updateConn(res);
})();
