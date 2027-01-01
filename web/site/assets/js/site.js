(function () {
  "use strict";

  var root = document.documentElement;
  var storageKey = "vabotham-theme";
  var media = window.matchMedia ? window.matchMedia("(prefers-color-scheme: dark)") : null;

  function explicitTheme() {
    var value = root.getAttribute("data-theme");
    return value === "light" || value === "dark" ? value : null;
  }

  function effectiveTheme() {
    return explicitTheme() || (media && media.matches ? "dark" : "light");
  }

  function updateThemeButtons() {
    var current = effectiveTheme();
    var next = current === "dark" ? "light" : "dark";
    document.querySelectorAll("[data-theme-toggle]").forEach(function (button) {
      button.setAttribute("aria-label", "Switch to " + next + " theme");
      button.setAttribute("title", "Switch to " + next + " theme");
      button.setAttribute("aria-pressed", current === "dark" ? "true" : "false");
    });
  }

  document.querySelectorAll("[data-theme-toggle]").forEach(function (button) {
    button.addEventListener("click", function () {
      var next = effectiveTheme() === "dark" ? "light" : "dark";
      root.setAttribute("data-theme", next);
      try {
        window.localStorage.setItem(storageKey, next);
      } catch (_) {
        /* Preference still applies for this page view. */
      }
      updateThemeButtons();
    });
  });

  if (media) {
    var onSystemChange = function () {
      if (!explicitTheme()) updateThemeButtons();
    };
    if (typeof media.addEventListener === "function") media.addEventListener("change", onSystemChange);
    else if (typeof media.addListener === "function") media.addListener(onSystemChange);
  }

  updateThemeButtons();

  var navDropdowns = Array.prototype.slice.call(document.querySelectorAll(".nav-dropdown"));
  function closeDropdown(dropdown) {
    var button = dropdown.querySelector(".nav-dropdown-button");
    var menu = dropdown.querySelector(".nav-dropdown-menu");
    if (!button || !menu) return;
    button.setAttribute("aria-expanded", "false");
    menu.hidden = true;
  }
  navDropdowns.forEach(function (dropdown) {
    var button = dropdown.querySelector(".nav-dropdown-button");
    var menu = dropdown.querySelector(".nav-dropdown-menu");
    if (!button || !menu) return;
    var pointerInside = false;
    dropdown.addEventListener("pointerenter", function () { pointerInside = true; });
    dropdown.addEventListener("pointerleave", function () { pointerInside = false; });
    button.addEventListener("click", function (event) {
      event.stopPropagation();
      var willOpen = button.getAttribute("aria-expanded") !== "true";
      navDropdowns.forEach(closeDropdown);
      if (willOpen) {
        button.setAttribute("aria-expanded", "true");
        menu.hidden = false;
      }
    });
    menu.addEventListener("click", function (event) {
      if (event.target && event.target.closest && event.target.closest("a")) closeDropdown(dropdown);
    });
    dropdown.addEventListener("focusout", function (event) {
      if (!event.relatedTarget) {
        if (pointerInside) return;
        closeDropdown(dropdown);
        return;
      }
      if (!dropdown.contains(event.relatedTarget)) closeDropdown(dropdown);
    });
  });
  document.addEventListener("click", function (event) {
    if (event.target && event.target.closest && event.target.closest(".nav-dropdown")) return;
    navDropdowns.forEach(closeDropdown);
  });
  document.addEventListener("keydown", function (event) {
    if (event.key !== "Escape") return;
    navDropdowns.forEach(function (dropdown) {
      var button = dropdown.querySelector(".nav-dropdown-button");
      if (!button || button.getAttribute("aria-expanded") !== "true") return;
      closeDropdown(dropdown);
      button.focus();
    });
  });

  document.querySelectorAll("[data-flow]").forEach(function (flow) {
    var tabs = Array.prototype.slice.call(flow.querySelectorAll("[data-flow-tab]"));
    var panels = Array.prototype.slice.call(flow.querySelectorAll("[data-flow-panel]"));
    if (!tabs.length || !panels.length) return;

    function select(name, focusTab) {
      tabs.forEach(function (tab) {
        var active = tab.getAttribute("data-flow-tab") === name;
        tab.classList.toggle("is-active", active);
        tab.setAttribute("aria-selected", active ? "true" : "false");
        tab.setAttribute("tabindex", active ? "0" : "-1");
        if (active && focusTab) tab.focus();
      });
      panels.forEach(function (panel) {
        var active = panel.getAttribute("data-flow-panel") === name;
        panel.classList.toggle("is-active", active);
        if (active) panel.removeAttribute("hidden");
        else panel.setAttribute("hidden", "");
      });
    }

    tabs.forEach(function (tab, index) {
      tab.addEventListener("click", function () {
        select(tab.getAttribute("data-flow-tab"), false);
      });
      tab.addEventListener("keydown", function (event) {
        var nextIndex = null;
        if (event.key === "ArrowDown" || event.key === "ArrowRight") nextIndex = (index + 1) % tabs.length;
        if (event.key === "ArrowUp" || event.key === "ArrowLeft") nextIndex = (index - 1 + tabs.length) % tabs.length;
        if (event.key === "Home") nextIndex = 0;
        if (event.key === "End") nextIndex = tabs.length - 1;
        if (nextIndex === null) return;
        event.preventDefault();
        select(tabs[nextIndex].getAttribute("data-flow-tab"), true);
      });
    });
  });

  var phoneGalleries = Array.prototype.slice.call(document.querySelectorAll(".ft-phone-grid"));
  function syncPhoneGalleryTabs() {
    phoneGalleries.forEach(function (grid) {
      if (grid.scrollWidth > grid.clientWidth + 1) grid.setAttribute("tabindex", "0");
      else grid.removeAttribute("tabindex");
    });
  }
  syncPhoneGalleryTabs();
  window.addEventListener("resize", syncPhoneGalleryTabs);

  var reducedMotion = window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  var revealItems = Array.prototype.slice.call(document.querySelectorAll(".vt-reveal"));
  if (!reducedMotion && revealItems.length && "IntersectionObserver" in window) {
    root.classList.add("js-ready");
    var revealObserver = new IntersectionObserver(
      function (entries) {
        entries.forEach(function (entry) {
          if (!entry.isIntersecting) return;
          entry.target.classList.add("is-visible");
          revealObserver.unobserve(entry.target);
        });
      },
      { threshold: 0.12, rootMargin: "0px 0px -24px 0px" }
    );
    revealItems.forEach(function (el) {
      revealObserver.observe(el);
    });
  }
})();
