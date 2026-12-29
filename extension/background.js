"use strict";

importScripts("rules-engine.js");

const STORAGE_KEY = "shield_state_v2";
const TEMP_ALLOWS_KEY = "shield_temp_allows_v1";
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

async function loadTempAllows(nowMs) {
  const res = await chrome.storage.local.get(TEMP_ALLOWS_KEY);
  const raw = res[TEMP_ALLOWS_KEY];
  const cleaned = {};
  let changed = false;
  if (raw && typeof raw === "object") {
    for (const [k, exp] of Object.entries(raw)) {
      if (Number(exp) > nowMs) {
        cleaned[k] = Number(exp);
      } else {
        changed = true;
      }
    }
  }
  if (changed) {
    await chrome.storage.local.set({ [TEMP_ALLOWS_KEY]: cleaned });
  }
  return cleaned;
}

async function saveTempAllow(ruleKey, minutes, nowMs) {
  if (!ruleKey) return;
  const allows = await loadTempAllows(nowMs);
  const durationMin = Math.max(1, Math.min(120, Math.trunc(Number(minutes) || 15)));
  allows[String(ruleKey).toLowerCase()] = nowMs + durationMin * 60000;
  await chrome.storage.local.set({ [TEMP_ALLOWS_KEY]: allows });
}

