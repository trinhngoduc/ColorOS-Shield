(function () {
  "use strict";

  const STYLE_ID = "coloros-shield-ui-blocker-style";
  const HIDDEN_ATTR = "data-shield-hidden";
  const HIDDEN_SELECTOR = `[${HIDDEN_ATTR}="1"]`;

  let currentRules = {
    blockYoutubeShorts: false,
    ytAction: "back",
    blockFacebookReels: false,
    fbAction: "back",
    blockInstagramReels: false,
    igAction: "back",
    ttAction: "back",
    uiHide: {}
  };
  let lastUrl = location.href;
  let lastRedirectAt = 0;
  let tagTimer = null;
  let observer = null;

  function hostname() {
    return (location.hostname || "").toLowerCase().replace(/^www\./, "").replace(/^m\./, "");
  }

  function normText(s) {
    return (s || "")
      .toLowerCase()
      .normalize("NFD")
      .replace(/[\u0300-\u036f]/g, "")
      .replace(/đ/g, "d")
      .replace(/\s+/g, " ")
      .trim();
  }

  function isYoutubeHost(host) {
    return host === "youtube.com" || host.endsWith(".youtube.com");
  }

  function isFacebookHost(host) {
    return host === "facebook.com" || host.endsWith(".facebook.com") || host === "fb.com" || host === "fb.watch";
  }

  function isInstagramHost(host) {
    return host === "instagram.com" || host.endsWith(".instagram.com");
  }

  function isTiktokHost(host) {
    return host === "tiktok.com" || host.endsWith(".tiktok.com");
  }

  function isHomePath(pathname) {
    const p = (pathname || "/").toLowerCase().replace(/\/+$/, "");
    return p === "" || p === "/";
  }

  function isFacebookHomeUrl(pathname, search) {
    const p = (pathname || "/").toLowerCase().replace(/\/+$/, "") || "/";
    if (p === "/home.php") return true;
    if (p !== "/") return false;
    try {
      const sk = (new URLSearchParams(search || "").get("sk") || "").toLowerCase();
      return sk === "" || sk === "h_chr" || sk === "h_nor" || sk === "welcome";
    } catch (_e) {
      return true;
    }
  }

  function getHrefPath(href) {
    if (!href) return "";
    let s = String(href).trim();
    if (!s || s.startsWith("#") || s.startsWith("javascript:")) return "";
    try {
      const u = new URL(s, location.origin);
      if (!isFacebookHost(u.hostname.toLowerCase().replace(/^www\./, "").replace(/^m\./, ""))) {
        return "";
      }
      return (u.pathname || "/").toLowerCase().replace(/\/+$/, "") || "/";
    } catch (_e) {
      s = s.split("#")[0].split("?")[0].toLowerCase().replace(/\/+$/, "");
      return s || "";
    }
  }

  function getHrefSearchSk(href) {
    if (!href) return "";
    try {
      const u = new URL(String(href).trim(), location.origin);
      return (u.searchParams.get("sk") || "").toLowerCase();
    } catch (_e) {
      return "";
    }
  }

  function updateFacebookPageAttr(host) {
    const root = document.documentElement;
    if (!root) return;
    if (!isFacebookHost(host)) {
      if (root.hasAttribute("data-shield-fb-page")) {
        root.removeAttribute("data-shield-fb-page");
      }
      return;
    }
    const p = (location.pathname || "/").toLowerCase().replace(/\/+$/, "") || "/";
    let page = "other";
    if (isFacebookHomeUrl(location.pathname, location.search)) {
      page = "home";
    } else if (p === "/stories" || p.startsWith("/stories/")) {
      page = "stories";
    }
    if (root.getAttribute("data-shield-fb-page") !== page) {
      root.setAttribute("data-shield-fb-page", page);
    }
  }

  function markHidden(el, shouldHide, reasonKey) {
    if (!el || el.nodeType !== 1) return;
    if (shouldHide) {
      if (el.getAttribute(HIDDEN_ATTR) !== "1") {
        el.setAttribute(HIDDEN_ATTR, "1");
      }
      if (reasonKey && el.getAttribute("data-shield-rule") !== reasonKey) {
        el.setAttribute("data-shield-rule", reasonKey);
      }
    } else if (el.getAttribute(HIDDEN_ATTR) === "1") {
      el.removeAttribute(HIDDEN_ATTR);
      el.removeAttribute("data-shield-rule");
    }
  }

  function clearAllTagged() {
    const nodes = document.querySelectorAll(HIDDEN_SELECTOR);
    for (let i = 0; i < nodes.length; i++) {
      nodes[i].removeAttribute(HIDDEN_ATTR);
      nodes[i].removeAttribute("data-shield-rule");
    }
  }

  function buildHideCss(host, rules) {
    const chunks = [];
    const ui = rules.uiHide || {};

    // YouTube — Shorts + Unhook-style distraction hiding + sidebar section hiding (NO ad-blocking)
    if (isYoutubeHost(host)) {
      if (rules.blockYoutubeShorts) {
        chunks.push(`
          ytd-reel-shelf-renderer,
          ytd-rich-shelf-renderer[is-shorts],
          ytd-rich-section-renderer:has(ytd-rich-shelf-renderer[is-shorts]),
          ytd-rich-section-renderer:has(ytd-reel-shelf-renderer),
          ytd-rich-section-renderer:has(ytm-shorts-lockup-view-model),
          ytd-rich-section-renderer:has(ytm-shorts-lockup-view-model-v2),
          ytd-guide-entry-renderer:has(a[href^="/shorts"]),
          ytd-guide-entry-renderer:has(a[title="Shorts"]),
          ytd-mini-guide-entry-renderer:has(a[href^="/shorts"]),
          ytd-mini-guide-entry-renderer:has(a[title="Shorts"]),
          ytm-pivot-bar-item-renderer .pivot-shorts,
          ytm-shorts-lockup-view-model,
          ytm-shorts-lockup-view-model-v2,
          ytd-video-renderer:has(a#thumbnail[href^="/shorts/"]),
          ytd-video-renderer:has(a#video-title[href^="/shorts/"]),
          ytd-grid-video-renderer:has(a#thumbnail[href^="/shorts/"]),
          ytd-compact-video-renderer:has(a#thumbnail[href^="/shorts/"]),
          ytd-rich-item-renderer:has(a#thumbnail[href^="/shorts/"]),
          ytd-rich-item-renderer:has(ytm-shorts-lockup-view-model),
          ytd-rich-item-renderer:has(ytm-shorts-lockup-view-model-v2),
          grid-shelf-view-model:has(ytm-shorts-lockup-view-model),
          grid-shelf-view-model:has(ytm-shorts-lockup-view-model-v2),
          grid-shelf-view-model:has(a[href^="/shorts/"]),
          tp-yt-paper-tab:has(a[href*="/shorts"]),
          yt-tab-shape[tab-title="Shorts"] {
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
          ytd-guide-entry-renderer:has(a[href^="/feed/explore"]),
          ytd-guide-entry-renderer:has(a[href^="/feed/trending"]),
          ytd-guide-section-renderer:has(a[href^="/feed/trending"]),
          ytd-mini-guide-entry-renderer:has(a[href^="/feed/explore"]) {
            display: none !important;
          }
        `);
      }

      if (ui.ytHideSubscriptions) {
        chunks.push(`
          ytd-guide-entry-renderer:has(a[href^="/feed/subscriptions"]),
          ytd-mini-guide-entry-renderer:has(a[href^="/feed/subscriptions"]),
          ytd-guide-section-renderer:has(a[href^="/feed/subscriptions"]):not(:has(a[href^="/feed/playlists"])),
          ytd-browse[page-subtype="subscriptions"] #contents,
          ytd-browse[page-subtype="subscriptions"] #primary {
            display: none !important;
          }
        `);
      }

      if (ui.ytHideYouSection) {
        chunks.push(`
          ytd-guide-entry-renderer:has(a[href^="/feed/you"]),
          ytd-mini-guide-entry-renderer:has(a[href^="/feed/you"]),
          ytd-guide-entry-renderer:has(a[href^="/feed/history"]),
          ytd-guide-entry-renderer:has(a[href^="/playlist?list=WL"]),
          ytd-guide-entry-renderer:has(a[href^="/playlist?list=LL"]),
          ytd-guide-entry-renderer:has(a[href^="/feed/downloads"]),
          ytd-guide-entry-renderer:has(a[href^="/feed/courses"]),
          ytd-guide-entry-renderer:has(a[href^="/feed/clips"]),
          ytd-guide-entry-renderer:has(a[href*="studio.youtube.com"]) {
            display: none !important;
          }
        `);
      }

      if (ui.ytHideMoreSection) {
        chunks.push(`
          ytd-guide-section-renderer:has(a[href^="/premium"]),
          ytd-guide-section-renderer:has(a[href*="music.youtube.com"]),
          ytd-guide-section-renderer:has(a[href*="tv.youtube.com"]),
          ytd-guide-section-renderer:has(a[href*="youtubekids.com"]) {
            display: none !important;
          }
        `);
      }
    }

    // Facebook — Modern Comet DOM selectors (CSS + JS tagger hybrid, page-scoped)
    if (isFacebookHost(host)) {
      if (rules.blockFacebookReels) {
        chunks.push(`
          a[href="/reel"],
          a[href="/reel/"],
          a[href^="/reel/"],
          a[href^="/reel?"],
          a[href="/reels"],
          a[href="/reels/"],
          a[href^="/reels/"],
          a[href^="/reels?"],
          a[href*="facebook.com/reel/"],
          a[href*="facebook.com/reels"],
          a[href*="/reel/?"],
          a[href*="/reels/?"],
          a[aria-label="Reels" i],
          a[aria-label="Thước phim" i],
          div[role="link"][aria-label="Reels" i],
          div[role="link"][aria-label="Thước phim" i],
          [role="banner"] li:has(a[href*="/reel"]),
          [role="navigation"] li:has(a[href*="/reel"]),
          [role="banner"] li:has([aria-label="Reels" i]),
          [role="banner"] li:has([aria-label="Thước phim" i]),
          [role="navigation"] li:has([aria-label="Reels" i]),
          [role="navigation"] li:has([aria-label="Thước phim" i]),
          div[role="listitem"]:has(a[href^="/reel"]),
          div[role="listitem"]:has(a[href*="facebook.com/reel"]) {
            display: none !important;
          }
        `);
      }

      if (ui.fbHideNewsFeed) {
        chunks.push(`
          html[data-shield-fb-page="home"] [role="main"] div[role="feed"],
          html[data-shield-fb-page="home"] [role="main"] div[data-pagelet^="FeedUnit_"],
          html[data-shield-fb-page="home"] [role="main"] div[data-pagelet*="MainFeed"],
          html[data-shield-fb-page="home"] [role="main"] div[data-pagelet*="NewsFeed"],
          html[data-shield-fb-page="home"] [role="main"] [aria-posinset],
          html[data-shield-fb-page="home"] #m_newsfeed_stream,
          html[data-shield-fb-page="home"] div[data-sigil*="feed"] {
            display: none !important;
          }
        `);
      }

      if (ui.fbHideStories) {
        chunks.push(`
          html:not([data-shield-fb-page="stories"]) div[data-pagelet*="Stories"],
          html:not([data-shield-fb-page="stories"]) [role="main"] div[aria-label="Stories" i],
          html:not([data-shield-fb-page="stories"]) [role="main"] div[aria-label="Tin" i],
          html:not([data-shield-fb-page="stories"]) [role="main"] div[aria-label="Khay tin" i],
          html:not([data-shield-fb-page="stories"]) [role="main"] div[role="region"][aria-label*="stories" i],
          html:not([data-shield-fb-page="stories"]) [role="main"] div[role="region"][aria-label*="khay tin" i] {
            display: none !important;
          }
        `);
      }

      if (ui.fbHideWatch) {
        chunks.push(`
          [role="banner"] a[href="/watch"],
          [role="banner"] a[href^="/watch/"],
          [role="banner"] a[href^="/watch?"],
          [role="banner"] a[href*="facebook.com/watch"],
          [role="banner"] a[href="/video"],
          [role="banner"] a[href="/video/"],
          [role="banner"] a[href^="/video?"],
          [role="banner"] a[href="/videos"],
          [role="banner"] a[href="/videos/"],
          [role="banner"] a[href^="/videos?"],
          [role="banner"] a[aria-label="Video" i],
          [role="banner"] a[aria-label="Watch" i],
          [role="banner"] li:has(a[href*="/watch"]),
          [role="banner"] li:has(a[href="/video"]),
          [role="banner"] li:has(a[href="/video/"]),
          [role="banner"] li:has(a[href="/videos"]),
          [role="banner"] li:has(a[href="/videos/"]),
          [role="banner"] li:has(a[aria-label="Video" i]),
          [role="banner"] li:has(a[aria-label="Watch" i]),
          [role="navigation"] a[href="/watch"],
          [role="navigation"] a[href^="/watch/"],
          [role="navigation"] a[href^="/watch?"],
          [role="navigation"] a[href*="facebook.com/watch"],
          [role="navigation"] a[href="/video"],
          [role="navigation"] a[href="/video/"],
          [role="navigation"] a[href^="/video?"],
          [role="navigation"] a[href="/videos"],
          [role="navigation"] a[href="/videos/"],
          [role="navigation"] a[href^="/videos?"],
          [role="navigation"] a[aria-label="Video" i],
          [role="navigation"] a[aria-label="Watch" i],
          [role="navigation"] li:has(a[href*="/watch"]),
          [role="navigation"] li:has(a[href="/video"]),
          [role="navigation"] li:has(a[href="/video/"]),
          [role="navigation"] li:has(a[href="/videos"]),
          [role="navigation"] li:has(a[href="/videos/"]),
          [role="navigation"] li:has(a[aria-label="Video" i]),
          [role="navigation"] li:has(a[aria-label="Watch" i]),
          div[data-pagelet="WatchFeed"],
          div[data-pagelet*="WatchFeed"] {
            display: none !important;
          }
        `);
      }

      if (ui.fbHideMarketplace) {
        chunks.push(`
          [role="banner"] a[href="/marketplace"],
          [role="banner"] a[href^="/marketplace/"],
          [role="banner"] a[href^="/marketplace?"],
          [role="banner"] a[href*="facebook.com/marketplace"],
          [role="banner"] a[aria-label="Marketplace" i],
          [role="banner"] li:has(a[href*="/marketplace"]),
          [role="banner"] li:has(a[aria-label="Marketplace" i]),
          [role="navigation"] a[href="/marketplace"],
          [role="navigation"] a[href^="/marketplace/"],
          [role="navigation"] a[href^="/marketplace?"],
          [role="navigation"] a[href*="facebook.com/marketplace"],
          [role="navigation"] a[aria-label="Marketplace" i],
          [role="navigation"] li:has(a[href*="/marketplace"]),
          [role="navigation"] li:has(a[aria-label="Marketplace" i]) {
            display: none !important;
          }
        `);
      }

      if (ui.fbHideRightSidebar) {
        chunks.push(`
          div[role="complementary"],
          div[data-pagelet*="RightRail"] {
            display: none !important;
          }
        `);
      }
    }

    // Instagram — Reels + Home Feed / Stories / Explore / Suggested
    if (isInstagramHost(host)) {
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
          main section div:has(> div > button[aria-label^="Tin"]),
          main section div:has(> div > div[aria-label^="Tin"]) {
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
    if (isTiktokHost(host)) {
      if (ui.ttHideForYou) {
        chunks.push(`
          div[data-e2e="recommend-list-item-container"],
          article[data-e2e="recommend-list-item-container"],
          div[data-e2e="feed-video"],
          div[class*="DivItemContainerV2"],
          div[class*="DivVideoFeedV2"] {
            display: none !important;
          }
        `);
      }

      if (ui.ttHideSidebar) {
        chunks.push(`
          div[data-e2e="nav-explore"],
          div[data-e2e="nav-live"],
          aside[aria-label],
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
          div[class*="DivCommentMain"],
          div[class*="DivCommentSidebar"] {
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

    if (chunks.length > 0 || hasAnyUiRule(rules)) {
      chunks.unshift(`${HIDDEN_SELECTOR} { display: none !important; }`);
    }

    return chunks.join("\n");
  }

  function hasAnyUiRule(rules) {
    if (!rules) return false;
    if (rules.blockYoutubeShorts || rules.blockFacebookReels || rules.blockInstagramReels) return true;
    const ui = rules.uiHide || {};
    return Object.keys(ui).some((k) => Boolean(ui[k]));
  }

  function isYtPlaylistHref(href) {
    const h = (href || "").toLowerCase();
    if (!h) return false;
    if (h.startsWith("/feed/playlists")) return true;
    if (h.includes("/playlist?list=")) {
      try {
        const list = (new URL(href, location.origin).searchParams.get("list") || "").toUpperCase();
        return Boolean(list) && list !== "WL" && list !== "LL";
      } catch (_e) {
        return !/[?&]list=(wl|ll)(&|$)/i.test(h);
      }
    }
    return false;
  }

  function isYtPlaylistsEntry(el) {
    if (!el || el.nodeType !== 1) return false;
    const link = el.querySelector && el.querySelector("a");
    const href = (link && link.getAttribute("href")) || "";
    if (isYtPlaylistHref(href)) return true;
    const txt = normText(el.textContent);
    return txt === "danh sach phat" || txt === "playlists";
  }

  function isYtHomeEntry(el) {
    if (!el || el.nodeType !== 1) return false;
    const link = el.querySelector && el.querySelector("a");
    const href = (link && link.getAttribute("href")) || "";
    if (href === "/" || /^\/\?/.test(href)) return true;
    const txt = normText(el.textContent);
    return txt === "trang chu" || txt === "home";
  }

  function sectionHasPlaylists(sec) {
    if (!sec || !sec.querySelectorAll) return false;
    const links = sec.querySelectorAll('a[href^="/feed/playlists"], a[href*="/playlist?list="]');
    for (let i = 0; i < links.length; i++) {
      if (isYtPlaylistHref(links[i].getAttribute("href"))) return true;
    }
    const entries = sec.querySelectorAll("ytd-guide-entry-renderer");
    for (let i = 0; i < entries.length; i++) {
      if (isYtPlaylistsEntry(entries[i])) return true;
    }
    return false;
  }

  function isYtYouUnwantedEntry(href, txt) {
    const h = (href || "").toLowerCase();
    if (
      h.startsWith("/feed/you") ||
      h.startsWith("/feed/history") ||
      h.startsWith("/feed/downloads") ||
      h.startsWith("/feed/courses") ||
      h.startsWith("/feed/clips") ||
      h.includes("studio.youtube.com") ||
      /[?&]list=(wl|ll)(&|$)/i.test(h)
    ) {
      return true;
    }
    return (
      txt === "ban" ||
      txt === "you" ||
      txt === "video da xem" ||
      txt === "history" ||
      txt === "video cua ban" ||
      txt === "your videos" ||
      txt === "xem sau" ||
      txt === "watch later" ||
      txt === "video da thich" ||
      txt === "liked videos" ||
      txt === "noi dung tai xuong" ||
      txt === "downloads" ||
      txt === "khoa hoc cua ban" ||
      txt === "your courses" ||
      txt === "doan video cua ban" ||
      txt === "your clips"
    );
  }

  function tagYoutubeDom(ui, rules) {
    const sections = document.querySelectorAll("ytd-guide-section-renderer");
    for (let i = 0; i < sections.length; i++) {
      const sec = sections[i];
      const titleEl = sec.querySelector("#guide-section-title, h3");
      const titleNorm = normText(titleEl ? titleEl.textContent : "");
      const hasSubFeedLink = Boolean(sec.querySelector('a[href^="/feed/subscriptions"]'));
      const channelLinks = sec.querySelectorAll('a[href^="/@"], a[href^="/channel/"], a[href^="/c/"]');
      const hasHistoryOrWl = Boolean(sec.querySelector('a[href^="/feed/history"], a[href^="/playlist?list=WL"], a[href^="/feed/you"]'));
      const hasExploreLink = Boolean(sec.querySelector('a[href^="/feed/trending"], a[href^="/feed/explore"], a[href^="/gaming"], a[href^="/podcasts"]'));
      const hasMoreLink = Boolean(sec.querySelector('a[href^="/premium"], a[href*="music.youtube.com"], a[href*="tv.youtube.com"], a[href*="youtubekids.com"]'));
      const keepForPlaylists = sectionHasPlaylists(sec);

      let hideRule = null;
      if (ui.ytHideSubscriptions && !keepForPlaylists) {
        if (hasSubFeedLink ||
            titleNorm === "kenh dang ky" ||
            titleNorm === "subscriptions" ||
            (!hasHistoryOrWl && !hasExploreLink && !hasMoreLink && channelLinks.length >= 2)) {
          hideRule = "ytHideSubscriptions";
        }
      }
      if (!hideRule && ui.ytHideYouSection) {
        const isYouSection = hasHistoryOrWl || titleNorm === "ban" || titleNorm === "you";
        if (isYouSection && !keepForPlaylists) {
          hideRule = "ytHideYouSection";
        } else if (titleEl && (titleNorm === "ban" || titleNorm === "you")) {
          markHidden(titleEl, true, "ytYouTitle");
        }
      } else if (titleEl && titleEl.getAttribute("data-shield-rule") === "ytYouTitle") {
        markHidden(titleEl, false);
      }
      if (!hideRule && ui.ytHideExplore && !keepForPlaylists) {
        if (hasExploreLink || titleNorm === "kham pha" || titleNorm === "explore") {
          hideRule = "ytHideExplore";
        }
      }
      if (!hideRule && ui.ytHideMoreSection && !keepForPlaylists) {
        if (hasMoreLink ||
            titleNorm === "khac" ||
            titleNorm === "dich vu khac cua youtube" ||
            titleNorm.startsWith("more from youtube")) {
          hideRule = "ytHideMoreSection";
        }
      }

      if (hideRule) {
        markHidden(sec, true, hideRule);
      } else if (sec.getAttribute(HIDDEN_ATTR) === "1") {
        markHidden(sec, false);
      }
    }

    // Handle YouTube guide entries (Shorts / Bạn — keep Danh sách phát / Khác / Kênh đăng ký)
    const entries = document.querySelectorAll("ytd-guide-entry-renderer, ytd-mini-guide-entry-renderer");
    for (let i = 0; i < entries.length; i++) {
      const entry = entries[i];
      const link = entry.querySelector("a");
      const href = (link && link.getAttribute("href")) || "";
      const txt = normText(entry.textContent);
      let hideEntry = false;

      if (rules.blockYoutubeShorts && (href.startsWith("/shorts") || txt === "shorts")) {
        hideEntry = true;
      } else if (ui.ytHideSubscriptions && (href.startsWith("/feed/subscriptions") || txt === "kenh dang ky" || txt === "subscriptions")) {
        hideEntry = true;
      } else if (ui.ytHideYouSection && !isYtPlaylistsEntry(entry) && !isYtHomeEntry(entry) && isYtYouUnwantedEntry(href, txt)) {
        hideEntry = true;
      } else if (ui.ytHideMoreSection && (txt === "khac" || txt === "more from youtube")) {
        hideEntry = true;
      } else if (ui.ytHideExplore && (href.startsWith("/feed/explore") || href.startsWith("/feed/trending"))) {
        hideEntry = true;
      }

      if (hideEntry) {
        markHidden(entry, true, "ytEntry");
      } else if (entry.getAttribute("data-shield-rule") === "ytEntry") {
        markHidden(entry, false);
      }
    }

    // Also hide standalone collapsible sections (keep You collapsible section when it contains Playlists)
    const collapsibles = document.querySelectorAll("ytd-guide-collapsible-section-entry-renderer");
    for (let i = 0; i < collapsibles.length; i++) {
      const col = collapsibles[i];
      const headerEl = col.querySelector("#header-entry, #section-header");
      const headerTxt = normText(headerEl?.textContent || "");
      const hasSubChannels = col.querySelectorAll('a[href^="/@"], a[href^="/channel/"]').length >= 1;
      const hasHistory = Boolean(col.querySelector('a[href^="/feed/history"], a[href^="/playlist?list=WL"], a[href^="/feed/you"]'));
      const keepForPlaylists = sectionHasPlaylists(col);
      let hideCol = false;

      if (ui.ytHideSubscriptions && !keepForPlaylists && (headerTxt.includes("kenh dang ky") || headerTxt.includes("subscriptions") || (!hasHistory && hasSubChannels))) {
        hideCol = true;
      } else if (ui.ytHideYouSection && (hasHistory || headerTxt === "ban" || headerTxt === "you")) {
        if (!keepForPlaylists) {
          hideCol = true;
        } else if (headerEl) {
          markHidden(headerEl, true, "ytYouHeader");
        }
      } else if (headerEl && headerEl.getAttribute("data-shield-rule") === "ytYouHeader") {
        markHidden(headerEl, false);
      }
      if (!hideCol && ui.ytHideMoreSection && !keepForPlaylists && (headerTxt.startsWith("khac") || headerTxt.startsWith("more from"))) {
        hideCol = true;
      }

      if (hideCol) {
        markHidden(col, true, "ytCollapsible");
      } else if (col.getAttribute("data-shield-rule") === "ytCollapsible") {
        markHidden(col, false);
      }
    }

    // Shorts lockup shelves on search / home / watch (never hide ytd-item-section-renderer because
    // YouTube Search wraps all 20 normal video results + a Shorts shelf inside the same section!)
    if (rules.blockYoutubeShorts) {
      const shelves = document.querySelectorAll("ytd-rich-section-renderer, ytd-reel-shelf-renderer, grid-shelf-view-model");
      for (let i = 0; i < shelves.length; i++) {
        const sh = shelves[i];
        const isShorts = sh.tagName === "YTD-REEL-SHELF-RENDERER" ||
          Boolean(sh.querySelector('ytd-rich-shelf-renderer[is-shorts], ytd-reel-shelf-renderer, ytm-shorts-lockup-view-model, ytm-shorts-lockup-view-model-v2, ytd-reel-item-renderer'));
        if (isShorts) {
          markHidden(sh, true, "ytShortsShelf");
        } else if (sh.getAttribute("data-shield-rule") === "ytShortsShelf") {
          markHidden(sh, false);
        }
      }
      // Clear any legacy tags on ytd-item-section-renderer if recycled during SPA navigation
      const recycled = document.querySelectorAll('ytd-item-section-renderer[data-shield-rule="ytShortsShelf"]');
      for (let i = 0; i < recycled.length; i++) markHidden(recycled[i], false);
    } else {
      const prev = document.querySelectorAll('[data-shield-rule="ytShortsShelf"]');
      for (let i = 0; i < prev.length; i++) markHidden(prev[i], false);
    }
  }

  function clearRuleTags(ruleName) {
    const prev = document.querySelectorAll(`[data-shield-rule="${ruleName}"]`);
    for (let i = 0; i < prev.length; i++) markHidden(prev[i], false);
  }

  function isInsideProtectedFacebookChrome(el) {
    if (!el || !el.closest) return false;
    return Boolean(
      el.closest('[role="banner"], [role="navigation"], [role="dialog"], [role="menu"], [role="listbox"], [data-pagelet="ChatTab"], [data-pagelet="MessengerDock"], [aria-label="Chats" i], [aria-label="Đoạn chat" i]')
    );
  }

  function isFacebookComposerNode(el) {
    if (!el || el.nodeType !== 1) return false;
    if (el.querySelector && el.querySelector('a[href*="/composer"], [aria-label*="create a post" i], [aria-label*="tao bai viet" i], [aria-label*="tạo bài viết" i], [aria-label*="what\'s on your mind" i], [aria-label*="bạn đang nghĩ gì" i]')) {
      return true;
    }
    const raw = (el.textContent || "").trim();
    if (!raw || raw.length > 260) return false;
    const txt = normText(raw);
    return (
      txt.includes("ban dang nghi gi") ||
      txt.includes("what's on your mind") ||
      txt.includes("whats on your mind") ||
      txt.includes("tao bai viet") ||
      txt.includes("create a post")
    );
  }

  function isFacebookStoriesNode(el) {
    if (!el || el.nodeType !== 1) return false;
    if (el.matches && el.matches('[data-pagelet*="Stories"], [aria-label="Stories" i], [aria-label="Tin" i], [aria-label="Khay tin" i], [role="region"][aria-label*="stories" i], [role="region"][aria-label*="khay tin" i]')) {
      return true;
    }
    if (el.querySelector && el.querySelector('[data-pagelet*="Stories"], a[href*="/stories/create"], [aria-label="Stories" i], [aria-label="Tin" i], [aria-label="Khay tin" i], [aria-label="Create story" i], [aria-label="Tạo tin" i]')) {
      return true;
    }
    return false;
  }

  function hasFacebookPostMarker(el) {
    if (!el || el.nodeType !== 1 || !el.querySelector) return false;
    return Boolean(
      el.matches('[role="feed"], [role="article"], [aria-posinset], [data-pagelet^="FeedUnit_"], [data-pagelet*="MainFeed"], [data-ad-rendering-role="story_message"], [data-ad-rendering-role="like_button"], [data-ad-comet-preview="message"], [data-ad-preview="message"]') ||
      el.querySelector('[role="article"], [aria-posinset], [data-pagelet^="FeedUnit_"], [data-ad-rendering-role="story_message"], [data-ad-rendering-role="like_button"], [data-ad-comet-preview="message"], [data-ad-preview="message"], a[href*="/posts/"], a[href*="/permalink"], a[href*="/share/"]')
    );
  }

  function countDirectPostChildren(parent) {
    if (!parent || !parent.children) return 0;
    let count = 0;
    for (let i = 0; i < parent.children.length; i++) {
      const ch = parent.children[i];
      if (hasFacebookPostMarker(ch) || (ch.querySelector && ch.querySelector('a[href*="/reel/"]'))) {
        count++;
        if (count >= 2) return count;
      }
    }
    return count;
  }

  function findFacebookCardContainer(node, mainEl) {
    let cur = node;
    let best = node;
    while (cur && cur !== mainEl && cur.parentElement && cur.parentElement !== mainEl) {
      const parent = cur.parentElement;
      if (isInsideProtectedFacebookChrome(parent)) break;
      if (cur.getAttribute("data-pagelet") && cur.getAttribute("data-pagelet").startsWith("FeedUnit_")) {
        return cur;
      }
      if (cur.hasAttribute && cur.hasAttribute("aria-posinset")) {
        return cur;
      }
      if (cur.getAttribute("role") === "article") {
        best = cur;
        if (parent.getAttribute("role") === "feed") return cur;
        cur = parent;
        continue;
      }
      if (parent.getAttribute("role") === "feed") {
        return cur;
      }
      // Never climb into a wrapper that mixes Composer/Stories with a feed card.
      if (isFacebookComposerNode(parent) || isFacebookStoriesNode(parent)) {
        return best;
      }
      // If parent already contains multiple distinct post/card children, cur is the single card wrapper.
      if (countDirectPostChildren(parent) >= 2) {
        return cur;
      }
      if (cur.getAttribute("role") === "region") {
        best = cur;
      }
      // Stop if parent holds chrome columns alongside content.
      if (parent.children.length >= 2 && parent.querySelector &&
          (parent.querySelector('[role="complementary"]') || parent.querySelector('[role="navigation"]'))) {
        return best;
      }
      best = cur;
      cur = parent;
    }
    if (best && (best === mainEl || isFacebookComposerNode(best) || isFacebookStoriesNode(best))) {
      return null;
    }
    return best;
  }

  function getFacebookFeedPostUnits(main) {
    const units = new Set();
    const direct = main.querySelectorAll('[role="feed"] > div, [data-pagelet^="FeedUnit_"], [aria-posinset], [role="article"]');
    for (let i = 0; i < direct.length; i++) {
      const el = direct[i];
      if (isInsideProtectedFacebookChrome(el)) continue;
      if (el.getAttribute("role") === "article" && el.parentElement && el.parentElement.closest('[role="article"]')) {
        continue; // Skip comment articles nested inside a post.
      }
      units.add(el);
    }
    const markers = main.querySelectorAll(
      '[data-ad-rendering-role="story_message"], [data-ad-rendering-role="like_button"], [data-ad-rendering-role="profile_name"], [data-ad-comet-preview="message"], [data-ad-preview="message"]'
    );
    for (let i = 0; i < markers.length; i++) {
      if (isInsideProtectedFacebookChrome(markers[i])) continue;
      const card = findFacebookCardContainer(markers[i], main);
      if (card && card !== main && !isFacebookComposerNode(card) && !isFacebookStoriesNode(card)) {
        units.add(card);
      }
    }
    return Array.from(units);
  }

  function isElementProtectedColumn(el) {
    if (!el || el.nodeType !== 1) return true;
    if (el.matches && el.matches('[role="banner"], [role="navigation"], [role="complementary"], [role="dialog"]')) {
      return true;
    }
    if (el.querySelector && el.querySelector('[role="banner"], [role="navigation"], [role="complementary"]')) {
      return true;
    }
    return false;
  }

  function hideFacebookNewsFeed(main) {
    const feedRoots = main.querySelectorAll(
      '[role="feed"], [data-pagelet*="MainFeed"], [data-pagelet*="NewsFeed"], [data-pagelet^="FeedUnit_"], [aria-posinset], #m_newsfeed_stream'
    );
    for (let i = 0; i < feedRoots.length; i++) {
      if (!isInsideProtectedFacebookChrome(feedRoots[i]) && !isFacebookComposerNode(feedRoots[i]) && !isFacebookStoriesNode(feedRoots[i])) {
        markHidden(feedRoots[i], true, "fbNewsFeed");
      }
    }

    // Strategy 1: Modern Comet accessibility heading ("Feed posts" / "Bài viết trên Bảng tin" / ...)
    const feedHeadingLabels = new Set([
      "feed posts",
      "news feed posts",
      "news feed",
      "home feed",
      "most recent",
      "bai viet tren bang tin",
      "bai viet tren bang feed",
      "bai viet moi",
      "bang tin",
      "bang feed"
    ]);
    const headings = main.querySelectorAll("h1, h2, h3, h4");
    for (let i = 0; i < headings.length; i++) {
      const h = headings[i];
      if (isInsideProtectedFacebookChrome(h)) continue;
      if (h.closest('[role="complementary"]')) continue;
      const txt = normText(h.textContent);
      if (!feedHeadingLabels.has(txt)) continue;

      let anchor = h;
      while (anchor && anchor !== main && anchor.parentElement && anchor.parentElement !== main) {
        if (anchor.nextElementSibling && !isElementProtectedColumn(anchor.nextElementSibling)) {
          break;
        }
        anchor = anchor.parentElement;
      }
      let sib = anchor ? anchor.nextElementSibling : null;
      while (sib) {
        if (!isElementProtectedColumn(sib) && !isFacebookComposerNode(sib) && !isFacebookStoriesNode(sib)) {
          markHidden(sib, true, "fbNewsFeed");
        }
        sib = sib.nextElementSibling;
      }
      if (anchor && anchor !== main && !isFacebookComposerNode(anchor) && !isFacebookStoriesNode(anchor) && !isElementProtectedColumn(anchor)) {
        markHidden(anchor, true, "fbNewsFeed");
      }
    }

    // Strategy 2: Hide post cards found via modern Comet data-ad-* / aria-posinset / article markers
    const postUnits = getFacebookFeedPostUnits(main);
    for (let i = 0; i < postUnits.length; i++) {
      const card = postUnits[i];
      if (!isFacebookComposerNode(card) && !isFacebookStoriesNode(card) && !isElementProtectedColumn(card)) {
        markHidden(card, true, "fbNewsFeed");
      }
    }

    // Strategy 3: Hide feed siblings after Composer/Stories inside the center column (survives obfuscated DOMs)
    const anchors = main.querySelectorAll('a[href*="/composer"], a[href*="/stories/create"], [aria-label*="create a post" i], [aria-label*="tạo bài viết" i]');
    for (let i = 0; i < anchors.length; i++) {
      const a = anchors[i];
      if (isInsideProtectedFacebookChrome(a)) continue;
      let node = a;
      while (node && node !== main && node.parentElement && node.parentElement !== main) {
        const parent = node.parentElement;
        if (isElementProtectedColumn(parent)) break;
        const sibs = parent.children;
        let sawFeedAfter = false;
        let afterAnchor = false;
        if (sibs.length >= 2) {
          for (let j = 0; j < sibs.length; j++) {
            const sib = sibs[j];
            if (sib === node || sib.contains(node)) {
              afterAnchor = true;
              continue;
            }
            if (!afterAnchor) continue;
            if (isElementProtectedColumn(sib) || isFacebookComposerNode(sib) || isFacebookStoriesNode(sib)) continue;
            if (hasFacebookPostMarker(sib) ||
                sib.querySelector('[role="progressbar"], [data-visualcompletion="loading-state"]')) {
              sawFeedAfter = true;
              break;
            }
          }
        }
        if (sawFeedAfter) {
          let afterNode = false;
          for (let j = 0; j < sibs.length; j++) {
            const sib = sibs[j];
            if (sib === node || sib.contains(node)) {
              afterNode = true;
              continue;
            }
            if (!afterNode) continue;
            if (isElementProtectedColumn(sib) || isFacebookComposerNode(sib) || isFacebookStoriesNode(sib)) continue;
            if (hasFacebookPostMarker(sib) ||
                sib.querySelector('[role="progressbar"], [data-visualcompletion="loading-state"]') ||
                (sib.textContent || "").trim().length > 160) {
              markHidden(sib, true, "fbNewsFeed");
            }
          }
        }
        node = parent;
      }
    }

    // Strategy 4: Hide infinite-scroll loading indicators on Home so no blank spinner stays
    const loaders = main.querySelectorAll('[role="progressbar"], [data-visualcompletion="loading-state"]');
    for (let i = 0; i < loaders.length; i++) {
      const ld = loaders[i];
      if (isInsideProtectedFacebookChrome(ld) || isFacebookComposerNode(ld) || isFacebookStoriesNode(ld)) continue;
      markHidden(ld, true, "fbNewsFeed");
    }
  }

  function hideFacebookStories(main) {
    const triggers = main.querySelectorAll(
      'a[href*="/stories/create"], [aria-label="Stories" i], [aria-label="Tin" i], [aria-label="Khay tin" i], [aria-label="Create story" i], [aria-label="Create a story" i], [aria-label="Tạo tin" i], [data-pagelet*="Stories"]'
    );
    for (let i = 0; i < triggers.length; i++) {
      const el = triggers[i];
      if (isInsideProtectedFacebookChrome(el)) continue;
      if (el.closest('[role="complementary"]')) continue;
      if (el.closest('[data-ad-rendering-role="story_message"], [data-ad-comet-preview="message"], [data-ad-preview="message"]')) continue;

      let tray = el.closest('[data-pagelet*="Stories"], [role="region"][aria-label*="stories" i], [role="region"][aria-label*="khay tin" i], div[aria-label="Stories" i], div[aria-label="Tin" i]');
      if (!tray || tray === main) {
        let cur = el;
        let best = el;
        while (cur && cur !== main && cur.parentElement && cur.parentElement !== main) {
          const parent = cur.parentElement;
          if (isElementProtectedColumn(parent) || isFacebookComposerNode(parent)) break;
          if (parent.querySelector && parent.querySelector('[aria-posinset], [data-pagelet^="FeedUnit_"], [data-ad-rendering-role="like_button"]')) {
            break;
          }
          if (parent.offsetHeight && parent.offsetHeight > 460) break;
          best = cur;
          cur = parent;
        }
        tray = best;
      }
      if (tray && tray !== main && !isFacebookComposerNode(tray) && !isElementProtectedColumn(tray)) {
        markHidden(tray, true, "fbStories");
      }
    }
  }

  function hideFacebookReelsInContent(main, onHome) {
    const reelShelfLabels = new Set([
      "reels",
      "thuoc phim",
      "reels va video ngan",
      "reels and short videos",
      "reels and short video"
    ]);
    const headings = main.querySelectorAll("h2, h3, h4, span");
    for (let i = 0; i < headings.length; i++) {
      const el = headings[i];
      if (el.children.length > 0 || isInsideProtectedFacebookChrome(el)) continue;
      if (el.closest('[role="complementary"], [data-ad-rendering-role="story_message"], [data-ad-comet-preview="message"], [data-ad-preview="message"]')) continue;
      const txt = normText(el.textContent);
      if (!reelShelfLabels.has(txt)) continue;
      const card = findFacebookCardContainer(el, main);
      if (card && card !== main && !isFacebookComposerNode(card) && !isFacebookStoriesNode(card) &&
          (!card.offsetHeight || card.offsetHeight < 950)) {
        markHidden(card, true, "fbReels");
      }
    }

    if (onHome) {
      const reelLinks = main.querySelectorAll('a[href*="/reel/"], a[href^="/reels"], a[href*="facebook.com/reel"]');
      for (let i = 0; i < reelLinks.length; i++) {
        if (isInsideProtectedFacebookChrome(reelLinks[i])) continue;
        const card = findFacebookCardContainer(reelLinks[i], main);
        if (card && card !== main && !isFacebookComposerNode(card) && !isFacebookStoriesNode(card)) {
          markHidden(card, true, "fbReels");
        }
      }
    }
  }

  function hideFacebookSuggested(main) {
    const exactSuggestedLabels = new Set([
      "goi y cho ban",
      "suggested for you",
      "bai viet goi y",
      "suggested post",
      "suggested posts",
      "nhom goi y",
      "suggested group",
      "suggested groups",
      "co the ban cung thich",
      "you might also like",
      "nhung nguoi ban co the biet",
      "people you may know",
      "duoc tai tro",
      "sponsored"
    ]);

    const leaves = main.querySelectorAll("span, h2, h3, h4, a");
    for (let i = 0; i < leaves.length; i++) {
      const el = leaves[i];
      if (isInsideProtectedFacebookChrome(el) ||
          el.closest('[role="complementary"], [data-ad-rendering-role="story_message"], [data-ad-comet-preview="message"], [data-ad-preview="message"]')) {
        continue;
      }
      const art = el.closest && el.closest('[role="article"]');
      if (art && art.parentElement && art.parentElement.closest('[role="article"]')) continue;
      if (el.children.length > 1) continue;
      const raw = (el.textContent || "").trim();
      if (!raw || raw.length > 48) continue;
      const txt = normText(raw);
      if (!exactSuggestedLabels.has(txt)) continue;
      const card = findFacebookCardContainer(el, main);
      if (card && card !== main && !isFacebookComposerNode(card) && !isFacebookStoriesNode(card) && !isElementProtectedColumn(card)) {
        markHidden(card, true, "fbSuggested");
      }
    }
  }

  function hideFacebookRightSidebarFallback() {
    const labels = new Set([
      "contacts",
      "nguoi lien he",
      "birthdays",
      "sinh nhat",
      "group conversations",
      "cuoc tro chuyen nhom"
    ]);
    const vw = window.innerWidth || 0;
    const comps = document.querySelectorAll('[role="complementary"], [data-pagelet*="RightRail"]');
    for (let i = 0; i < comps.length; i++) {
      markHidden(comps[i], true, "fbRightSidebar");
    }
    if (vw < 900) return;

    const headings = document.querySelectorAll("h2, h3, h4, span");
    for (let i = 0; i < headings.length; i++) {
      const el = headings[i];
      if (el.children.length > 0 || isInsideProtectedFacebookChrome(el)) continue;
      if (el.closest('[role="main"]')) continue;
      const txt = normText(el.textContent);
      if (!labels.has(txt)) continue;
      let cur = el;
      while (cur && cur.parentElement && cur.parentElement !== document.body) {
        const rect = cur.getBoundingClientRect ? cur.getBoundingClientRect() : null;
        if (rect && rect.left > vw * 0.62 && rect.width >= 180 && rect.width <= 460 &&
            !cur.querySelector('[role="main"], [role="banner"], [role="navigation"], [role="dialog"]')) {
          const parentRect = cur.parentElement.getBoundingClientRect ? cur.parentElement.getBoundingClientRect() : null;
          if (!parentRect || parentRect.width > 500 || parentRect.left <= vw * 0.55) {
            markHidden(cur, true, "fbRightSidebar");
            break;
          }
        }
        cur = cur.parentElement;
      }
    }
  }

  function hideFacebookNavItems(ui, rules) {
    const navItems = document.querySelectorAll(
      '[role="banner"] a[href], [role="navigation"] a[href], nav a[href], [data-pagelet*="LeftRail"] a[href], [role="banner"] div[role="link"], [role="navigation"] div[role="link"], [role="banner"] [role="button"], [role="navigation"] [role="button"]'
    );
    const seenTargets = new Set();

    const processNode = (el, inNavOrRail) => {
      const href = el.getAttribute("href") || "";
      const p = getHrefPath(href);
      const sk = getHrefSearchSk(href);
      const aria = normText(el.getAttribute("aria-label") || "");
      const rawTxt = (el.textContent || "").trim();
      const label = rawTxt.length <= 32 ? normText(rawTxt) : "";

      let hideNav = false;
      if (ui.fbHideWatch && (
        p === "/watch" || p.startsWith("/watch/") || sk === "watch" ||
        p === "/video" || p === "/videos" ||
        aria === "video" || aria === "watch" ||
        (inNavOrRail && (label === "video" || label === "watch"))
      )) {
        hideNav = true;
      } else if (ui.fbHideMarketplace && (
        p === "/marketplace" || p.startsWith("/marketplace/") || sk === "marketplace" ||
        aria === "marketplace" ||
        (inNavOrRail && label === "marketplace")
      )) {
        hideNav = true;
      } else if (rules.blockFacebookReels && (
        p === "/reel" || p.startsWith("/reel/") || p === "/reels" || p.startsWith("/reels/") || sk === "reels" ||
        aria === "reels" || aria === "thuoc phim" ||
        (inNavOrRail && (label === "reels" || label === "thuoc phim"))
      )) {
        hideNav = true;
      }

      let target = el.closest("li") || el.closest('[role="listitem"]') || el;
      if (target && target !== el && target.querySelectorAll && target.querySelectorAll("a[href]").length > 3) {
        target = el;
      }
      if (!target || seenTargets.has(target)) return;
      if (hideNav) {
        seenTargets.add(target);
        markHidden(target, true, "fbNav");
      } else if (target.getAttribute("data-shield-rule") === "fbNav") {
        markHidden(target, false);
      }
    };

    for (let i = 0; i < navItems.length; i++) {
      processNode(navItems[i], true);
    }

    // Fallback for left-rail shortcuts rendered outside [role="navigation"]
    if (ui.fbHideWatch || ui.fbHideMarketplace || rules.blockFacebookReels) {
      const vw = window.innerWidth || 0;
      const sideLinks = document.querySelectorAll('ul a[href], div[role="list"] a[href]');
      for (let i = 0; i < sideLinks.length; i++) {
        const a = sideLinks[i];
        if (a.closest('[role="main"], [role="dialog"], [role="complementary"], [role="banner"], [role="navigation"]')) {
          continue;
        }
        const rect = a.getBoundingClientRect ? a.getBoundingClientRect() : null;
        if (vw > 900 && rect && rect.left > 360) continue;
        processNode(a, true);
      }
    }
  }

  function tagFacebookDom(ui, rules) {
    updateFacebookPageAttr(hostname());
    const main = document.querySelector('[role="main"]') || document.body;
    if (!main) return;
    const onHome = isFacebookHomeUrl(location.pathname, location.search);
    const p = (location.pathname || "/").toLowerCase().replace(/\/+$/, "") || "/";
    const onStoriesViewer = p === "/stories" || p.startsWith("/stories/");

    // 1. News Feed (home only — keeps Groups, Profiles, Pages, Messenger intact!)
    if (ui.fbHideNewsFeed && onHome) {
      hideFacebookNewsFeed(main);
    } else {
      clearRuleTags("fbNewsFeed");
    }

    // 2. Stories tray
    if (ui.fbHideStories && !onStoriesViewer) {
      hideFacebookStories(main);
    } else {
      clearRuleTags("fbStories");
    }

    // 3. Reels shelves inside feed
    if (rules.blockFacebookReels) {
      hideFacebookReelsInContent(main, onHome);
    } else {
      clearRuleTags("fbReels");
    }

    // 4. Suggested / Sponsored posts
    if (ui.fbHideSuggested && !ui.fbHideNewsFeed) {
      hideFacebookSuggested(main);
    } else {
      clearRuleTags("fbSuggested");
    }

    // 5. Right sidebar fallback
    if (ui.fbHideRightSidebar) {
      hideFacebookRightSidebarFallback();
    } else {
      clearRuleTags("fbRightSidebar");
    }

    // 6. Top bar & left rail links (Watch/Video, Marketplace, Reels)
    hideFacebookNavItems(ui, rules);
  }

  function tagInstagramDom(ui, rules) {
    const main = document.querySelector("main") || document.body;
    if (!main) return;

    if (ui.igHideSuggested) {
      const spans = main.querySelectorAll("span, h2, h3, h4");
      for (let i = 0; i < spans.length; i++) {
        const el = spans[i];
        if (el.children.length > 0) continue;
        const txt = normText(el.textContent);
        if (txt === "goi y cho ban" || txt === "suggested for you" || txt === "suggested posts" || txt === "bai viet goi y") {
          const box = el.closest("article") || el.closest("section > div") || el.parentElement?.parentElement;
          if (box && box !== main) markHidden(box, true, "igSuggested");
        }
      }
    } else {
      const prev = document.querySelectorAll('[data-shield-rule="igSuggested"]');
      for (let i = 0; i < prev.length; i++) markHidden(prev[i], false);
    }

    if (ui.igHideStories) {
      const menus = main.querySelectorAll('div[role="presentation"] ul, div[style*="overflow-x"] ul');
      for (let i = 0; i < menus.length; i++) {
        const box = menus[i].closest("div[role='presentation']") || menus[i];
        if (box && box !== main && box.offsetHeight < 220) {
          markHidden(box, true, "igStories");
        }
      }
    } else {
      const prev = document.querySelectorAll('[data-shield-rule="igStories"]');
      for (let i = 0; i < prev.length; i++) markHidden(prev[i], false);
    }

    if (rules.blockInstagramReels) {
      const links = document.querySelectorAll('a[href^="/reel"], a[href^="/reels"]');
      for (let i = 0; i < links.length; i++) markHidden(links[i], true, "igReels");
    } else {
      const prev = document.querySelectorAll('[data-shield-rule="igReels"]');
      for (let i = 0; i < prev.length; i++) markHidden(prev[i], false);
    }
  }

  function applyDomTagger() {
    const host = hostname();
    const ui = currentRules.uiHide || {};
    if (!hasAnyUiRule(currentRules)) {
      clearAllTagged();
      return;
    }
    try {
      if (isYoutubeHost(host)) {
        tagYoutubeDom(ui, currentRules);
      } else if (isFacebookHost(host)) {
        tagFacebookDom(ui, currentRules);
      } else if (isInstagramHost(host)) {
        tagInstagramDom(ui, currentRules);
      }
    } catch (_e) {
      // Never break page scripts.
    }
  }

  function scheduleDomTagger() {
    if (tagTimer !== null) return;
    tagTimer = setTimeout(() => {
      tagTimer = null;
      applyDomTagger();
    }, 180);
  }

  function ensureObserver() {
    if (observer || !document.documentElement) return;
    if (typeof MutationObserver !== "function") return;
    observer = new MutationObserver(() => {
      onLocationMaybeChanged();
      if (hasAnyUiRule(currentRules)) {
        scheduleDomTagger();
      }
    });
    observer.observe(document.documentElement, { childList: true, subtree: true });
  }

  function applyStyle() {
    const host = hostname();
    updateFacebookPageAttr(host);
    const css = buildHideCss(host, currentRules).trim();
    let styleEl = document.getElementById(STYLE_ID);
    if (!css) {
      if (styleEl) styleEl.remove();
      clearAllTagged();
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
    applyDomTagger();
    ensureObserver();
  }

  function enforceCurrentUrl() {
    const host = hostname();
    const path = (location.pathname || "").toLowerCase().replace(/\/+$/, "") || "/";
    const sk = (() => {
      try {
        return (new URLSearchParams(location.search || "").get("sk") || "").toLowerCase();
      } catch (_e) {
        return "";
      }
    })();
    const ui = currentRules.uiHide || {};
    const now = Date.now();
    if (now - lastRedirectAt < 800) return;

    let hitAction = null;
    let homeUrl = null;

    if (isYoutubeHost(host) &&
        currentRules.blockYoutubeShorts &&
        (path === "/shorts" || path.startsWith("/shorts/"))) {
      hitAction = currentRules.ytAction;
      homeUrl = "https://www.youtube.com/";
    } else if (isYoutubeHost(host) &&
        ui.ytHideSubscriptions &&
        (path === "/feed/subscriptions" || path.startsWith("/feed/subscriptions/"))) {
      hitAction = currentRules.ytAction;
      homeUrl = "https://www.youtube.com/";
    } else if (isFacebookHost(host) &&
        currentRules.blockFacebookReels &&
        (path === "/reel" || path.startsWith("/reel/") || path === "/reels" || path.startsWith("/reels/") || sk === "reels")) {
      hitAction = currentRules.fbAction;
      homeUrl = "https://www.facebook.com/";
    } else if (isFacebookHost(host) &&
        ui.fbHideWatch &&
        (path === "/watch" || path.startsWith("/watch/") || path === "/video" || path === "/videos" || sk === "watch")) {
      hitAction = currentRules.fbAction;
      homeUrl = "https://www.facebook.com/";
    } else if (isFacebookHost(host) &&
        ui.fbHideMarketplace &&
        (path === "/marketplace" || path.startsWith("/marketplace/") || sk === "marketplace")) {
      hitAction = currentRules.fbAction;
      homeUrl = "https://www.facebook.com/";
    } else if (isInstagramHost(host) &&
        currentRules.blockInstagramReels &&
        (path === "/reel" || path.startsWith("/reel/") || path === "/reels" || path.startsWith("/reels/"))) {
      hitAction = currentRules.igAction;
      homeUrl = "https://www.instagram.com/";
    } else if (isInstagramHost(host) &&
        ui.igHideExplore &&
        (path === "/explore" || path.startsWith("/explore/"))) {
      hitAction = currentRules.igAction;
      homeUrl = "https://www.instagram.com/";
    } else if (isTiktokHost(host) &&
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

  let refreshRetryTimer = null;

  function refreshRules() {
    try {
      chrome.runtime.sendMessage({ type: "GET_SHORT_RULES" }, (resp) => {
        if (chrome.runtime.lastError || !resp || !resp.ok || !resp.shortRules) {
          if (refreshRetryTimer === null) {
            refreshRetryTimer = setTimeout(() => {
              refreshRetryTimer = null;
              refreshRules();
            }, 500);
          }
          return;
        }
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
      updateFacebookPageAttr(hostname());
      enforceCurrentUrl();
      applyStyle();
      scheduleDomTagger();
    }
  }

  if (typeof chrome !== "undefined" && chrome.storage && chrome.storage.onChanged) {
    try {
      chrome.storage.onChanged.addListener((changes, areaName) => {
        if (areaName === "local" && changes && changes.shield_state_v2) {
          refreshRules();
        }
      });
    } catch (_e) {
      // Ignore unavailable storage event.
    }
  }

  window.addEventListener("popstate", onLocationMaybeChanged, true);
  window.addEventListener("yt-navigate-finish", onLocationMaybeChanged, true);
  setInterval(onLocationMaybeChanged, 250);
  setInterval(refreshRules, 15000);

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", () => {
      applyStyle();
      refreshRules();
    }, { once: true });
  }
  refreshRules();
})();
