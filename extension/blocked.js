(function () {
  "use strict";
  const params = new URLSearchParams(location.search);
  const group = params.get("group") || "Nhóm chặn";
  const rule = params.get("rule") || "";
  const detail = params.get("detail") || rule;
  const isStrict = params.get("strict") === "1";
  const isShort = params.get("short") === "1";
  const homeUrl = params.get("home") || "";

  document.getElementById("badge").textContent = "Nhóm: " + group;
  document.getElementById("title").textContent = isShort ? ("Đã chặn " + rule) : ("Đã chặn " + detail);
  document.getElementById("status").textContent = "Nhóm “" + group + "” đang áp dụng quy tắc chặn lúc này.";
  document.getElementById("ruleTag").textContent = rule || detail;
  document.getElementById("modeTag").textContent = isStrict ? "Chặn cứng / Detox" : "Nhắc nhở";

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
})();
