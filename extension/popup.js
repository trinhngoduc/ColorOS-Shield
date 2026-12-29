(function () {
  "use strict";

  const sourceText = document.getElementById("sourceText");
  const statusPill = document.getElementById("statusPill");
  const groupsList = document.getElementById("groupsList");
  const msgEl = document.getElementById("message");
  const btnSync = document.getElementById("btnSyncNative");
  const fileImport = document.getElementById("fileImport");

  const tabBtnStatus = document.getElementById("tabBtnStatus");
  const tabBtnQuick = document.getElementById("tabBtnQuick");
  const panelStatus = document.getElementById("panelStatus");
  const panelQuick = document.getElementById("panelQuick");
  const quickSyncNote = document.getElementById("quickSyncNote");
  const quickForm = document.getElementById("quickForm");

  const qMode = document.getElementById("qMode");
  const qAction = document.getElementById("qAction");
  const qBasePause = document.getElementById("qBasePause");
  const qSessionMin = document.getElementById("qSessionMin");
  const qYtShorts = document.getElementById("qYtShorts");
  const qYtHome = document.getElementById("qYtHome");
  const qYtRec = document.getElementById("qYtRec");
  const qFbReels = document.getElementById("qFbReels");
  const qFbFeed = document.getElementById("qFbFeed");
  const qIgReels = document.getElementById("qIgReels");
  const qTtForYou = document.getElementById("qTtForYou");
  const qWebInput = document.getElementById("qWebInput");
  const qWebList = document.getElementById("qWebList");
  const btnAddWeb = document.getElementById("btnAddWeb");
  const btnSaveQuick = document.getElementById("btnSaveQuick");

  let latestState = { blockingEnabled: true, groups: [], nativeConnected: false };
  let quickWebRules = [];

  function showMessage(text, kind) {
    msgEl.hidden = false;
    msgEl.textContent = text;
    msgEl.className = "message " + (kind === "err" ? "err" : kind === "info" ? "info" : "ok");
  }

  function switchTab(tab) {
    const isStatus = tab === "status";
    tabBtnStatus.classList.toggle("active", isStatus);
    tabBtnQuick.classList.toggle("active", !isStatus);
    panelStatus.hidden = !isStatus;
    panelQuick.hidden = isStatus;
  }

  function renderWebChips() {
    qWebList.innerHTML = "";
    if (!quickWebRules.length) {
      const empty = document.createElement("span");
      empty.className = "web-empty";
      empty.textContent = "Chưa thêm trang web nào.";
      qWebList.appendChild(empty);
      return;
    }
    for (const rule of quickWebRules) {
      const chip = document.createElement("span");
      chip.className = "web-chip";
      const label = document.createElement("span");
      label.textContent = rule;
      const btnDel = document.createElement("button");
      btnDel.type = "button";
      btnDel.textContent = "×";
      btnDel.title = "Xóa";
      btnDel.addEventListener("click", () => {
        quickWebRules = quickWebRules.filter((r) => r !== rule);
        renderWebChips();
      });
      chip.appendChild(label);
      chip.appendChild(btnDel);
      qWebList.appendChild(chip);
    }
  }

  function loadQuickForm(state) {
    const groups = Array.isArray(state.groups) ? state.groups : [];
    const target = groups.find((g) => g.id === "ext_local") || groups[0] || null;
    const rules = (target && target.rules) || {};
    const cr = (target && target.contentRules) || {};
    const ui = (cr && cr.uiHide) || {};

    qMode.value = rules.mode === "strict" ? "strict" : "mindful";
    qAction.value = cr.action === "overlay" ? "overlay" : "back";
    qBasePause.value = String(Number.isFinite(Number(rules.basePause)) ? Number(rules.basePause) : 5);
    qSessionMin.value = String(Number.isFinite(Number(rules.maxSessionMin)) ? Number(rules.maxSessionMin) : 15);
    qYtShorts.checked = Boolean(cr.blockYoutubeShorts || cr.blockWebYoutubeShorts);
    qYtHome.checked = Boolean(ui.ytHideHomeFeed);
    qYtRec.checked = Boolean(ui.ytHideRecommended);
    qFbReels.checked = Boolean(cr.blockFacebookReels);
    qFbFeed.checked = Boolean(ui.fbHideNewsFeed);
    qIgReels.checked = Boolean(cr.blockInstagramReels);
    qTtForYou.checked = Boolean(ui.ttHideForYou);
    quickWebRules = Array.isArray(target && target.blockedWebRules) ? target.blockedWebRules.slice() : [];
    renderWebChips();

    const readOnly = Boolean(state.nativeConnected);
    quickSyncNote.hidden = !readOnly;
    for (const el of quickForm.querySelectorAll("input, select, button")) {
      el.disabled = readOnly;
    }
  }

  function renderGroups(state, nowMs) {
    latestState = state || latestState;
    const groups = Array.isArray(state.groups) ? state.groups : [];
    const activeCount = groups.filter((g) => ShieldRules.groupActiveRank(g, nowMs) !== null).length;

    if (state.nativeConnected) {
      sourceText.textContent = "Đang đồng bộ trực tiếp từ Windows App";
      statusPill.textContent = activeCount + " nhóm chạy";
      statusPill.className = "pill pill-on";
    } else if (groups.length > 0) {
      sourceText.textContent = "Chế độ độc lập trên trình duyệt";
      statusPill.textContent = activeCount + " nhóm chạy";
      statusPill.className = "pill " + (activeCount > 0 ? "pill-on" : "pill-off");
    } else {
      sourceText.textContent = "Chưa kết nối Windows — dùng được ngay";
      statusPill.textContent = "Trống";
      statusPill.className = "pill pill-off";
    }

    groupsList.innerHTML = "";
    if (!groups.length) {
      const empty = document.createElement("div");
      empty.className = "empty";
      empty.textContent = "Chưa có nhóm nào. Bạn có thể chuyển sang tab “Tùy chỉnh nhanh” để bật chặn ngay trên trình duyệt, hoặc kết nối Extension ID trong Cài đặt của ColorOS Shield Windows.";
      groupsList.appendChild(empty);
      return;
    }

    for (const group of groups) {
      const rank = ShieldRules.groupActiveRank(group, nowMs);
      const isDetox = ShieldRules.isDetoxActiveNow(group, nowMs);
      const isPaused = ShieldRules.isPausedNow(group, nowMs);
      const isStrict = ShieldRules.isGroupStrictEnforcedNow(group, nowMs);

      const card = document.createElement("div");
      card.className = "group-card";

      const head = document.createElement("div");
      head.className = "group-head";

      const name = document.createElement("div");
      name.className = "group-name";
      name.textContent = group.name;

      const stateLabel = document.createElement("div");
      stateLabel.className = "group-state";
      if (isDetox) {
        stateLabel.textContent = "Detox " + ShieldRules.formatRemaining(group.detoxUntilMs - nowMs);
        stateLabel.classList.add("strict");
      } else if (!group.enabled) {
        stateLabel.textContent = "Đã tắt";
        stateLabel.classList.add("off");
      } else if (isPaused) {
        stateLabel.textContent = "Hoãn " + ShieldRules.formatRemaining(group.pausedUntilMs - nowMs);
        stateLabel.classList.add("paused");
      } else if (rank === 2) {
        stateLabel.textContent = "Chặn cứng";
        stateLabel.classList.add("strict");
      } else if (rank === 1) {
        stateLabel.textContent = "Nhắc nhở";
      } else {
        stateLabel.textContent = "Ngoài giờ";
        stateLabel.classList.add("off");
      }

      head.appendChild(name);
      head.appendChild(stateLabel);

      const cr = group.contentRules || {};
      const rules = group.rules || {};
      const parts = [];
      if (cr.blockYoutubeShorts || cr.blockWebYoutubeShorts) parts.push("YT Shorts");
      if (cr.blockFacebookReels) parts.push("FB Reels");
      if (cr.blockInstagramReels) parts.push("IG Reels");
      const uiHideObj = cr.uiHide && typeof cr.uiHide === "object" ? cr.uiHide : {};
      const uiHideCount = Object.values(uiHideObj).filter(Boolean).length;
      if (uiHideCount > 0) parts.push("Ẩn " + uiHideCount + " mục");
      const webCount =
        (cr.blockWebFacebook ? 1 : 0) +
        (cr.blockWebInstagram ? 1 : 0) +
        (cr.blockWebTiktok ? 1 : 0) +
        (Array.isArray(group.blockedWebRules) ? group.blockedWebRules.length : 0);
      if (webCount > 0) parts.push(webCount + " web");
      if (!isStrict) {
        const pSec = Number.isFinite(Number(rules.basePause)) ? Number(rules.basePause) : 5;
        const sMin = Number.isFinite(Number(rules.maxSessionMin)) ? Number(rules.maxSessionMin) : 15;
        parts.push("Chờ " + pSec + "s · Mở tạm " + sMin + "p");
      }

      const meta = document.createElement("div");
      meta.className = "group-meta";
      meta.textContent = parts.join(" · ");

      card.appendChild(head);
      card.appendChild(meta);

      if (!state.nativeConnected && !isDetox && !isStrict && group.enabled) {
        const foot = document.createElement("div");
        foot.className = "group-foot";
        const btnPause = document.createElement("button");
        btnPause.type = "button";
        btnPause.className = "btn btn-ghost" + (isPaused ? " resume" : "");
        btnPause.textContent = isPaused ? "Tiếp tục bảo vệ" : "Hoãn 15 phút";
        btnPause.addEventListener("click", () => {
          chrome.runtime.sendMessage(
            { type: "PAUSE_STANDALONE", groupId: group.id, minutes: isPaused ? 0 : 15 },
            (resp) => {
              if (chrome.runtime.lastError || !resp || !resp.ok) {
                showMessage((resp && resp.error) || "Không thể hoãn lúc này.", "err");
                return;
              }
              renderGroups(resp.state, Date.now());
              showMessage(isPaused ? "Đã tiếp tục bảo vệ." : "Đã hoãn nhóm 15 phút.", "ok");
            }
          );
        });
        foot.appendChild(btnPause);
        card.appendChild(foot);
      }

      groupsList.appendChild(card);
    }
  }

  function loadStatus() {
    chrome.runtime.sendMessage({ type: "GET_STATUS" }, (resp) => {
      if (chrome.runtime.lastError || !resp || !resp.ok) return;
      renderGroups(resp.state, resp.nowMs || Date.now());
      loadQuickForm(resp.state);
    });
  }

  tabBtnStatus.addEventListener("click", () => switchTab("status"));
  tabBtnQuick.addEventListener("click", () => {
    loadQuickForm(latestState);
    switchTab("quick");
  });

  function addCustomWebFromInput() {
    const norm = ShieldRules.normalizeRule(qWebInput.value);
    if (!norm) {
      showMessage("Tên miền không hợp lệ (ví dụ: facebook.com hoặc youtube.com/shorts).", "err");
      return;
    }
    if (!quickWebRules.includes(norm)) {
      quickWebRules.push(norm);
      renderWebChips();
    }
    qWebInput.value = "";
  }

  btnAddWeb.addEventListener("click", addCustomWebFromInput);
  qWebInput.addEventListener("keydown", (e) => {
    if (e.key === "Enter") {
      e.preventDefault();
      addCustomWebFromInput();
    }
  });

  btnSaveQuick.addEventListener("click", () => {
    const payload = {
      enabled: true,
      mode: qMode.value,
      action: qAction.value,
      basePause: Number(qBasePause.value),
      maxSessionMin: Number(qSessionMin.value),
      blockYoutubeShorts: qYtShorts.checked,
      ytHideHomeFeed: qYtHome.checked,
      ytHideRecommended: qYtRec.checked,
      blockFacebookReels: qFbReels.checked,
      fbHideNewsFeed: qFbFeed.checked,
      blockInstagramReels: qIgReels.checked,
      ttHideForYou: qTtForYou.checked,
      blockedWebRules: quickWebRules
    };
    chrome.runtime.sendMessage({ type: "SAVE_STANDALONE_RULES", payload }, (resp) => {
      if (chrome.runtime.lastError || !resp || !resp.ok) {
        showMessage((resp && resp.error) || "Không lưu được tùy chỉnh.", "err");
        return;
      }
      renderGroups(resp.state, Date.now());
      showMessage("Đã lưu và áp dụng tùy chỉnh ngay trên trình duyệt.", "ok");
      switchTab("status");
    });
  });

  function formatNativeSyncError(rawError) {
    const lower = String(rawError || "").toLowerCase();
    if (lower.includes("not found")) {
      return "Chưa đăng ký Native Host. Hãy mở app Windows → Cài đặt → dán Extension ID rồi bấm Kết nối (hoặc chạy publish-install.ps1).";
    }
    if (lower.includes("forbidden")) {
      return "Sai Extension ID đã đăng ký. Hãy copy lại đúng ID 32 ký tự ở trang Extensions dán vào Cài đặt của app Windows rồi bấm Kết nối lại.";
    }
    if (lower.includes("exited") || lower.includes("communicating")) {
      return "ShieldApp.exe đóng kết nối sớm (" + rawError + "). Hãy chạy lại publish-install.ps1 để cập nhật ShieldApp.exe bản mới.";
    }
    if (rawError) {
      return "Không kết nối được Windows Native Host: " + rawError;
    }
    return "Chưa kết nối Windows Native Host. Bạn có thể dùng tab Tùy chỉnh nhanh ngay, hoặc dán Extension ID vào Cài đặt của app Windows.";
  }

  btnSync.addEventListener("click", () => {
    chrome.runtime.sendMessage({ type: "SYNC_NATIVE" }, (resp) => {
      if (chrome.runtime.lastError || !resp) {
        showMessage("Không kết nối được Windows App — bạn vẫn dùng tab Tùy chỉnh nhanh bình thường.", "info");
        return;
      }
      renderGroups(resp.state, Date.now());
      loadQuickForm(resp.state);
      if (resp.ok) {
        showMessage("Đã đồng bộ mới nhất từ ColorOS Shield Windows.", "ok");
      } else {
        showMessage(formatNativeSyncError(resp.error), "info");
      }
    });
  });

  fileImport.addEventListener("change", () => {
    const file = fileImport.files && fileImport.files[0];
    if (!file) return;
    const reader = new FileReader();
    reader.onload = () => {
      chrome.runtime.sendMessage({ type: "IMPORT_BACKUP", rawJson: String(reader.result || "") }, (resp) => {
        if (chrome.runtime.lastError || !resp) {
          showMessage("Không nhập được file JSON.", "err");
          return;
        }
        if (resp.ok) {
          renderGroups(resp.state, Date.now());
          loadQuickForm(resp.state);
          showMessage("Đã nhập thành công " + resp.count + " nhóm từ file JSON.", "ok");
        } else {
          showMessage(resp.error || "File JSON không hợp lệ.", "err");
        }
      });
    };
    reader.readAsText(file, "utf-8");
    fileImport.value = "";
  });

  loadStatus();
})();
