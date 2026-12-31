(function () {
  "use strict";

  var W = window.VaboWeb || (window.VaboWeb = {});
  var baseTitle = document.title || "VaboTham";
  var MAX_SSE_BUFFER = 256 * 1024;
  var sseSeq = 0;
  var sseControllers = new Map();
  var resumeCallback = null;
  var resumeHooksInstalled = false;
  var lastResumeMs = 0;
  var reportingCrash = false;

  function fireResume() {
    if (typeof resumeCallback !== "function") return;
    var now = Date.now();
    if (now - lastResumeMs < 1000) return;
    lastResumeMs = now;
    try {
      resumeCallback();
    } catch (_) {
    }
  }

  function safeCallback(cb, args) {
    if (typeof cb !== "function") return;
    try {
      cb.apply(null, args || []);
    } catch (_) {
    }
  }

  function scrubCrashText(raw) {
    var text = String(raw || "");
    text = text.replace(/Bearer\s+[A-Za-z0-9\-._~+/]+=*/gi, "Bearer [redacted]");
    text = text.replace(/\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\b/g, "[jwt]");
    text = text.replace(/\b(?:sk|pk)_(?:live|test)_[A-Za-z0-9_-]+=*/gi, "[key]");
    text = text.replace(/\b(?:sess|user)_[A-Za-z0-9]+/gi, "[id]");
    text = text.replace(/\b(?:__clerk_db_jwt|__clerk_handshake|[a-z0-9_]*token|code|state|authorization|cookie)=[^\s&#;"]+/gi, "[param]");
    text = text.replace(/\b(?:https?|wss?|file|blob|data):\/\/[^\s"'<>]+/gi, "[url]");
    text = text.replace(/\b[a-z][a-z0-9+.-]*:\/\/[^\s"'<>]+/gi, "[url]");
    text = text.replace(/\/[^\s"'<>?]*\?[^\s"'<>]+/g, "[path]");
    text = text.replace(/\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b/g, "[email]");
    return text.slice(0, 1500);
  }

  function deriveClerkScriptUrl(publishableKey) {
    var host = "";
    try {
      var pk = String(publishableKey || "").trim();
      var parts = pk.split("_");
      if (parts.length >= 3 && (parts[0] === "pk" || parts[0] === "PK")) {
        var encoded = parts.slice(2).join("_").replace(/-/g, "+").replace(/_/g, "/");
        while (encoded.length % 4 !== 0) encoded += "=";
        var decoded = window.atob(encoded).replace(/\$+$/, "").trim();
        if (/^[a-z0-9.-]+$/i.test(decoded)) host = decoded;
      }
    } catch (_) {
    }
    if (!host) throw new Error("clerk_pk_invalid");
    return "https://" + host + "/npm/@clerk/clerk-js@6/dist/clerk.browser.js";
  }

  W.hideSplash = function () {
    var splash = document.getElementById("vabotham-splash");
    if (!splash) return;
    splash.classList.add("is-hidden");
    window.setTimeout(function () {
      if (splash && splash.parentNode) splash.parentNode.removeChild(splash);
    }, 260);
  };

  W.appUrl = function () {
    try {
      return new URL("/app/", window.location.origin).href;
    } catch (_) {
      return window.location.origin + "/app/";
    }
  };

  W.language = function () {
    try {
      if (navigator.languages && navigator.languages.length > 0) return navigator.languages[0] || "en";
      return navigator.language || "en";
    } catch (_) {
      return "en";
    }
  };

  W.getPref = function (key) {
    try {
      return window.localStorage.getItem(String(key));
    } catch (_) {
      return null;
    }
  };

  W.setPref = function (key, value) {
    try {
      window.localStorage.setItem(String(key), String(value));
    } catch (_) {
    }
  };

  W.removePref = function (key) {
    try {
      window.localStorage.removeItem(String(key));
    } catch (_) {
    }
  };

  // ── Browser notifications & tab title ────────────────────────────────────
  W.notify = function (title, body, allowPrompt, tag) {
    if (typeof window.Notification !== "function") return false;
    var resolvedTag = tag && String(tag).trim().length > 0 ? String(tag) : "vabotham";
    var show = function () {
      try {
        new window.Notification(String(title || "VaboTham"), {
          body: String(body || ""),
          icon: "/app/brand/vabotham_favicon_64.png",
          tag: resolvedTag,
        });
        return true;
      } catch (_) {
        return false;
      }
    };
    if (window.Notification.permission === "granted") return show();
    if (window.Notification.permission === "default" && allowPrompt) {
      try {
        window.Notification.requestPermission().then(function (permission) {
          if (permission === "granted") show();
        }).catch(function () {
        });
      } catch (_) {
      }
      return false;
    }
    return false;
  };

  W.notificationPermission = function () {
    try {
      if (typeof window.Notification !== "function") return "unsupported";
      return String(window.Notification.permission || "default");
    } catch (_) {
      return "unsupported";
    }
  };

  W.requestNotificationPermission = function (onResult) {
    var settled = false;
    var done = function (ok) {
      if (settled) return;
      settled = true;
      safeCallback(onResult, [Boolean(ok)]);
    };
    try {
      if (typeof window.Notification !== "function") {
        done(false);
        return;
      }
      if (window.Notification.permission === "granted") {
        done(true);
        return;
      }
      if (window.Notification.permission === "denied") {
        done(false);
        return;
      }
      var callback = function (permission) {
        done(String(permission || "") === "granted");
      };
      var result = window.Notification.requestPermission(callback);
      if (result && typeof result.then === "function") {
        result.then(callback).catch(function () { done(false); });
      }
    } catch (_) {
      done(false);
    }
  };

  W.notifyWithResult = function (title, body, allowPrompt, tag, onResult) {
    var done = function (ok) { safeCallback(onResult, [Boolean(ok)]); };
    if (typeof window.Notification !== "function") {
      done(false);
      return;
    }
    var resolvedTag = tag && String(tag).trim().length > 0 ? String(tag) : "vabotham";
    var show = function () {
      try {
        new window.Notification(String(title || "VaboTham"), {
          body: String(body || ""),
          icon: "/app/brand/vabotham_favicon_64.png",
          tag: resolvedTag,
        });
        return true;
      } catch (_) {
        return false;
      }
    };
    if (window.Notification.permission === "granted") {
      done(show());
      return;
    }
    if (window.Notification.permission === "default" && allowPrompt) {
      try {
        window.Notification.requestPermission().then(function (permission) {
          done(permission === "granted" ? show() : false);
        }).catch(function () {
          done(false);
        });
      } catch (_) {
        done(false);
      }
      return;
    }
    done(false);
  };

  W.setTitle = function (title) {
    document.title = title && String(title).trim().length > 0 ? String(title) : baseTitle;
  };

  // ── Public /app/ signed-out chrome (shared site header/footer) ───────────
  var themeToggleCallback = null;
  var publicThemeButton = document.querySelector("[data-app-theme-toggle]");

  function updatePublicThemeButton() {
    if (!publicThemeButton) return;
    var dark = document.documentElement.getAttribute("data-theme") === "dark";
    var next = dark ? "light" : "dark";
    publicThemeButton.setAttribute("aria-label", "Switch to " + next + " theme");
    publicThemeButton.setAttribute("title", "Switch to " + next + " theme");
    publicThemeButton.setAttribute("aria-pressed", dark ? "true" : "false");
  }

  W.setPublicChrome = function (visible) {
    var show = Boolean(visible);
    var header = document.getElementById("vabotham-public-header");
    var footer = document.getElementById("vabotham-public-footer");
    if (header) header.hidden = !show;
    if (footer) footer.hidden = !show;
    document.body.classList.toggle("vabotham-public-chrome", show);
  };

  W.setPublicTheme = function (dark) {
    try {
      document.documentElement.setAttribute("data-theme", dark ? "dark" : "light");
      updatePublicThemeButton();
    } catch (_) {
    }
  };

  W.onThemeToggle = function (cb) {
    themeToggleCallback = typeof cb === "function" ? cb : null;
  };

  if (publicThemeButton) {
    publicThemeButton.addEventListener("click", function () {
      safeCallback(themeToggleCallback, []);
    });
  }
  updatePublicThemeButton();

  // ── Links & file picker ──────────────────────────────────────────────────
  W.openExternal = function (url) {
    var raw = String(url || "");
    if (!/^https?:\/\//i.test(raw)) return;
    try {
      // With "noopener,noreferrer", window.open always returns null per the HTML spec —
      // never fall back to window.location.assign (that double-navigates the current tab).
      window.open(raw, "_blank", "noopener,noreferrer");
    } catch (_) {
    }
  };

  W.pickFile = function (maxBytes, onPicked) {
    var limit = Math.max(1, Number(maxBytes) || 2097153);
    var input = document.createElement("input");
    input.type = "file";
    input.accept = ".json,application/json,text/json,text/plain";
    input.style.display = "none";
    var finished = false;
    function cleanup() {
      if (finished) return;
      finished = true;
      try {
        input.remove();
      } catch (_) {
      }
    }
    input.addEventListener("cancel", cleanup, { once: true });
    input.addEventListener("change", function () {
      var file = input.files && input.files[0];
      if (!file) {
        cleanup();
        return;
      }
      var blob = file.size > limit ? file.slice(0, limit) : file;
      var reader = new FileReader();
      reader.onload = function () {
        try {
          var result = String(reader.result || "");
          var comma = result.indexOf(",");
          var b64 = comma >= 0 ? result.slice(comma + 1) : "";
          safeCallback(onPicked, [file.name || "trello.json", b64]);
        } finally {
          cleanup();
        }
      };
      reader.onerror = function () {
        cleanup();
      };
      reader.readAsDataURL(blob);
    });
    document.body.appendChild(input);
    try {
      input.click();
    } catch (_) {
      cleanup();
    }
  };

  W.downloadTextFile = function (name, mimeType, text) {
    try {
      var type = String(mimeType || "application/json");
      if (type.toLowerCase().indexOf("charset=") === -1) type += ";charset=utf-8";
      var blob = new Blob([String(text == null ? "" : text)], { type: type });
      if (!window.URL || typeof window.URL.createObjectURL !== "function") return false;
      var url = URL.createObjectURL(blob);
      var a = document.createElement("a");
      a.href = url;
      var rawName = String(name || "vabotham-export.json").replace(/[\/:*?"<>|]/g, "-");
      a.download = rawName || "vabotham-export.json";
      a.rel = "noopener";
      a.style.display = "none";
      document.body.appendChild(a);
      try {
        a.click();
      } finally {
        try {
          a.remove();
        } catch (_) {
        }
        window.setTimeout(function () {
          try {
            URL.revokeObjectURL(url);
          } catch (_) {
          }
        }, 1000);
      }
      return true;
    } catch (_) {
      return false;
    }
  };

  // ── Visibility / online resume hook ──────────────────────────────────────
  W.onResume = function (cb) {
    resumeCallback = typeof cb === "function" ? cb : null;
    if (resumeHooksInstalled) return;
    resumeHooksInstalled = true;
    document.addEventListener("visibilitychange", function () {
      if (document.visibilityState === "visible") fireResume();
    });
    window.addEventListener("online", fireResume);
    window.addEventListener("pageshow", function (event) {
      if (event && event.persisted) fireResume();
    });
  };

  // ── Uncaught error / rejection hook ──────────────────────────────────────
  W.installCrashHook = function (onCrash) {
    if (typeof onCrash !== "function" || W._crashHookInstalled) return;
    W._crashHookInstalled = true;
    var report = function (value) {
      if (reportingCrash) return;
      reportingCrash = true;
      try {
        var text = "";
        try {
          if (value && (value.stack || value.message)) text = String(value.stack || value.message);
          else text = String(value || "");
        } catch (_) {
          text = "Uncaught error";
        }
        safeCallback(onCrash, [scrubCrashText(text)]);
      } finally {
        window.setTimeout(function () { reportingCrash = false; }, 0);
      }
    };
    var previousOnError = window.onerror;
    window.onerror = function (message, source, lineno, colno, error) {
      report(error || message || "Uncaught error");
      if (typeof previousOnError === "function") {
        try {
          return previousOnError.apply(this, arguments);
        } catch (_) {
        }
      }
      return false;
    };
    window.addEventListener("unhandledrejection", function (event) {
      report(event && event.reason ? event.reason : "Unhandled rejection");
    });
  };

  // ── Clerk JS auth bridge ─────────────────────────────────────────────────
  var auth = {
    started: false,
    pendingSignIn: false,
    clerk: null,
    appUrl: "",
    onState: null,
    onError: null,
  };

  function emitAuthState() {
    var clerk = auth.clerk;
    if (!clerk) return;
    try {
      var user = clerk.user;
      if (!user) {
        safeCallback(auth.onState, ["signed_out", "", ""]);
        return;
      }
      var email = "";
      try {
        if (user.primaryEmailAddress && user.primaryEmailAddress.emailAddress) {
          email = user.primaryEmailAddress.emailAddress;
        } else if (Array.isArray(user.emailAddresses) && user.emailAddresses.length > 0) {
          email = user.emailAddresses[0].emailAddress || "";
        }
      } catch (_) {
      }
      safeCallback(auth.onState, ["signed_in", String(user.id || ""), String(email || "")]);
    } catch (_) {
    }
  }

  function emitAuthError(code) {
    safeCallback(auth.onError, [String(code || "unknown")]);
  }

  function loadClerkScript(publishableKey) {
    return new Promise(function (resolve, reject) {
      var existing = document.getElementById("vabo-clerk-js");
      if (existing) {
        if (existing.getAttribute("data-loaded") === "true" || window.Clerk) {
          resolve();
          return;
        }
        existing.addEventListener("load", function () { resolve(); }, { once: true });
        existing.addEventListener("error", function () {
          try { existing.remove(); } catch (_) {}
          reject(new Error("clerk_script_failed"));
        }, { once: true });
        return;
      }
      var script = document.createElement("script");
      script.id = "vabo-clerk-js";
      script.async = true;
      script.crossOrigin = "anonymous";
      script.src = deriveClerkScriptUrl(publishableKey);
      script.setAttribute("data-clerk-publishable-key", String(publishableKey || ""));
      script.addEventListener("load", function () {
        script.setAttribute("data-loaded", "true");
        resolve();
      }, { once: true });
      script.addEventListener("error", function () {
        try { script.remove(); } catch (_) {}
        reject(new Error("clerk_script_failed"));
      }, { once: true });
      document.head.appendChild(script);
    });
  }

  W.isAuthStarted = function () {
    return Boolean(auth.started || auth.clerk);
  };

  W.initAuth = function (publishableKey, appUrl, onState, onError) {
    auth.appUrl = String(appUrl || W.appUrl());
    auth.onState = typeof onState === "function" ? onState : null;
    auth.onError = typeof onError === "function" ? onError : null;
    if (auth.started) {
      if (auth.clerk) emitAuthState();
      return;
    }
    auth.started = true;
    if (!publishableKey || !String(publishableKey).trim()) {
      auth.started = false;
      emitAuthError("missing_key");
      safeCallback(auth.onState, ["signed_out", "", ""]);
      return;
    }
    loadClerkScript(String(publishableKey).trim())
      .then(function () {
        if (!window.Clerk) {
          var staleScript = document.getElementById("vabo-clerk-js");
          if (staleScript) {
            try { staleScript.remove(); } catch (_) {}
          }
          throw new Error("clerk_unavailable");
        }
        return window.Clerk.load();
      })
      .then(function () {
        auth.clerk = window.Clerk;
        if (typeof auth.clerk.addListener === "function") {
          auth.clerk.addListener(function () { emitAuthState(); });
        }
        emitAuthState();
        if (auth.pendingSignIn) {
          auth.pendingSignIn = false;
          if (!auth.clerk.user) W.beginSignIn();
        }
      })
      .catch(function (err) {
        auth.started = false;
        auth.pendingSignIn = false;
        var message = "";
        try { message = String((err && err.message) || err || ""); } catch (_) {
        }
        var code = "init_failed";
        if (message === "clerk_script_failed") code = "clerk_script_failed";
        else if (message === "clerk_unavailable") code = "clerk_unavailable";
        else if (message === "clerk_pk_invalid") code = "clerk_pk_invalid";
        else if (/\bnetwork\b|failed to fetch|net::err_/i.test(message)) code = "network";
        emitAuthError(code);
        safeCallback(auth.onState, ["signed_out", "", ""]);
      });
  };

  W.beginSignIn = function () {
    var clerk = auth.clerk;
    if (!clerk) {
      if (auth.started) {
        auth.pendingSignIn = true;
        return;
      }
      emitAuthError("clerk_unavailable");
      return;
    }
    var target = auth.appUrl || W.appUrl();
    var options = {
      redirectUrl: target,
      signInForceRedirectUrl: target,
      signInFallbackRedirectUrl: target,
    };
    Promise.resolve()
      .then(function () {
        if (typeof clerk.redirectToSignIn === "function") {
          return clerk.redirectToSignIn(options);
        }
        if (typeof clerk.buildSignInUrl === "function") {
          window.location.assign(clerk.buildSignInUrl(options));
          return;
        }
        throw new Error("sign_in_unavailable");
      })
      .catch(function () {
        try {
          if (typeof clerk.buildSignInUrl === "function") {
            window.location.assign(clerk.buildSignInUrl(options));
            return;
          }
        } catch (_) {
        }
        emitAuthError("sign_in_failed");
      });
  };

  W.signOut = function () {
    var clerk = auth.clerk;
    var target = auth.appUrl || W.appUrl();
    safeCallback(auth.onState, ["signed_out", "", ""]);
    try {
      if (clerk && typeof clerk.signOut === "function") {
        var result = clerk.signOut({ redirectUrl: target });
        if (result && typeof result.catch === "function") {
          result.catch(function () {
            // Stay cleanly signed out in-app; do not reload into an intact session cookie offline.
          });
        }
      }
    } catch (_) {
    }
  };

  W.getToken = function (forceRefresh, callback) {
    var clerk = auth.clerk;
    var session = clerk && clerk.session;
    if (!session || typeof session.getToken !== "function") {
      safeCallback(callback, [""]);
      return;
    }
    var pending;
    try {
      pending = forceRefresh
        ? session.getToken({ skipCache: true })
        : session.getToken();
    } catch (_) {
      safeCallback(callback, [""]);
      return;
    }
    Promise.resolve(pending)
      .then(function (token) {
        safeCallback(callback, [typeof token === "string" ? token : ""]);
      })
      .catch(function () {
        safeCallback(callback, [""]);
      });
  };

  // ── Streaming fetch SSE adapter ──────────────────────────────────────────
  W.openSse = function (url, token, clientPlatform, appVersion, acceptLanguage, onStatus, onLine, onEnd) {
    var id = ++sseSeq;
    var controller = new AbortController();
    var entry = { controller: controller, ended: false };
    sseControllers.set(id, entry);
    var statusReported = false;
    var reportStatus = function (code) {
      if (statusReported) return;
      statusReported = true;
      safeCallback(onStatus, [Number(code) || 0]);
    };
    var finish = function (failed) {
      if (entry.ended) return;
      entry.ended = true;
      sseControllers.delete(id);
      safeCallback(onEnd, [Boolean(failed)]);
    };
    (async function () {
      var reader = null;
      try {
        var headers = {
          Authorization: "Bearer " + String(token || ""),
          Accept: "text/event-stream",
          "X-Client-Platform": String(clientPlatform || ""),
          "X-App-Version": String(appVersion || ""),
        };
        var lang = String(acceptLanguage || "").trim();
        if (lang) headers["Accept-Language"] = lang;
        var response = await fetch(String(url), {
          method: "GET",
          headers: headers,
          cache: "no-store",
          credentials: "omit",
          signal: controller.signal,
        });
        if (!response.ok) {
          reportStatus(response.status);
          if (response.body && typeof response.body.cancel === "function") {
            try { response.body.cancel().catch(function () {}); } catch (_) {}
          }
          finish(false);
          return;
        }
        if (!response.body) {
          reportStatus(0);
          finish(true);
          return;
        }
        reportStatus(response.status);
        reader = response.body.getReader();
        var decoder = new TextDecoder("utf-8");
        var buffer = "";
        while (true) {
          var result = await reader.read();
          if (result.done) break;
          buffer += decoder.decode(result.value, { stream: true });
          var match;
          while ((match = /\r\n|\n|\r/.exec(buffer)) !== null) {
            var line = buffer.slice(0, match.index);
            // If trailing '\r' sits right at chunk end, wait for next chunk to pair '\r\n'.
            if (match[0] === "\r" && match.index === buffer.length - 1) break;
            buffer = buffer.slice(match.index + match[0].length);
            safeCallback(onLine, [line]);
          }
          if (buffer.length > MAX_SSE_BUFFER) {
            throw new Error("sse_buffer_overflow");
          }
        }
        // Flush a final CR-terminated line at EOF (CR is a valid WHATWG SSE terminator);
        // discard any truly unterminated trailing data.
        if (buffer.endsWith("\r")) {
          safeCallback(onLine, [buffer.slice(0, -1)]);
        }
        finish(false);
      } catch (_) {
        if (controller.signal.aborted) {
          reportStatus(0);
          finish(false);
          return;
        }
        reportStatus(0);
        finish(true);
      } finally {
        if (reader) {
          try { reader.cancel().catch(function () {}); } catch (_) {}
          try { reader.releaseLock(); } catch (_) {}
        }
      }
    })();
    return id;
  };

  W.cancelSse = function (id) {
    var entry = sseControllers.get(Number(id));
    if (!entry) return;
    sseControllers.delete(Number(id));
    try {
      entry.controller.abort();
    } catch (_) {
    }
  };
})();
