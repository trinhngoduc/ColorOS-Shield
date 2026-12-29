"use strict";

importScripts("rules-engine.js");

const STORAGE_KEY = "shield_state_v2";
const NATIVE_HOST_NAME = "com.coloros.shield.host";
const SYNC_ALARM_NAME = "shield_sync_alarm";

const DEFAULT_STATE = {
  blockingEnabled: true,
  groups: [],
  source: "none",
  lastSyncMs: 0,
  nativeConnected: false
};

const lastActionByTab = new Map();

async function loadState() {
  const res = await chrome.storage.local.get(STORAGE_KEY);
  const raw = res[STORAGE_KEY];
  if (!raw || typeof raw !== "object") return { ...DEFAULT_STATE };
  return {
    blockingEnabled: raw.blockingEnabled !== false,
    groups: Array.isArray(raw.groups) ? raw.groups : [],
    source: raw.source || "standalone",
    lastSyncMs: Number(raw.lastSyncMs) || 0,
    nativeConnected: Boolean(raw.nativeConnected)
  };
}

async function saveState(state) {
  await chrome.storage.local.set({ [STORAGE_KEY]: state });
}

function trySyncFromNativeHost() {
  return new Promise((resolve) => {
    try {
      chrome.runtime.sendNativeMessage(NATIVE_HOST_NAME, { type: "get_state" }, async (response) => {
        if (chrome.runtime.lastError || !response || !response.ok || !Array.isArray(response.groups)) {
          const cur = await loadState();
          if (cur.nativeConnected) {
            cur.nativeConnected = false;
            await saveState(cur);
          }
          resolve(false);
          return;
        }
        const nextState = {
          blockingEnabled: response.blockingEnabled !== false,
          groups: response.groups,
          source: "windows_host",
          lastSyncMs: Date.now(),
          nativeConnected: true
        };
        await saveState(nextState);
        await recheckAllOpenTabs(nextState);
        resolve(true);
      });
    } catch (_err) {
      resolve(false);
    }
  });
}

function buildBlockedUrl(hit) {
  const params = new URLSearchParams({
    group: hit.group.name,
    rule: hit.rule,
    detail: hit.detail,
    strict: hit.isStrict ? "1" : "0",
    short: hit.isShortVideo ? "1" : "0",
    home: hit.homeUrl || ""
  });
  return chrome.runtime.getURL("blocked.html") + "?" + params.toString();
}

function isOwnExtensionUrl(url) {
  return typeof url === "string" && url.startsWith(chrome.runtime.getURL(""));
}

async function enforceHitOnTab(tabId, hit) {
  const nowMs = Date.now();
  const prev = lastActionByTab.get(tabId);
  if (prev && prev.rule === hit.rule && nowMs - prev.at < 900) {
    return;
  }
  lastActionByTab.set(tabId, { rule: hit.rule, at: nowMs });

  // Luôn tôn trọng đúng lựa chọn "back" / "overlay" đã cài trong nhóm (kể cả trong giờ khóa cứng / Detox).
  if (hit.action === "overlay") {
    try {
      await chrome.tabs.update(tabId, { url: buildBlockedUrl(hit) });
    } catch (_e) {
      // Tab may already be closed.
    }
    return;
  }

  if (hit.isShortVideo && hit.homeUrl) {
    try {
      await chrome.tabs.update(tabId, { url: hit.homeUrl });
    } catch (_e) {
      // Ignore closed tab.
    }
    return;
  }

  // Với trang web thường ở chế độ "back": thử quay lại lịch sử; nếu kẹt vòng lặp thì đưa về tab mới.
  try {
    if (prev && prev.rule === hit.rule && nowMs - prev.at < 2500) {
      await chrome.tabs.update(tabId, { url: "about:blank" });
      return;
    }
    await chrome.tabs.goBack(tabId);
  } catch (_e) {
    try {
      await chrome.tabs.update(tabId, { url: buildBlockedUrl(hit) });
    } catch (_ignored) {
      // Tab closed.
    }
  }
}

async function checkTabUrl(tabId, url, stateOverride) {
  if (!url || isOwnExtensionUrl(url)) return null;
  const state = stateOverride || (await loadState());
  if (!state.groups.length) return null;
  const hit = ShieldRules.evaluateUrl(state.groups, state.blockingEnabled, url, Date.now());
  if (hit) {
    await enforceHitOnTab(tabId, hit);
  }
  return hit;
}

