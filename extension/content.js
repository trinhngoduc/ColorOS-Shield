(function () {
  "use strict";

  const STYLE_ID = "coloros-shield-ui-blocker-style";
  let currentRules = {
    blockYoutubeShorts: false,
    ytAction: "back",
    blockFacebookReels: false,
    fbAction: "back",
    blockInstagramReels: false,
    igAction: "back",
    uiHide: {}
  };
  let lastUrl = location.href;
  let lastRedirectAt = 0;

  function hostname() {
    return (location.hostname || "").toLowerCase().replace(/^www\./, "");
  }

  function buildHideCss(host, rules) {
    const chunks = [];
    const ui = rules.uiHide || {};

    // YouTube — Shorts + Unhook-style distraction hiding (NO ad-blocking)
    if (host === "youtube.com" || host.endsWith(".youtube.com")) {
      if (rules.blockYoutubeShorts) {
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

      if (ui.ytHideHomeFeed) {
        chunks.push(`
          ytd-browse[page-subtype="home"] #contents,
          ytd-browse[page-subtype="home"] #chips-wrapper,
          ytd-browse[page-subtype="home"] ytd-rich-grid-renderer,
          ytm-browse[page-subtype="home"] ytm-rich-grid-renderer {
            display: none !important;
          }
        `);
      }

      if (ui.ytHideSidebar) {
        chunks.push(`
          ytd-watch-flexy #secondary,
          ytd-watch-flexy #secondary-inner,
          ytd-watch-flexy #related {
            display: none !important;
          }
          ytd-watch-flexy #primary {
            max-width: 100% !important;
          }
        `);
      } else {
        if (ui.ytHideRecommended) {
          chunks.push(`
            ytd-watch-flexy #related,
            ytd-watch-next-secondary-results-renderer #items {
              display: none !important;
            }
          `);
        }
        if (ui.ytHideLiveChat) {
          chunks.push(`
            ytd-live-chat-frame,
            #chat-container,
            #chat {
              display: none !important;
            }
          `);
        }
        if (ui.ytHidePlaylists) {
          chunks.push(`
            ytd-playlist-panel-renderer#playlist,
            #secondary ytd-playlist-panel-renderer {
              display: none !important;
            }
          `);
        }
      }

      if (ui.ytHideEndScreenFeed) {
        chunks.push(`
          .ytp-endscreen-content,
          .html5-endscreen,
          .ytp-ce-video,
          .ytp-videowall-still {
            display: none !important;
          }
        `);
      }

      if (ui.ytHideEndScreenCards) {
        chunks.push(`
          .ytp-ce-element,
          .ytp-cards-teaser,
          .ytp-cards-button,
          .iv-branding {
            display: none !important;
          }
        `);
      }

      if (ui.ytHideComments) {
        chunks.push(`
          ytd-comments#comments,
          ytm-comments-entry-point-header-renderer,
          ytm-item-section-renderer[section-identifier="comment-item-section"] {
            display: none !important;
          }
        `);
      }

      if (ui.ytHideMixes) {
        chunks.push(`
          ytd-radio-renderer,
          ytd-compact-radio-renderer,
          ytd-rich-item-renderer:has(a[href*="start_radio="]),
          ytd-compact-video-renderer:has(a[href*="start_radio="]) {
            display: none !important;
          }
        `);
      }

      if (ui.ytHideExplore) {
        chunks.push(`
          ytd-guide-entry-renderer a[href^="/feed/explore"],
          ytd-guide-entry-renderer a[href^="/feed/trending"],
          ytd-guide-section-renderer:has(a[href^="/feed/trending"]),
          ytd-mini-guide-entry-renderer a[href^="/feed/explore"] {
            display: none !important;
          }
        `);
      }

      if (ui.ytHideSubscriptions) {
        chunks.push(`
          ytd-guide-entry-renderer a[href^="/feed/subscriptions"],
          ytd-mini-guide-entry-renderer a[href^="/feed/subscriptions"],
          ytd-browse[page-subtype="subscriptions"] #contents {
            display: none !important;
          }
        `);
      }
    }

    // Facebook — Reels + News Feed / Stories / Watch / Marketplace / Sidebar / Suggested
    if (host === "facebook.com" || host.endsWith(".facebook.com") || host === "fb.com") {
      if (rules.blockFacebookReels) {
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

      if (ui.fbHideNewsFeed) {
        chunks.push(`
          div[role="feed"],
          div[data-pagelet="FeedUnit_0"],
          div[data-pagelet^="FeedUnit_"],
          div[data-pagelet="MainFeed"] > div:not(:has([aria-label*="Story"])) {
            display: none !important;
          }
        `);
      }

      if (ui.fbHideStories) {
        chunks.push(`
          div[data-pagelet="Stories"],
          div[aria-label="Stories"],
          div[aria-label="Tin"],
          div[aria-label="Khay tin"] {
            display: none !important;
          }
        `);
      }

      if (ui.fbHideWatch) {
        chunks.push(`
          a[href^="/watch"],
          a[aria-label="Video"],
          a[aria-label="Watch"],
          div[data-pagelet="WatchFeed"] {
            display: none !important;
          }
        `);
      }

      if (ui.fbHideMarketplace) {
        chunks.push(`
          a[href^="/marketplace"],
          a[aria-label="Marketplace"] {
            display: none !important;
          }
        `);
      }

      if (ui.fbHideRightSidebar) {
        chunks.push(`
          div[role="complementary"],
          div[data-pagelet="RightRail"] {
            display: none !important;
          }
        `);
      }

      if (ui.fbHideSuggested) {
        chunks.push(`
          div[data-pagelet^="FeedUnit_"]:has(a[href*="/groups/"]),
          div[data-pagelet^="FeedUnit_"]:has([aria-label*="Suggested"]),
          div[data-pagelet^="FeedUnit_"]:has([aria-label*="Gợi ý"]) {
            display: none !important;
          }
        `);
      }
    }

    // Instagram — Reels + Home Feed / Stories / Explore / Suggested
    if (host === "instagram.com" || host.endsWith(".instagram.com")) {
      if (rules.blockInstagramReels) {
        chunks.push(`
          a[href="/reels/"],
          a[href^="/reels/"],
          a[href^="/reel/"] {
            display: none !important;
          }
        `);
      }

      if (ui.igHideFeed) {
        chunks.push(`
          main[role="main"] article,
          section main div[role="presentation"] article {
            display: none !important;
          }
        `);
      }

      if (ui.igHideStories) {
        chunks.push(`
          div[role="menu"] ul,
          main section div:has(> div > button[aria-label^="Story"]),
          main section div:has(> div > div[aria-label^="Story"]),
          main section div:has(> div > button[aria-label^="Tin"]) {
            display: none !important;
          }
        `);
      }

      if (ui.igHideExplore) {
        chunks.push(`
          a[href="/explore/"],
          a[href^="/explore/"] {
            display: none !important;
          }
        `);
      }

      if (ui.igHideSuggested) {
        chunks.push(`
          div:has(> div > a[href="/explore/people/"]) {
            display: none !important;
          }
        `);
      }
    }

    // TikTok — For You Feed / Sidebar / Comments / LIVE
    if (host === "tiktok.com" || host.endsWith(".tiktok.com")) {
      if (ui.ttHideForYou) {
        chunks.push(`
          div[data-e2e="recommend-list-item-container"],
          div[class*="DivItemContainerV2"] {
            display: none !important;
          }
        `);
      }

      if (ui.ttHideSidebar) {
        chunks.push(`
          div[data-e2e="nav-explore"],
          div[data-e2e="nav-live"],
          div[class*="DivSideNavContainer"],
          div[class*="DivDiscoverContainer"] {
            display: none !important;
          }
        `);
      }

      if (ui.ttHideComments) {
        chunks.push(`
          div[data-e2e="comment-list"],
          div[class*="DivCommentListContainer"],
          div[class*="DivCommentMain"] {
            display: none !important;
          }
        `);
      }

      if (ui.ttHideLive) {
        chunks.push(`
          a[href^="/live"],
          div[data-e2e="nav-live"] {
            display: none !important;
          }
        `);
      }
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
    const ui = currentRules.uiHide || {};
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
    } else if ((host === "facebook.com" || host.endsWith(".facebook.com") || host === "fb.com") &&
        ui.fbHideWatch &&
        (path === "/watch" || path.startsWith("/watch/"))) {
      hitAction = currentRules.fbAction;
      homeUrl = "https://www.facebook.com/";
    } else if ((host === "facebook.com" || host.endsWith(".facebook.com") || host === "fb.com") &&
        ui.fbHideMarketplace &&
        (path === "/marketplace" || path.startsWith("/marketplace/"))) {
      hitAction = currentRules.fbAction;
      homeUrl = "https://www.facebook.com/";
    } else if ((host === "instagram.com" || host.endsWith(".instagram.com")) &&
        currentRules.blockInstagramReels &&
        (path === "/reel" || path.startsWith("/reel/") || path === "/reels" || path.startsWith("/reels/"))) {
      hitAction = currentRules.igAction;
      homeUrl = "https://www.instagram.com/";
    } else if ((host === "instagram.com" || host.endsWith(".instagram.com")) &&
        ui.igHideExplore &&
        (path === "/explore" || path.startsWith("/explore/"))) {
      hitAction = currentRules.igAction;
      homeUrl = "https://www.instagram.com/";
    } else if ((host === "tiktok.com" || host.endsWith(".tiktok.com")) &&
        ui.ttHideLive &&
        (path === "/live" || path.startsWith("/live/"))) {
      hitAction = currentRules.ttAction || "back";
      homeUrl = "https://www.tiktok.com/";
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
  setInterval(refreshRules, 15000);

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", () => {
      applyStyle();
      refreshRules();
    }, { once: true });
  }
  refreshRules();
})();
