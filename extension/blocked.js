(function () {
  "use strict";

  const params = new URLSearchParams(location.search);
  const group = params.get("group") || "Nhóm chặn";
  const rule = params.get("rule") || "";
  const ruleKey = params.get("ruleKey") || rule.toLowerCase();
  const detail = params.get("detail") || rule;
  const isStrict = params.get("strict") === "1";
  const isShort = params.get("short") === "1";
  const homeUrl = params.get("home") || "";
  const originalUrl = params.get("url") || "";
  const pauseSec = Math.max(0, Math.min(60, Number(params.get("pause")) || 5));
  const sessionMin = Math.max(1, Math.min(120, Number(params.get("session")) || 15));

  document.getElementById("badge").textContent = "Nhóm: " + group;
  document.getElementById("title").textContent = isShort ? ("Đã chặn " + rule) : ("Đã chặn " + detail);
  document.getElementById("status").textContent = isStrict
    ? "Nhóm “" + group + "” đang ở chế độ Chặn cứng / Detox."
    : "Nhóm “" + group + "” đang ở chế độ Nhắc nhở trước khi mở.";
  document.getElementById("prompt").textContent = isStrict
    ? "Không có nút mở tạm trong giờ khóa cứng. Hãy quay lại việc quan trọng lúc này."
    : "Dừng lại vài giây hít thở sâu. Nếu thật sự cần dùng, bạn có thể mở tạm sau khi hết đếm ngược.";
  document.getElementById("ruleTag").textContent = rule || detail;

  const modeTag = document.getElementById("modeTag");
  modeTag.textContent = isStrict ? "Chặn cứng / Detox" : "Nhắc nhở";
  if (isStrict) modeTag.classList.add("tag-strict");

  document.getElementById("btnBack").addEventListener("click", () => {
    if (history.length > 1) {
      history.back();
    } else {
      location.replace(homeUrl || "about:blank");
    }
  });

  document.getElementById("btnHome").addEventListener("click", () => {
    location.replace(homeUrl || "about:blank");
  });

  if (!isStrict) {
    const mindfulBox = document.getElementById("mindfulBox");
    const progressBar = document.getElementById("progressBar");
    const countdownText = document.getElementById("countdownText");
    const btnAllowTemp = document.getElementById("btnAllowTemp");

    mindfulBox.hidden = false;
    btnAllowTemp.hidden = false;
    btnAllowTemp.textContent = "Mở tạm " + sessionMin + " phút";

    let left = pauseSec;
    const total = Math.max(1, pauseSec);

    function renderTick() {
      const pct = pauseSec === 0 ? 100 : Math.min(100, Math.round(((total - left) / total) * 100));
      progressBar.style.width = pct + "%";
      if (left <= 0) {
        countdownText.textContent = "Đã hết thời gian chờ — bạn có thể chọn quay lại hoặc mở tạm.";
        btnAllowTemp.disabled = false;
      } else {
        countdownText.textContent = "Hít thở chậm... còn " + left + " giây";
        btnAllowTemp.disabled = true;
      }
    }

    renderTick();
    if (left > 0) {
      const timer = setInterval(() => {
        left -= 1;
        renderTick();
        if (left <= 0) clearInterval(timer);
      }, 1000);
    }

    btnAllowTemp.addEventListener("click", () => {
      if (btnAllowTemp.disabled) return;
      btnAllowTemp.disabled = true;
      chrome.runtime.sendMessage(
        {
          type: "GRANT_TEMP_ALLOW",
          ruleKey,
          url: originalUrl,
          minutes: sessionMin
        },
        (resp) => {
          if (chrome.runtime.lastError || !resp || !resp.ok) {
            countdownText.textContent = (resp && resp.error) || "Không thể mở tạm lúc này.";
            return;
          }
          const target = originalUrl || homeUrl || "about:blank";
          location.replace(target);
        }
      );
    });
  }
})();
