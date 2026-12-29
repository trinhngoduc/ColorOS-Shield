(function () {
  "use strict";

  const STYLE_ID = "coloros-shield-short-blocker-style";
  let currentRules = {
    blockYoutubeShorts: false,
    ytAction: "back",
    blockFacebookReels: false,
    fbAction: "back",
    blockInstagramReels: false,
    igAction: "back"
  };
  let lastUrl = location.href;
  let lastRedirectAt = 0;

  function hostname() {
    return (location.hostname || "").toLowerCase().replace(/^www\./, "");
  }

  function buildHideCss(host, rules) {
    const chunks = [];

    if ((host === "youtube.com" || host.endsWith(".youtube.com")) && rules.blockYoutubeShorts) {
      chunks.push(`
        ytd-reel-shelf-renderer,
        ytd-rich-shelf-renderer[is-shorts],
        ytd-guide-entry-renderer a[href^="/shorts"],
        ytd-mini-guide-entry-renderer a[href^="/shorts"],
        ytm-pivot-bar-item-renderer .pivot-shorts,
        ytd-video-renderer:has(a[href^="/shorts/"]),
        ytd-grid-video-renderer:has(a[href^="/shorts/"]),
        ytd-compact-video-renderer:has(a[href^="/shorts/"]),
        ytd-rich-item-renderer:has(a[href^="/shorts/"]),
        grid-shelf-view-model:has(a[href^="/shorts/"]),
        tp-yt-paper-tab:has(a[href*="/shorts"]) {
          display: none !important;
        }
      `);
    }

    if ((host === "facebook.com" || host.endsWith(".facebook.com") || host === "fb.com") && rules.blockFacebookReels) {
      chunks.push(`
        a[href="/reel/"],
        a[href^="/reel/"],
        a[href="/reels/"],
        a[href^="/reels/"],
        a[aria-label="Reels"],
        a[aria-label="Thước phim"],
        div[aria-label="Reels"],
        div[aria-label="Thước phim"] {
          display: none !important;
        }
      `);
    }

    if ((host === "instagram.com" || host.endsWith(".instagram.com")) && rules.blockInstagramReels) {
      chunks.push(`
        a[href="/reels/"],
        a[href^="/reels/"],
        a[href^="/reel/"] {
          display: none !important;
        }
      `);
    }

    return chunks.join("\n");
  }

  function applyStyle() {
    const css = buildHideCss(hostname(), currentRules).trim();
    let styleEl = document.getElementById(STYLE_ID);
    if (!css) {
      if (styleEl) styleEl.remove();
      return;
    }
    if (!styleEl) {
      styleEl = document.createElement("style");
      styleEl.id = STYLE_ID;
      (document.head || document.documentElement).appendChild(styleEl);
    }
    if (styleEl.textContent !== css) {
      styleEl.textContent = css;
    }
  }

  function enforceCurrentUrl() {
    const host = hostname();
    const path = (location.pathname || "").toLowerCase();
    const now = Date.now();
    if (now - lastRedirectAt < 800) return;

    let hitAction = null;
    let homeUrl = null;

    if ((host === "youtube.com" || host.endsWith(".youtube.com")) &&
        currentRules.blockYoutubeShorts &&
        (path === "/shorts" || path.startsWith("/shorts/"))) {
      hitAction = currentRules.ytAction;
      homeUrl = "https://www.youtube.com/";
    } else if ((host === "facebook.com" || host.endsWith(".facebook.com") || host === "fb.com") &&
        currentRules.blockFacebookReels &&
        (path === "/reel" || path.startsWith("/reel/") || path === "/reels" || path.startsWith("/reels/"))) {
      hitAction = currentRules.fbAction;
      homeUrl = "https://www.facebook.com/";
    } else if ((host === "instagram.com" || host.endsWith(".instagram.com")) &&
        currentRules.blockInstagramReels &&
        (path === "/reel" || path.startsWith("/reel/") || path === "/reels" || path.startsWith("/reels/"))) {
      hitAction = currentRules.igAction;
      homeUrl = "https://www.instagram.com/";
    }

    if (!hitAction) return;
    lastRedirectAt = now;

    if (hitAction === "overlay") {
      try {
        chrome.runtime.sendMessage({ type: "CHECK_URL", url: location.href });
      } catch (_e) {
        // Extension context reloaded.
      }
      return;
    }

    location.replace(homeUrl);
  }

  function refreshRules() {
    try {
      chrome.runtime.sendMessage({ type: "GET_SHORT_RULES" }, (resp) => {
        if (chrome.runtime.lastError || !resp || !resp.ok || !resp.shortRules) return;
        currentRules = resp.shortRules;
        applyStyle();
        enforceCurrentUrl();
      });
    } catch (_e) {
      // Ignore invalidated context.
    }
  }

  function onLocationMaybeChanged() {
    if (location.href !== lastUrl) {
      lastUrl = location.href;
      enforceCurrentUrl();
      applyStyle();
    }
  }

  window.addEventListener("popstate", onLocationMaybeChanged, true);
  window.addEventListener("yt-navigate-finish", onLocationMaybeChanged, true);
  setInterval(onLocationMaybeChanged, 450);
  setInterval(refreshRules, 30000);

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", () => {
      applyStyle();
      refreshRules();
    }, { once: true });
  }
  refreshRules();
})();