async function recheckAllOpenTabs(stateOverride) {
  const state = stateOverride || (await loadState());
  if (!state.groups.length) return;
  try {
    const tabs = await chrome.tabs.query({});
    for (const tab of tabs) {
      if (tab.id != null && tab.url) {
        await checkTabUrl(tab.id, tab.url, state);
      }
    }
  } catch (_e) {
    // Ignore tab query errors.
  }
}

chrome.runtime.onInstalled.addListener(() => {
  chrome.alarms.create(SYNC_ALARM_NAME, { periodInMinutes: 1 });
  trySyncFromNativeHost();
});

chrome.runtime.onStartup.addListener(() => {
  chrome.alarms.create(SYNC_ALARM_NAME, { periodInMinutes: 1 });
  trySyncFromNativeHost();
});

chrome.alarms.onAlarm.addListener(async (alarm) => {
  if (alarm.name !== SYNC_ALARM_NAME) return;
  const synced = await trySyncFromNativeHost();
  if (!synced) {
    await recheckAllOpenTabs();
  }
});

chrome.tabs.onUpdated.addListener((tabId, changeInfo, tab) => {
  const candidateUrl = changeInfo.url || (changeInfo.status === "loading" ? tab.url : null);
  if (candidateUrl) {
    checkTabUrl(tabId, candidateUrl);
  }
});

chrome.tabs.onRemoved.addListener((tabId) => {
  lastActionByTab.delete(tabId);
});

chrome.runtime.onMessage.addListener((message, sender, sendResponse) => {
  (async () => {
    if (!message || typeof message !== "object") {
      sendResponse({ ok: false });
      return;
    }

    if (message.type === "GET_SHORT_RULES") {
      const state = await loadState();
      const shortRules = ShieldRules.getEffectiveShortRules(
        state.groups,
        state.blockingEnabled,
        Date.now()
      );
      sendResponse({ ok: true, shortRules });
      return;
    }

    if (message.type === "CHECK_URL") {
      const state = await loadState();
      const hit = ShieldRules.evaluateUrl(state.groups, state.blockingEnabled, message.url, Date.now());
      if (hit && sender.tab && sender.tab.id != null && hit.action === "overlay") {
        await enforceHitOnTab(sender.tab.id, hit);
      }
      sendResponse({ ok: true, hit });
      return;
    }

    if (message.type === "GET_STATUS") {
      const state = await loadState();
      sendResponse({ ok: true, state, nowMs: Date.now() });
      return;
    }

    if (message.type === "SYNC_NATIVE") {
      const synced = await trySyncFromNativeHost();
      const state = await loadState();
      sendResponse({ ok: synced, state });
      return;
    }

    if (message.type === "IMPORT_BACKUP") {
      try {
        const cur = await loadState();
        const lockedGroup = ShieldRules.findActiveStrictGroup(cur.groups, Date.now());
        if (lockedGroup) {
          const reason = ShieldRules.isDetoxActiveNow(lockedGroup, Date.now())
            ? "Nhóm “" + lockedGroup.name + "” đang Detox khóa cứng (còn " +
              ShieldRules.formatRemaining(lockedGroup.detoxUntilMs - Date.now()) + "), không thể ghi đè lúc này."
            : "Nhóm “" + lockedGroup.name + "” đang trong giờ khóa cứng, không thể ghi đè lúc này.";
          sendResponse({ ok: false, error: reason });
          return;
        }
        const imported = ShieldRules.parseBackupJson(message.rawJson);
        const nextState = {
          blockingEnabled: imported.blockingEnabled,
          groups: imported.groups,
          source: "json_file",
          lastSyncMs: Date.now(),
          nativeConnected: cur.nativeConnected
        };
        await saveState(nextState);
        await recheckAllOpenTabs(nextState);
        sendResponse({ ok: true, count: imported.groups.length, state: nextState });
      } catch (err) {
        sendResponse({ ok: false, error: err && err.message ? err.message : "File JSON không hợp lệ." });
      }
      return;
    }

    sendResponse({ ok: false });
  })();
  return true;
});