function trySyncFromNativeHost() {
  return new Promise((resolve) => {
    try {
      chrome.runtime.sendNativeMessage(NATIVE_HOST_NAME, { type: "get_state" }, async (response) => {
        const lastErr = chrome.runtime.lastError && chrome.runtime.lastError.message
          ? chrome.runtime.lastError.message
          : "";
        if (lastErr || !response || !response.ok || !Array.isArray(response.groups)) {
          const cur = await loadState();
          if (cur.nativeConnected) {
            cur.nativeConnected = false;
            await saveState(cur);
          }
          const reason = lastErr || (response && response.error) || "Phản hồi từ Windows Host không hợp lệ.";
          resolve({ ok: false, error: reason });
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
        resolve({ ok: true, error: "" });
      });
    } catch (err) {
      resolve({ ok: false, error: (err && err.message) || "Lỗi gọi Native Messaging Host." });
    }
  });
}

function buildBlockedUrl(hit, originalUrl) {
  const params = new URLSearchParams({
    group: hit.group.name,
    rule: hit.rule,
    ruleKey: hit.ruleKey || hit.rule.toLowerCase(),
    detail: hit.detail,
    strict: hit.isStrict ? "1" : "0",
    short: hit.isShortVideo ? "1" : "0",
    pause: String(hit.basePause ?? 5),
    session: String(hit.maxSessionMin ?? 15),
    home: hit.homeUrl || "",
    url: originalUrl || ""
  });
  return chrome.runtime.getURL("blocked.html") + "?" + params.toString();
}

function isOwnExtensionUrl(url) {
  return typeof url === "string" && url.startsWith(chrome.runtime.getURL(""));
}

async function enforceHitOnTab(tabId, hit, originalUrl) {
  const nowMs = Date.now();
  const prev = lastActionByTab.get(tabId);
  if (prev && prev.rule === hit.rule && nowMs - prev.at < 900) {
    return;
  }
  const repeatCount = prev && prev.rule === hit.rule && nowMs - prev.at < 4000 ? prev.count + 1 : 1;
  lastActionByTab.set(tabId, { rule: hit.rule, at: nowMs, count: repeatCount });

  // Trang web ở chế độ "Nhắc nhở" (Mindful): luôn mở blocked.html để đếm ngược & cho phép mở tạm X phút.
  if (!hit.isShortVideo && !hit.isStrict) {
    try {
      await chrome.tabs.update(tabId, { url: buildBlockedUrl(hit, originalUrl) });
    } catch (_e) {
      // Tab may already be closed.
    }
    return;
  }

  // Shorts/Reels hoặc nhóm Chặn cứng tôn trọng lựa chọn "overlay" / "back"
  if (hit.action === "overlay") {
    try {
      await chrome.tabs.update(tabId, { url: buildBlockedUrl(hit, originalUrl) });
    } catch (_e) {
      // Tab closed.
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

  try {
    if (repeatCount >= 2) {
      await chrome.tabs.update(tabId, { url: buildBlockedUrl(hit, originalUrl) });
      return;
    }
    await chrome.tabs.goBack(tabId);
  } catch (_e) {
    try {
      await chrome.tabs.update(tabId, { url: buildBlockedUrl(hit, originalUrl) });
    } catch (_ignored) {
      // Tab closed.
    }
  }
}

async function checkTabUrl(tabId, url, stateOverride, allowsOverride) {
  if (!url || isOwnExtensionUrl(url)) return null;
  const nowMs = Date.now();
  const state = stateOverride || (await loadState());
  if (!state.groups.length) return null;
  const tempAllows = allowsOverride || (await loadTempAllows(nowMs));
  const hit = ShieldRules.evaluateUrl(state.groups, state.blockingEnabled, url, nowMs, tempAllows);
  if (hit) {
    await enforceHitOnTab(tabId, hit, url);
  }
  return hit;
}

async function recheckAllOpenTabs(stateOverride) {
  const nowMs = Date.now();
  const state = stateOverride || (await loadState());
  if (!state.groups.length) return;
  const tempAllows = await loadTempAllows(nowMs);
  try {
    const tabs = await chrome.tabs.query({});
    for (const tab of tabs) {
      if (tab.id != null && tab.url) {
        await checkTabUrl(tab.id, tab.url, state, tempAllows);
      }
    }
  } catch (_e) {
    // Ignore tab query errors.
  }
}

function buildStandaloneGroup(existingGroup, payload) {
  const prev = existingGroup || {};
  const rules = prev.rules || {};
  const cr = prev.contentRules || {};
  const ui = cr.uiHide || {};
  const mode = payload.mode === "strict" ? "strict" : "mindful";
  const rawPause = Number(payload.basePause);
  const rawSession = Number(payload.maxSessionMin);
  const basePause = Math.max(0, Math.min(60, Math.trunc(Number.isFinite(rawPause) ? rawPause : (Number(rules.basePause) || 5))));
  const maxSessionMin = Math.max(1, Math.min(120, Math.trunc(Number.isFinite(rawSession) ? rawSession : (Number(rules.maxSessionMin) || 15))));
  const action = payload.action === "overlay" ? "overlay" : "back";

  const cleanWebs = [];
  const seen = new Set();
  const rawWebs = Array.isArray(payload.blockedWebRules) ? payload.blockedWebRules : (prev.blockedWebRules || []);
  for (const w of rawWebs) {
    const norm = ShieldRules.normalizeRule(w);
    if (norm && !seen.has(norm)) {
      seen.add(norm);
      cleanWebs.push(norm);
    }
  }

  return {
    id: prev.id || "ext_local",
    name: prev.name || "Tùy chỉnh trên trình duyệt",
    colorKey: prev.colorKey || "blue",
    enabled: payload.enabled !== false,
    packages: [],
    rules: {
      mode,
      basePause,
      extraPause: 3,
      maxSessionMin,
      maxDailyOpens: 5,
      maxDailyMinutes: 30,
      cooldownMin: 0
    },
    schedule: prev.schedule || {
      enabled: false,
      outsideAction: "allow",
      windows: [{ id: "w0", startHour: 0, startMinute: 0, endHour: 23, endMinute: 59, days: [2, 3, 4, 5, 6, 7, 1], action: mode, enabled: true, label: "" }]
    },
    pausedUntilMs: Number(prev.pausedUntilMs) || 0,
    detoxUntilMs: Number(prev.detoxUntilMs) || 0,
    blockedWebRules: cleanWebs,
    contentRules: {
      blockYoutubeShorts: Boolean(payload.blockYoutubeShorts),
      blockFacebookReels: Boolean(payload.blockFacebookReels),
      blockInstagramReels: Boolean(payload.blockInstagramReels),
      blockZaloVideo: false,
      blockShopeeVideo: false,
      blockWebFacebook: Boolean(payload.blockWebFacebook),
      blockWebInstagram: Boolean(payload.blockWebInstagram),
      blockWebTiktok: Boolean(payload.blockWebTiktok),
      blockWebYoutubeShorts: Boolean(payload.blockYoutubeShorts),
      action,
      uiHide: {
        ...ui,
        ytHideHomeFeed: Boolean(payload.ytHideHomeFeed),
        ytHideRecommended: Boolean(payload.ytHideRecommended),
        fbHideNewsFeed: Boolean(payload.fbHideNewsFeed),
        ttHideForYou: Boolean(payload.ttHideForYou)
      }
    }
  };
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
  const res = await trySyncFromNativeHost();
  if (!res || !res.ok) {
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
      const nowMs = Date.now();
      const state = await loadState();
      const tempAllows = await loadTempAllows(nowMs);
      const hit = ShieldRules.evaluateUrl(state.groups, state.blockingEnabled, message.url, nowMs, tempAllows);
      if (hit && sender.tab && sender.tab.id != null) {
        if (hit.action === "overlay" || (!hit.isShortVideo && !hit.isStrict)) {
          await enforceHitOnTab(sender.tab.id, hit, message.url);
        }
      }
      sendResponse({ ok: true, hit });
      return;
    }

    if (message.type === "GRANT_TEMP_ALLOW") {
      const nowMs = Date.now();
      const state = await loadState();
      const hit = message.url
        ? ShieldRules.evaluateUrl(state.groups, state.blockingEnabled, message.url, nowMs, {})
        : null;
      if (hit && hit.isStrict) {
        sendResponse({ ok: false, error: "Nhóm đang Chặn cứng / Detox — không thể mở tạm." });
        return;
      }
      const key = (hit && hit.ruleKey) || message.ruleKey || "";
      const mins = (hit && hit.maxSessionMin) || Number(message.minutes) || 15;
      await saveTempAllow(key, mins, nowMs);
      sendResponse({ ok: true, minutes: mins });
      return;
    }

    if (message.type === "GET_STATUS") {
      const state = await loadState();
      sendResponse({ ok: true, state, nowMs: Date.now() });
      return;
    }

    if (message.type === "SYNC_NATIVE") {
      const res = await trySyncFromNativeHost();
      const state = await loadState();
      sendResponse({ ok: Boolean(res && res.ok), error: (res && res.error) || "", state });
      return;
    }

    if (message.type === "SAVE_STANDALONE_RULES") {
      const nowMs = Date.now();
      const cur = await loadState();
      if (cur.nativeConnected) {
        sendResponse({ ok: false, error: "Đang đồng bộ từ ứng dụng Windows — hãy chỉnh ngay trong app ColorOS Shield." });
        return;
      }
      const locked = ShieldRules.findActiveStrictGroup(cur.groups, nowMs);
      if (locked && locked.id !== "ext_local") {
        sendResponse({ ok: false, error: "Đang có nhóm Chặn cứng / Detox từ file JSON — không thể ghi đè lúc này." });
        return;
      }
      if (locked && ShieldRules.isDetoxActiveNow(locked, nowMs)) {
        sendResponse({ ok: false, error: "Đang khóa cứng Detox — không thể thay đổi lúc này." });
        return;
      }

      const existing = cur.groups.find((g) => g.id === "ext_local") || cur.groups[0];
      const updatedGroup = buildStandaloneGroup(existing, message.payload || {});
      const nextGroups = cur.groups.length <= 1
        ? [updatedGroup]
        : cur.groups.map((g) => (g.id === updatedGroup.id ? updatedGroup : g));

      const nextState = {
        blockingEnabled: true,
        groups: nextGroups,
        source: "standalone",
        lastSyncMs: nowMs,
        nativeConnected: false
      };
      await saveState(nextState);
      await recheckAllOpenTabs(nextState);
      sendResponse({ ok: true, state: nextState });
      return;
    }

    if (message.type === "PAUSE_STANDALONE") {
      const nowMs = Date.now();
      const cur = await loadState();
      if (cur.nativeConnected) {
        sendResponse({ ok: false, error: "Hãy bấm Hoãn ngay trong ứng dụng ColorOS Shield Windows." });
        return;
      }
      const target = cur.groups.find((g) => g.id === message.groupId) || cur.groups[0];
      if (!target) {
        sendResponse({ ok: false, error: "Chưa có nhóm nào." });
        return;
      }
      if (ShieldRules.isGroupStrictEnforcedNow(target, nowMs)) {
        sendResponse({ ok: false, error: "Nhóm đang Chặn cứng / Detox — không thể hoãn nhanh tại đây." });
        return;
      }
      const mins = Number(message.minutes) || 0;
      target.pausedUntilMs = mins > 0 ? nowMs + mins * 60000 : 0;
      await saveState(cur);
      sendResponse({ ok: true, state: cur });
      return;
    }

    if (message.type === "IMPORT_BACKUP") {
      try {
        const nowMs = Date.now();
        const cur = await loadState();
        const lockedGroup = ShieldRules.findActiveStrictGroup(cur.groups, nowMs);
        if (lockedGroup) {
          const reason = ShieldRules.isDetoxActiveNow(lockedGroup, nowMs)
            ? "Nhóm “" + lockedGroup.name + "” đang Detox khóa cứng (còn " +
              ShieldRules.formatRemaining(lockedGroup.detoxUntilMs - nowMs) + "), không thể ghi đè lúc này."
            : "Nhóm “" + lockedGroup.name + "” đang trong giờ khóa cứng, không thể ghi đè lúc này.";
          sendResponse({ ok: false, error: reason });
          return;
        }
        const imported = ShieldRules.parseBackupJson(message.rawJson);
        const nextState = {
          blockingEnabled: imported.blockingEnabled,
          groups: imported.groups,
          source: "json_file",
          lastSyncMs: nowMs,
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
