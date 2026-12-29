(function () {
  "use strict";

  const sourceText = document.getElementById("sourceText");
  const statusPill = document.getElementById("statusPill");
  const groupsList = document.getElementById("groupsList");
  const msgEl = document.getElementById("message");
  const btnSync = document.getElementById("btnSyncNative");
  const fileImport = document.getElementById("fileImport");

  function showMessage(text, isError) {
    msgEl.hidden = false;
    msgEl.textContent = text;
    msgEl.className = "message " + (isError ? "err" : "ok");
  }

  function renderGroups(state, nowMs) {
    const groups = Array.isArray(state.groups) ? state.groups : [];
    const activeCount = groups.filter((g) => ShieldRules.groupActiveRank(g, nowMs) !== null).length;

    if (state.nativeConnected) {
      sourceText.textContent = "Đang đồng bộ trực tiếp từ Windows App";
      statusPill.textContent = activeCount + " nhóm chạy";
      statusPill.className = "pill pill-on";
    } else if (groups.length > 0) {
      sourceText.textContent = "Chế độ độc lập (từ file JSON)";
      statusPill.textContent = activeCount + " nhóm chạy";
      statusPill.className = "pill " + (activeCount > 0 ? "pill-on" : "pill-off");
    } else {
      sourceText.textContent = "Mở ứng dụng Windows để đồng bộ";
      statusPill.textContent = "Trống";
      statusPill.className = "pill pill-off";
    }

    groupsList.innerHTML = "";
    if (!groups.length) {
      const empty = document.createElement("div");
      empty.className = "empty";
      empty.textContent = "Chưa có nhóm nào. Hãy kết nối Extension trong Cài đặt của ColorOS Shield Windows hoặc nhập file sao lưu JSON.";
      groupsList.appendChild(empty);
      return;
    }

    for (const group of groups) {
      const rank = ShieldRules.groupActiveRank(group, nowMs);
      const isDetox = ShieldRules.isDetoxActiveNow(group, nowMs);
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
      } else if (rank === 2) {
        stateLabel.textContent = "Chặn cứng";
        stateLabel.classList.add("strict");
      } else if (rank === 1) {
        stateLabel.textContent = "Đang chạy";
      } else {
        stateLabel.textContent = !group.enabled ? "Đã tắt" : "Ngoài giờ";
        stateLabel.classList.add("off");
      }

      head.appendChild(name);
      head.appendChild(stateLabel);

      const cr = group.contentRules || {};
      const parts = [];
      if (cr.blockYoutubeShorts || cr.blockWebYoutubeShorts) parts.push("YT Shorts");
      if (cr.blockFacebookReels) parts.push("FB Reels");
      if (cr.blockInstagramReels) parts.push("IG Reels");
      const uiHideObj = cr.uiHide && typeof cr.uiHide === "object" ? cr.uiHide : {};
      const uiHideCount = Object.values(uiHideObj).filter(Boolean).length;
      if (uiHideCount > 0) parts.push("Ẩn " + uiHideCount + " mục giao diện");
      const webCount =
        (cr.blockWebFacebook ? 1 : 0) +
        (cr.blockWebInstagram ? 1 : 0) +
        (cr.blockWebTiktok ? 1 : 0) +
        (Array.isArray(group.blockedWebRules) ? group.blockedWebRules.length : 0);
      if (webCount > 0) parts.push(webCount + " web");
      parts.push(cr.action === "overlay" ? "Hiện màn che" : "Tự bấm Back");

      const meta = document.createElement("div");
      meta.className = "group-meta";
      meta.textContent = parts.join(" · ");

      card.appendChild(head);
      card.appendChild(meta);
      groupsList.appendChild(card);
    }
  }

  function loadStatus() {
    chrome.runtime.sendMessage({ type: "GET_STATUS" }, (resp) => {
      if (chrome.runtime.lastError || !resp || !resp.ok) return;
      renderGroups(resp.state, resp.nowMs || Date.now());
    });
  }

  btnSync.addEventListener("click", () => {
    chrome.runtime.sendMessage({ type: "SYNC_NATIVE" }, (resp) => {
      if (chrome.runtime.lastError || !resp) {
        showMessage("Không kết nối được Windows App (vẫn dùng bình thường bằng JSON).", true);
        return;
      }
      renderGroups(resp.state, Date.now());
      if (resp.ok) {
        showMessage("Đã đồng bộ mới nhất từ Windows App.", false);
      } else {
        showMessage("Chưa cài Windows Native Host — đang chạy độc lập bằng file JSON.", true);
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
          showMessage("Không nhập được file JSON.", true);
          return;
        }
        if (resp.ok) {
          renderGroups(resp.state, Date.now());
          showMessage("Đã nhập thành công " + resp.count + " nhóm từ Android!", false);
        } else {
          showMessage(resp.error || "File JSON không hợp lệ.", true);
        }
      });
    };
    reader.readAsText(file, "utf-8");
    fileImport.value = "";
  });

  loadStatus();
})();
