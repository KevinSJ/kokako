export const ALL_RESOURCE_TYPES = [
  "main_frame",
  "sub_frame",
  "stylesheet",
  "script",
  "image",
  "font",
  "object",
  "xmlhttprequest",
  "ping",
  "csp_report",
  "media",
  "websocket",
  "other",
];

const DEFAULT_BASE_RULE_ID = 1000;
const MAX_DNR_RULES_RANGE = 5000;

export function toDnrCondition(urlPattern) {
  const raw = (urlPattern || "").trim();
  if (!raw || raw === "*") {
    return {
      urlFilter: "*",
      resourceTypes: ALL_RESOURCE_TYPES,
    };
  }
  if (raw.toLowerCase().startsWith("regex:")) {
    return {
      regexFilter: raw.slice(6).trim(),
      resourceTypes: ALL_RESOURCE_TYPES,
    };
  }
  if (raw.includes("*")) {
    return {
      urlFilter: raw,
      resourceTypes: ALL_RESOURCE_TYPES,
    };
  }
  return {
    urlFilter: `*${raw}*`,
    resourceTypes: ALL_RESOURCE_TYPES,
  };
}

export function buildDnrRulesFromHeaderRules(headerRules = [], baseId = DEFAULT_BASE_RULE_ID) {
  const result = [];
  let offset = 0;

  for (const rule of headerRules) {
    if (!rule || rule.enabled === false) continue;
    const headerName = (rule.headerName || "").trim();
    if (!headerName) continue;

    const opRaw = (rule.operation || "SET").toUpperCase();
    const operation =
      opRaw === "REMOVE" ? "remove" : opRaw === "APPEND" ? "append" : "set";

    const headerSpec =
      operation === "remove"
        ? { header: headerName, operation }
        : { header: headerName, operation, value: String(rule.headerValue ?? "") };

    const targetRaw = (rule.target || "REQUEST").toUpperCase();
    const action =
      targetRaw === "RESPONSE"
        ? { type: "modifyHeaders", responseHeaders: [headerSpec] }
        : { type: "modifyHeaders", requestHeaders: [headerSpec] };

    result.push({
      id: baseId + offset,
      priority: 100,
      action,
      condition: toDnrCondition(rule.urlPattern),
    });
    offset += 1;
  }

  return result;
}

export async function syncHeaderRulesToChromeDnr(
  headerRules,
  enabled,
  dnrApi = globalThis.chrome?.declarativeNetRequest,
  baseId = DEFAULT_BASE_RULE_ID,
) {
  if (!dnrApi || typeof dnrApi.updateDynamicRules !== "function") {
    return { synced: 0, skipped: true };
  }
  const existing = await dnrApi.getDynamicRules();
  const removeRuleIds = existing
    .map((r) => r.id)
    .filter((id) => id >= baseId && id < baseId + MAX_DNR_RULES_RANGE);

  const addRules = enabled ? buildDnrRulesFromHeaderRules(headerRules, baseId) : [];
  await dnrApi.updateDynamicRules({
    removeRuleIds,
    addRules,
  });
  return { synced: addRules.length, removed: removeRuleIds.length, skipped: false };
}
