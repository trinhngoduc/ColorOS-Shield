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
          ytd-rich-section-renderer:has(a[href^="/shorts/"]),
          ytd-guide-entry-renderer:has(a[href^="/shorts"]),
          ytd-guide-entry-renderer:has(a[title="Shorts"]),
          ytd-mini-guide-entry-renderer:has(a[href^="/shorts"]),
          ytd-mini-guide-entry-renderer:has(a[title="Shorts"]),
          ytm-pivot-bar-item-renderer .pivot-shorts,
          ytm-shorts-lockup-view-model,
          ytm-shorts-lockup-view-model-v2,
          ytd-video-renderer:has(a[href^="/shorts/"]),
          ytd-grid-video-renderer:has(a[href^="/shorts/"]),
          ytd-compact-video-renderer:has(a[href^="/shorts/"]),
          ytd-rich-item-renderer:has(a[href^="/shorts/"]),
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
          ytd-guide-section-renderer:has(a[href^="/feed/subscriptions"]),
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
          ytd-guide-section-renderer:has(a[href^="/feed/history"]),
          ytd-guide-section-renderer:has(a[href^="/playlist?list=WL"]) {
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

    // Facebook — Modern Comet DOM selectors (CSS + JS tagger hybrid)
    if (isFacebookHost(host)) {
      if (rules.blockFacebookReels) {
        chunks.push(`
          a[href="/reel/"],
          a[href^="/reel/"],
          a[href="/reels/"],
          a[href^="/reels/"],
          a[aria-label="Reels"],
          a[aria-label="Thước phim"],
          div[role="link"][aria-label="Reels"],
          div[role="link"][aria-label="Thước phim"],
          li:has(> div > a[href*="/reel"]),
          li:has(> span > div > a[href*="/reel"]) {
            display: none !important;
          }
        `);
      }

      if (ui.fbHideNewsFeed) {
        chunks.push(`
          div[role="feed"],
          div[data-pagelet^="FeedUnit_"],
          div[data-pagelet*="MainFeed"] {
            display: none !important;
          }
        `);
      }

      if (ui.fbHideStories) {
        chunks.push(`
          div[data-pagelet*="Stories"],
          div[aria-label="Stories"],
          div[aria-label="Tin"],
          div[aria-label="Khay tin"],
          div[role="region"][aria-label*="Stories"],
          div[role="region"][aria-label*="Tin"] {
            display: none !important;
          }
        `);
      }

      if (ui.fbHideWatch) {
        chunks.push(`
          [role="banner"] a[href^="/watch"],
          [role="navigation"] a[href^="/watch"],
          [role="banner"] a[href*="facebook.com/watch"],
          [role="navigation"] a[href*="facebook.com/watch"],
          [role="banner"] a[aria-label="Video"],
          [role="navigation"] a[aria-label="Video"],
          [role="banner"] a[aria-label="Watch"],
          [role="navigation"] a[aria-label="Watch"],
          div[data-pagelet="WatchFeed"] {
            display: none !important;
          }
        `);
      }

      if (ui.fbHideMarketplace) {
        chunks.push(`
          [role="banner"] a[href^="/marketplace"],
          [role="navigation"] a[href^="/marketplace"],
          [role="banner"] a[href*="facebook.com/marketplace"],
          [role="navigation"] a[href*="facebook.com/marketplace"],
          [role="banner"] a[aria-label="Marketplace"],
          [role="navigation"] a[aria-label="Marketplace"] {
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

      let hideRule = null;
      if (ui.ytHideSubscriptions) {
        if (hasSubFeedLink ||
            titleNorm === "kenh dang ky" ||
            titleNorm === "subscriptions" ||
            (!hasHistoryOrWl && !hasExploreLink && !hasMoreLink && channelLinks.length >= 2)) {
          hideRule = "ytHideSubscriptions";
        }
      }
      if (!hideRule && ui.ytHideYouSection) {
        if (hasHistoryOrWl || titleNorm === "ban" || titleNorm === "you") {
          hideRule = "ytHideYouSection";
        }
      }
      if (!hideRule && ui.ytHideExplore) {
        if (hasExploreLink || titleNorm === "kham pha" || titleNorm === "explore") {
          hideRule = "ytHideExplore";
        }
      }
      if (!hideRule && ui.ytHideMoreSection) {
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

    // Handle collapsible YouTube guide entries (Shorts / Bạn / Khác / Kênh đăng ký)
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
      } else if (ui.ytHideYouSection && (href.startsWith("/feed/you") || href.startsWith("/feed/history") || href.startsWith("/playlist?list=WL") || txt === "ban" || txt === "you")) {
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

    // Also hide standalone collapsible sections (YouTube sometimes nests "Khác" / "Bạn" / "Kênh đăng ký" inside ytd-guide-collapsible-section-entry-renderer)
    const collapsibles = document.querySelectorAll("ytd-guide-collapsible-section-entry-renderer");
    for (let i = 0; i < collapsibles.length; i++) {
      const col = collapsibles[i];
      const headerTxt = normText(col.querySelector("#header-entry, #section-header")?.textContent || "");
      const hasSubChannels = col.querySelectorAll('a[href^="/@"], a[href^="/channel/"]').length >= 1;
      const hasHistory = Boolean(col.querySelector('a[href^="/feed/history"], a[href^="/playlist?list=WL"], a[href^="/feed/you"]'));
      let hideCol = false;

      if (ui.ytHideSubscriptions && (headerTxt.includes("kenh dang ky") || headerTxt.includes("subscriptions") || (!hasHistory && hasSubChannels))) {
        hideCol = true;
      } else if (ui.ytHideYouSection && (hasHistory || headerTxt === "ban" || headerTxt === "you")) {
        hideCol = true;
      } else if (ui.ytHideMoreSection && (headerTxt.startsWith("khac") || headerTxt.startsWith("more from"))) {
        hideCol = true;
      }

      if (hideCol) {
        markHidden(col, true, "ytCollapsible");
      } else if (col.getAttribute("data-shield-rule") === "ytCollapsible") {
        markHidden(col, false);
      }
    }

    // Shorts lockup shelves on search / home / watch
    if (rules.blockYoutubeShorts) {
      const shelves = document.querySelectorAll("ytd-rich-section-renderer, ytd-item-section-renderer, ytd-reel-shelf-renderer, grid-shelf-view-model");
      for (let i = 0; i < shelves.length; i++) {
        const sh = shelves[i];
        const isShorts = sh.tagName === "YTD-REEL-SHELF-RENDERER" ||
          Boolean(sh.querySelector('ytd-rich-shelf-renderer[is-shorts], ytm-shorts-lockup-view-model, ytd-reel-item-renderer'));
        if (isShorts) {
          markHidden(sh, true, "ytShortsShelf");
        }
      }
    } else {
      const prev = document.querySelectorAll('[data-shield-rule="ytShortsShelf"]');
      for (let i = 0; i < prev.length; i++) markHidden(prev[i], false);
    }
  }

  function findFacebookCardContainer(node, mainEl) {
    let cur = node;
    while (cur && cur !== mainEl && cur.parentElement && cur.parentElement !== mainEl) {
      if (cur.getAttribute("role") === "article" ||
          cur.getAttribute("role") === "region" ||
          (cur.getAttribute("data-pagelet") || "").startsWith("FeedUnit_")) {
        return cur;
      }
      if (cur.parentElement.getAttribute("role") === "feed") {
        return cur;
      }
      cur = cur.parentElement;
    }
    return cur;
  }

  function tagFacebookDom(ui, rules) {
    const main = document.querySelector('[role="main"]') || document.body;
    if (!main) return;
    const onHome = isHomePath(location.pathname);

    // 1. News Feed on home page (modern Comet sometimes drops role="feed" and renders articles directly under main)
    if (ui.fbHideNewsFeed && onHome) {
      const feeds = main.querySelectorAll('[role="feed"], [data-pagelet*="MainFeed"]');
      for (let i = 0; i < feeds.length; i++) markHidden(feeds[i], true, "fbNewsFeed");

      const articles = main.querySelectorAll('[role="article"]');
      for (let i = 0; i < articles.length; i++) {
        markHidden(articles[i], true, "fbNewsFeed");
      }
    } else {
      const prev = document.querySelectorAll('[data-shield-rule="fbNewsFeed"]');
      for (let i = 0; i < prev.length; i++) markHidden(prev[i], false);
    }

    // 2. Stories tray (Vietnamese "Tin" / "Tạo tin" / English "Stories" / "Create story")
    if (ui.fbHideStories) {
      const storyTriggers = main.querySelectorAll('a[href*="/stories/create"], a[href^="/stories/"]');
      for (let i = 0; i < storyTriggers.length; i++) {
        const tray = storyTriggers[i].closest('[role="region"], [data-pagelet*="Stories"]') ||
          storyTriggers[i].closest("div[aria-label]") ||
          findFacebookCardContainer(storyTriggers[i], main);
        if (tray && tray !== main) {
          markHidden(tray, true, "fbStories");
        }
      }
    } else {
      const prev = document.querySelectorAll('[data-shield-rule="fbStories"]');
      for (let i = 0; i < prev.length; i++) markHidden(prev[i], false);
    }

    // 3. Reels shelves inside home feed
    if (rules.blockFacebookReels && onHome) {
      const reelLinks = main.querySelectorAll('a[href*="/reel/"], a[href^="/reels/"]');
      for (let i = 0; i < reelLinks.length; i++) {
        const card = findFacebookCardContainer(reelLinks[i], main);
        if (card && card !== main) {
          markHidden(card, true, "fbReels");
        }
      }
      const headings = main.querySelectorAll("h2, h3, span");
      for (let i = 0; i < headings.length; i++) {
        const el = headings[i];
        if (el.children.length > 0) continue;
        const txt = normText(el.textContent);
        if (txt === "reels" || txt === "thuoc phim" || txt === "reels va video ngan" || txt === "reels and short videos") {
          const card = findFacebookCardContainer(el, main);
          if (card && card !== main && card.offsetHeight < 900) {
            markHidden(card, true, "fbReels");
          }
        }
      }
    } else {
      const prev = document.querySelectorAll('[data-shield-rule="fbReels"]');
      for (let i = 0; i < prev.length; i++) markHidden(prev[i], false);
    }

    // 4. Suggested / Sponsored posts inside feed (works in Vietnamese & English!)
    if (ui.fbHideSuggested && !ui.fbHideNewsFeed) {
      const candidates = main.querySelectorAll('[role="feed"] > div, [role="article"]');
      const markers = [
        "goi y cho ban",
        "suggested for you",
        "duoc tai tro",
        "sponsored",
        "co the ban cung thich",
        "bai viet goi y",
        "nhom goi y"
      ];
      for (let i = 0; i < candidates.length; i++) {
        const card = candidates[i];
        const sample = normText((card.textContent || "").slice(0, 600));
        if (!sample) continue;
        if (markers.some((m) => sample.includes(m))) {
          markHidden(card, true, "fbSuggested");
        }
      }
    } else {
      const prev = document.querySelectorAll('[data-shield-rule="fbSuggested"]');
      for (let i = 0; i < prev.length; i++) markHidden(prev[i], false);
    }

    // 5. Top/Left nav links for Watch, Marketplace & Reels (scoped to banner/nav so feed posts aren't touched)
    const navAnchors = document.querySelectorAll('[role="banner"] a[href], [role="navigation"] a[href], nav a[href], [role="banner"] div[role="link"], [role="navigation"] div[role="link"]');
    for (let i = 0; i < navAnchors.length; i++) {
      const a = navAnchors[i];
      const href = (a.getAttribute("href") || "").toLowerCase();
      const aria = normText(a.getAttribute("aria-label") || "");
      let hideNav = false;
      if (ui.fbHideWatch && (href.startsWith("/watch") || href.includes("/watch/") || aria === "video" || aria === "watch")) {
        hideNav = true;
      } else if (ui.fbHideMarketplace && (href.startsWith("/marketplace") || aria === "marketplace")) {
        hideNav = true;
      } else if (rules.blockFacebookReels && (href.startsWith("/reel") || aria === "reels" || aria === "thuoc phim")) {
        hideNav = true;
      }
      const target = a.closest("li") || a;
      if (hideNav) {
        markHidden(target, true, "fbNav");
      } else if (target.getAttribute("data-shield-rule") === "fbNav") {
        markHidden(target, false);
      }
    }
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
    }, 220);
  }

  function ensureObserver() {
    if (observer || !document.documentElement) return;
    if (typeof MutationObserver !== "function") return;
    observer = new MutationObserver(() => {
      if (hasAnyUiRule(currentRules)) {
        scheduleDomTagger();
      }
    });
    observer.observe(document.documentElement, { childList: true, subtree: true });
  }

  function applyStyle() {
    const css = buildHideCss(hostname(), currentRules).trim();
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
    const path = (location.pathname || "").toLowerCase();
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
        (path === "/reel" || path.startsWith("/reel/") || path === "/reels" || path.startsWith("/reels/"))) {
      hitAction = currentRules.fbAction;
      homeUrl = "https://www.facebook.com/";
    } else if (isFacebookHost(host) &&
        ui.fbHideWatch &&
        (path === "/watch" || path.startsWith("/watch/"))) {
      hitAction = currentRules.fbAction;
      homeUrl = "https://www.facebook.com/";
    } else if (isFacebookHost(host) &&
        ui.fbHideMarketplace &&
        (path === "/marketplace" || path.startsWith("/marketplace/"))) {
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
      scheduleDomTagger();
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
