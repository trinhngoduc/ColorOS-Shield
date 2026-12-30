(function (globalScope) {
  "use strict";

  const DEFAULT_DAYS = [2, 3, 4, 5, 6, 7, 1];
  const FACEBOOK_HOST_ALIASES = ["facebook.com", "fb.com", "fb.watch"];
  const MAX_CUSTOM_DOMAINS = 40;

  function toCalendarDay(date) {
    return date.getDay() + 1;
  }

  function prevCalendarDay(calDay) {
    return calDay === 1 ? 7 : calDay - 1;
  }

  function actionSeverity(action) {
    if (action === "strict") return 2;
    if (action === "mindful") return 1;
    return 0;
  }

  function normalizeAction(raw, fallback) {
    if (raw === "strict" || raw === "mindful" || raw === "allow") return raw;
    return fallback || "mindful";
  }

  function normalizeContentAction(raw) {
    return raw === "overlay" ? "overlay" : "back";
  }

  function normalizeRule(raw) {
    if (typeof raw !== "string") return null;
    let s = raw.trim().toLowerCase();
    s = s.replace(/^https?:\/\//, "").split("#")[0].split("?")[0];
    if (!s || /\s/.test(s)) return null;
    s = s.replace(/\/+$/, "");
    if (s.startsWith("www.")) s = s.slice(4);
    const hostPart = s.split("/")[0];
    if (hostPart.length < 4 || !hostPart.includes(".") || hostPart.startsWith(".") || hostPart.endsWith(".")) {
      return null;
    }
    return s;
  }

  function parseUrl(rawUrl) {
    if (typeof rawUrl !== "string") return null;
    let s = rawUrl.trim().toLowerCase();
    if (!s || /\s/.test(s)) return null;
    if (!s.startsWith("http://") && !s.startsWith("https://")) return null;
    s = s.replace(/^https?:\/\//, "").split("#")[0].split("?")[0];
    if (!s) return null;
    const slashIdx = s.indexOf("/");
    let host = (slashIdx >= 0 ? s.slice(0, slashIdx) : s).split("@").pop().split(":")[0];
    const path = slashIdx >= 0 ? s.slice(slashIdx).replace(/\/+$/, "") : "";
    if (host.startsWith("www.")) host = host.slice(4);
    if (host.length < 4 || !host.includes(".") || host.startsWith(".") || host.endsWith(".")) {
      return null;
    }
    if (/^[0-9.]+$/.test(host)) return null;
    return { host, path };
  }

  function hostMatches(actualHost, ruleHost) {
    return actualHost === ruleHost || actualHost.endsWith("." + ruleHost);
  }

  function matchRule(host, path, rule) {
    const norm = normalizeRule(rule);
    if (!norm) return false;
    const slashIdx = norm.indexOf("/");
    const ruleHost = slashIdx >= 0 ? norm.slice(0, slashIdx) : norm;
    const rulePath = slashIdx >= 0 ? norm.slice(slashIdx) : "";
    const candidates = ruleHost === "facebook.com" ? FACEBOOK_HOST_ALIASES : [ruleHost];
    if (!candidates.some((h) => hostMatches(host, h))) return false;
    if (!rulePath) return true;
    return path === rulePath || path.startsWith(rulePath + "/");
  }

  function sanitizeWindow(w, index) {
    const obj = w && typeof w === "object" ? w : {};
    const daysRaw = Array.isArray(obj.days) ? obj.days : DEFAULT_DAYS;
    const days = Array.from(new Set(daysRaw.map((d) => Number(d)).filter((d) => d >= 1 && d <= 7)));
    const strictFlag = Boolean(obj.strict);
    const action = normalizeAction(obj.action, strictFlag ? "strict" : "mindful");
    return {
      id: typeof obj.id === "string" && obj.id ? obj.id : "win_" + index,
      startHour: clampInt(obj.startHour, 0, 23, 8),
      startMinute: clampInt(obj.startMinute, 0, 59, 0),
      endHour: clampInt(obj.endHour, 0, 23, 22),
      endMinute: clampInt(obj.endMinute, 0, 59, 0),
      days: days.length > 0 ? days : DEFAULT_DAYS.slice(),
      action,
      enabled: obj.enabled !== false,
      label: typeof obj.label === "string" ? obj.label.trim().slice(0, 32) : ""
    };
  }

  function clampInt(val, min, max, fallback) {
    const n = Number(val);
    if (!Number.isFinite(n)) return fallback;
    return Math.min(max, Math.max(min, Math.trunc(n)));
  }

  function sanitizeGroup(raw, index) {
    if (!raw || typeof raw !== "object") return null;
    const rulesObj = raw.rules && typeof raw.rules === "object" ? raw.rules : {};
    const schedObj = raw.schedule && typeof raw.schedule === "object" ? raw.schedule : {};
    const contentObj = raw.contentRules && typeof raw.contentRules === "object" ? raw.contentRules : {};

    const windowsRaw = Array.isArray(schedObj.windows) && schedObj.windows.length > 0
      ? schedObj.windows
      : [{
          id: "default_" + index,
          startHour: schedObj.startHour,
          startMinute: schedObj.startMinute,
          endHour: schedObj.endHour,
          endMinute: schedObj.endMinute,
          days: schedObj.days,
          strict: schedObj.strict,
          action: schedObj.strict ? "strict" : "mindful",
          enabled: true
        }];

    const webRules = [];
    const seen = new Set();
    if (Array.isArray(raw.blockedWebRules)) {
      for (const item of raw.blockedWebRules) {
        const norm = normalizeRule(item);
        if (norm && !seen.has(norm)) {
          seen.add(norm);
          webRules.push(norm);
          if (webRules.length >= MAX_CUSTOM_DOMAINS) break;
        }
      }
    }

    return {
      id: typeof raw.id === "string" && raw.id ? raw.id : "group_" + index,
      name: typeof raw.name === "string" && raw.name.trim() ? raw.name.trim() : "Nhóm " + (index + 1),
      colorKey: typeof raw.colorKey === "string" ? raw.colorKey : "teal",
      enabled: raw.enabled !== false,
      packages: Array.isArray(raw.packages) ? raw.packages.filter((p) => typeof p === "string") : [],
      rules: {
        mode: rulesObj.mode === "strict" ? "strict" : "mindful",
        basePause: clampInt(rulesObj.basePause, 0, 60, 5),
        extraPause: clampInt(rulesObj.extraPause, 0, 15, 3),
        maxSessionMin: clampInt(rulesObj.maxSessionMin, 1, 120, 15),
        maxDailyOpens: clampInt(rulesObj.maxDailyOpens, 0, 99, 5),
        maxDailyMinutes: clampInt(rulesObj.maxDailyMinutes, 0, 480, 30),
        cooldownMin: clampInt(rulesObj.cooldownMin, 0, 240, 0)
      },
      schedule: {
        enabled: Boolean(schedObj.enabled),
        outsideAction: normalizeAction(schedObj.outsideAction, "allow"),
        windows: windowsRaw.map((w, wIdx) => sanitizeWindow(w, wIdx))
      },
      pausedUntilMs: Math.max(0, Number(raw.pausedUntilMs) || 0),
      detoxUntilMs: Math.max(0, Number(raw.detoxUntilMs) || 0),
      blockedWebRules: webRules,
      contentRules: {
        blockYoutubeShorts: Boolean(contentObj.blockYoutubeShorts),
        blockFacebookReels: Boolean(contentObj.blockFacebookReels),
        blockInstagramReels: Boolean(contentObj.blockInstagramReels),
        blockZaloVideo: Boolean(contentObj.blockZaloVideo),
        blockShopeeVideo: Boolean(contentObj.blockShopeeVideo),
        blockWebFacebook: Boolean(contentObj.blockWebFacebook),
        blockWebInstagram: Boolean(contentObj.blockWebInstagram),
        blockWebTiktok: Boolean(contentObj.blockWebTiktok),
        blockWebYoutubeShorts: Boolean(contentObj.blockWebYoutubeShorts),
        action: normalizeContentAction(contentObj.action),
        uiHide: sanitizeUiHide(contentObj.uiHide)
      }
    };
  }

  const UI_HIDE_KEYS = [
    "ytHideHomeFeed", "ytHideSidebar", "ytHideRecommended", "ytHideLiveChat",
    "ytHidePlaylists", "ytHideEndScreenFeed", "ytHideEndScreenCards", "ytHideComments",
    "ytHideMixes", "ytHideExplore", "ytHideSubscriptions", "ytHideYouSection", "ytHideMoreSection",
    "fbHideNewsFeed", "fbHideStories", "fbHideWatch", "fbHideMarketplace",
    "fbHideRightSidebar", "fbHideSuggested",
    "igHideFeed", "igHideStories", "igHideExplore", "igHideSuggested",
    "ttHideForYou", "ttHideSidebar", "ttHideComments", "ttHideLive"
  ];

  function createEmptyUiHide() {
    const out = {};
    for (const k of UI_HIDE_KEYS) out[k] = false;
    return out;
  }

  function sanitizeUiHide(raw) {
    const src = raw && typeof raw === "object" ? raw : {};
    const out = createEmptyUiHide();
    for (const k of UI_HIDE_KEYS) out[k] = Boolean(src[k]);
    return out;
  }

  function parseBackupJson(rawText) {
    const cleaned = typeof rawText === "string" ? rawText.replace(/^\uFEFF/, "").trim() : rawText;
    const parsed = typeof cleaned === "string" ? JSON.parse(cleaned) : cleaned;
    let groupsRaw = null;
    let blockingEnabled = true;

    if (Array.isArray(parsed)) {
      groupsRaw = parsed;
    } else if (parsed && typeof parsed === "object") {
      if (typeof parsed.blockingEnabled === "boolean") {
        blockingEnabled = parsed.blockingEnabled;
      } else if (typeof parsed.BlockingEnabled === "boolean") {
        blockingEnabled = parsed.BlockingEnabled;
      }

      const nested = typeof parsed.appGroupsJson === "string"
        ? parsed.appGroupsJson
        : (typeof parsed.AppGroupsJson === "string" ? parsed.AppGroupsJson : "");
      if (nested.trim()) {
        groupsRaw = JSON.parse(nested.replace(/^\uFEFF/, ""));
      } else if (Array.isArray(parsed.groups)) {
        groupsRaw = parsed.groups;
      } else if (Array.isArray(parsed.Groups)) {
        groupsRaw = parsed.Groups;
      } else if (Array.isArray(parsed.appGroups)) {
        groupsRaw = parsed.appGroups;
      } else if (Array.isArray(parsed.AppGroups)) {
        groupsRaw = parsed.AppGroups;
      }
    }

    if (!Array.isArray(groupsRaw) || groupsRaw.length === 0) {
      throw new Error("File JSON không có danh sách nhóm hợp lệ.");
    }

    const groups = groupsRaw.map((g, idx) => sanitizeGroup(g, idx)).filter(Boolean);
    if (groups.length === 0) {
      throw new Error("Không tìm thấy nhóm ứng dụng hợp lệ nào trong file.");
    }

    return {
      app: "ColorOS Shield",
      backupVersion: 2,
      blockingEnabled,
      groups
    };
  }

  function windowDurationMinutes(win) {
    const start = win.startHour * 60 + win.startMinute;
    const end = win.endHour * 60 + win.endMinute;
    if (start === end) return 1440;
    return start < end ? end - start : (1440 - start) + end;
  }

  function isWithinWindow(win, date) {
    if (!win.enabled || !Array.isArray(win.days) || win.days.length === 0) return false;
    const nowMin = date.getHours() * 60 + date.getMinutes();
    const start = win.startHour * 60 + win.startMinute;
    const end = win.endHour * 60 + win.endMinute;
    const today = toCalendarDay(date);

    if (start === end) {
      return win.days.includes(today);
    }
    if (start < end) {
      return win.days.includes(today) && nowMin >= start && nowMin < end;
    }
    const yesterday = prevCalendarDay(today);
    return (nowMin >= start && win.days.includes(today)) ||
      (nowMin < end && win.days.includes(yesterday));
  }

  function resolveActionAt(group, date) {
    if (!group.schedule || !group.schedule.enabled) {
      return group.rules && group.rules.mode === "strict" ? "strict" : "mindful";
    }
    const matching = group.schedule.windows.filter((w) => isWithinWindow(w, date));
    if (matching.length === 0) {
      return group.schedule.outsideAction || "allow";
    }
    matching.sort((a, b) => {
      const diff = windowDurationMinutes(a) - windowDurationMinutes(b);
      if (diff !== 0) return diff;
      return actionSeverity(b.action) - actionSeverity(a.action);
    });
    return matching[0].action;
  }

  function isDetoxActiveNow(group, nowMs) {
    return (Number(group.detoxUntilMs) || 0) > nowMs;
  }

  function isPausedNow(group, nowMs) {
    if (isDetoxActiveNow(group, nowMs)) return false;
    return (Number(group.pausedUntilMs) || 0) > nowMs;
  }

  function groupActiveRank(group, nowMs) {
    if (isDetoxActiveNow(group, nowMs)) return 3;
    if (!group.enabled || isPausedNow(group, nowMs)) return null;
    const action = resolveActionAt(group, new Date(nowMs));
    if (action === "strict") return 2;
    if (action === "mindful") return 1;
    return null;
  }

  function isGroupStrictEnforcedNow(group, nowMs) {
    if (isDetoxActiveNow(group, nowMs)) return true;
    if (!group.enabled || isPausedNow(group, nowMs)) return false;
    return resolveActionAt(group, new Date(nowMs)) === "strict";
  }

  function findActiveStrictGroup(groups, nowMs) {
    for (const g of groups || []) {
      if (isGroupStrictEnforcedNow(g, nowMs)) return g;
    }
    return null;
  }

  function matchesBuiltInWeb(contentRules, host, path) {
    if (!contentRules) return null;
    if (contentRules.blockWebFacebook && matchRule(host, path, "facebook.com")) return "facebook.com";
    if (contentRules.blockWebInstagram && matchRule(host, path, "instagram.com")) return "instagram.com";
    if (contentRules.blockWebTiktok && matchRule(host, path, "tiktok.com")) return "tiktok.com";
    if (contentRules.blockWebYoutubeShorts && matchRule(host, path, "youtube.com/shorts")) return "youtube.com/shorts";
    return null;
  }

  function classifyShortVideo(host, path) {
    if (hostMatches(host, "youtube.com") && (path === "/shorts" || path.startsWith("/shorts/"))) {
      return { key: "blockYoutubeShorts", title: "YouTube Shorts", homeUrl: "https://www.youtube.com/" };
    }
    if (FACEBOOK_HOST_ALIASES.some((h) => hostMatches(host, h)) &&
        (path === "/reel" || path.startsWith("/reel/") || path === "/reels" || path.startsWith("/reels/"))) {
      return { key: "blockFacebookReels", title: "Facebook Reels", homeUrl: "https://www.facebook.com/" };
    }
    if (hostMatches(host, "instagram.com") &&
        (path === "/reel" || path.startsWith("/reel/") || path === "/reels" || path.startsWith("/reels/"))) {
      return { key: "blockInstagramReels", title: "Instagram Reels", homeUrl: "https://www.instagram.com/" };
    }
    return null;
  }

  function strictnessScore(group) {
    let score = 0;
    if (group.rules && group.rules.mode === "strict") score += 500;
    if (group.contentRules && group.contentRules.action === "overlay") score += 50;
    if (group.schedule && !group.schedule.enabled) score += 100;
    return score;
  }

  function evaluateUrl(groups, blockingEnabled, rawUrl, nowMs, tempAllows) {
    const parsed = parseUrl(rawUrl);
    if (!parsed) return null;
    const { host, path } = parsed;
    const list = Array.isArray(groups) ? groups : [];
    const allowsMap = tempAllows && typeof tempAllows === "object" ? tempAllows : {};
    const hasAnyDetox = list.some((g) => isDetoxActiveNow(g, nowMs));
    if (!blockingEnabled && !hasAnyDetox) return null;

    const shortInfo = classifyShortVideo(host, path);
    const hits = [];

    for (const group of list) {
      if (!blockingEnabled && !isDetoxActiveNow(group, nowMs)) continue;
      const rank = groupActiveRank(group, nowMs);
      if (rank === null) continue;

      const isStrict = isGroupStrictEnforcedNow(group, nowMs);
      const basePause = clampInt(group.rules && group.rules.basePause, 0, 60, 5);
      const maxSessionMin = clampInt(group.rules && group.rules.maxSessionMin, 1, 120, 15);
      const cr = group.contentRules || {};

      const shortMatched = shortInfo && (
        shortInfo.key === "blockYoutubeShorts"
          ? Boolean(cr.blockYoutubeShorts || cr.blockWebYoutubeShorts)
          : Boolean(cr[shortInfo.key])
      );

      if (shortMatched) {
        const allowKey = shortInfo.title.toLowerCase();
        if (!isStrict && (Number(allowsMap[allowKey]) || 0) > nowMs) {
          continue;
        }
        hits.push({
          rank,
          score: strictnessScore(group),
          group,
          rule: shortInfo.title,
          ruleKey: allowKey,
          detail: host + path,
          isShortVideo: true,
          homeUrl: shortInfo.homeUrl,
          isStrict,
          basePause,
          maxSessionMin,
          detoxUntilMs: Number(group.detoxUntilMs) || 0,
          action: normalizeContentAction(cr.action)
        });
        continue;
      }

      const webRule = matchesBuiltInWeb(cr, host, path) ||
        (Array.isArray(group.blockedWebRules)
          ? group.blockedWebRules.find((r) => matchRule(host, path, r))
          : null);
      if (webRule) {
        const allowKey = webRule.toLowerCase();
        if (!isStrict && (Number(allowsMap[allowKey]) || 0) > nowMs) {
          continue;
        }
        hits.push({
          rank,
          score: strictnessScore(group),
          group,
          rule: webRule,
          ruleKey: allowKey,
          detail: host,
          isShortVideo: false,
          homeUrl: null,
          isStrict,
          basePause,
          maxSessionMin,
          detoxUntilMs: Number(group.detoxUntilMs) || 0,
          action: normalizeContentAction(cr.action)
        });
      }
    }

    if (hits.length === 0) return null;
    hits.sort((a, b) => (b.rank - a.rank) || (b.score - a.score));
    return hits[0];
  }

  function getEffectiveShortRules(groups, blockingEnabled, nowMs) {
    const list = Array.isArray(groups) ? groups : [];
    const hasAnyDetox = list.some((g) => isDetoxActiveNow(g, nowMs));
    const result = {
      blockYoutubeShorts: false,
      ytAction: "back",
      blockFacebookReels: false,
      fbAction: "back",
      blockInstagramReels: false,
      igAction: "back",
      ttAction: "back",
      uiHide: createEmptyUiHide()
    };
    if (!blockingEnabled && !hasAnyDetox) return result;

    let ytBestRank = -1;
    let fbBestRank = -1;
    let igBestRank = -1;
    let ttBestRank = -1;

    for (const group of list) {
      if (!blockingEnabled && !isDetoxActiveNow(group, nowMs)) continue;
      const rank = groupActiveRank(group, nowMs);
      if (rank === null || !group.contentRules) continue;
      const act = normalizeContentAction(group.contentRules.action);

      if (group.contentRules.blockYoutubeShorts || group.contentRules.blockWebYoutubeShorts) {
        result.blockYoutubeShorts = true;
        if (rank > ytBestRank) {
          ytBestRank = rank;
          result.ytAction = act;
        }
      }
      if (group.contentRules.blockFacebookReels) {
        result.blockFacebookReels = true;
        if (rank > fbBestRank) {
          fbBestRank = rank;
          result.fbAction = act;
        }
      }
      if (group.contentRules.blockInstagramReels) {
        result.blockInstagramReels = true;
        if (rank > igBestRank) {
          igBestRank = rank;
          result.igAction = act;
        }
      }
      if (group.contentRules.uiHide && typeof group.contentRules.uiHide === "object") {
        for (const k of UI_HIDE_KEYS) {
          if (group.contentRules.uiHide[k]) {
            result.uiHide[k] = true;
            if (k.startsWith("tt") && rank > ttBestRank) {
              ttBestRank = rank;
              result.ttAction = act;
            }
          }
        }
      }
    }
    return result;
  }

  function formatRemaining(remainingMs) {
    if (remainingMs <= 0) return "0p";
    const totalMinutes = Math.ceil(remainingMs / 60000);
    const days = Math.floor(totalMinutes / 1440);
    const hours = Math.floor((totalMinutes % 1440) / 60);
    const mins = totalMinutes % 60;
    if (days > 0 && hours > 0) return days + "n " + hours + "g";
    if (days > 0) return days + "n";
    if (hours > 0 && mins > 0) return hours + "g " + mins + "p";
    if (hours > 0) return hours + "g";
    return mins + "p";
  }

  const api = {
    normalizeRule,
    parseUrl,
    matchRule,
    parseBackupJson,
    resolveActionAt,
    isDetoxActiveNow,
    isPausedNow,
    groupActiveRank,
    isGroupStrictEnforcedNow,
    findActiveStrictGroup,
    evaluateUrl,
    getEffectiveShortRules,
    formatRemaining
  };

  globalScope.ShieldRules = api;
})(typeof globalThis !== "undefined" ? globalThis : self);
