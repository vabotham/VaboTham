(function () {
  try {
    var saved = window.localStorage.getItem("vabotham-theme");
    if (saved === "light" || saved === "dark") {
      document.documentElement.setAttribute("data-theme", saved);
    }
  } catch (_) {
    /* Storage can be unavailable in private browsing; system preference still applies. */
  }
})();
