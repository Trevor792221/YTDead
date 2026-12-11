// Runs in the m.youtube.com watch page that is shown over YouTube's own player. Shows only the
// web player, filling the whole page (the page itself is exactly the size of YouTube's player),
// and connects it to the app: full screen, pausing when YouTube's player is closed, and no
// autoplay to another video (the app decides what plays next).
(() => {
  "use strict";

  const CSS = `
    html, body { background: #000 !important; overflow: hidden !important; }
    #player-container-id, .player-container, #player, #movie_player, .html5-video-player {
      position: fixed !important; inset: 0 !important; top: 0 !important; left: 0 !important;
      width: 100vw !important; height: 100vh !important; max-width: none !important;
      max-height: none !important; min-height: 0 !important; margin: 0 !important;
      padding: 0 !important; transform: none !important; z-index: 1000 !important;
    }
    .html5-video-container, video.html5-main-video, .html5-video-player video {
      position: absolute !important; top: 0 !important; left: 0 !important;
      width: 100vw !important; height: 100vh !important; object-fit: contain !important;
    }
    /* Menus and dialogs the page opens (quality, captions, consent) stay above the player. */
    bottom-sheet-container, .bottom-sheet-container, ytm-bottom-sheet-renderer, .dialog-container,
    ytm-consent-bump-v2-renderer, .consent-bump-v2-lightbox, tp-yt-paper-dialog, c3-overlay,
    .ytm-popup-container, .menu-container {
      z-index: 2000 !important;
    }
    ytm-mobile-topbar-renderer, .mobile-topbar-header, ytm-pivot-bar-renderer, ytm-app-promo-renderer {
      display: none !important;
    }
    html.ytweb-mini .player-controls-content, html.ytweb-mini .player-controls-top,
    html.ytweb-mini .player-controls-bottom, html.ytweb-mini .ytp-unmute,
    html.ytweb-mini .ytm-autonav-bar {
      display: none !important;
    }
  `;

  function addStyle() {
    if (document.getElementById("ytweb-style")) {
      return;
    }
    const parent = document.head || document.documentElement;
    if (!parent) {
      return; // too early; added on the next readystatechange
    }
    const style = document.createElement("style");
    style.id = "ytweb-style";
    style.textContent = CSS;
    parent.appendChild(style);
  }
  addStyle();
  document.addEventListener("readystatechange", addStyle);
  document.addEventListener("DOMContentLoaded", addStyle);

  // --- Keep playing when the app is in the background ------------------------------------

  for (const [name, value] of [["visibilityState", "visible"], ["webkitVisibilityState", "visible"],
                               ["hidden", false], ["webkitHidden", false]]) {
    try {
      Object.defineProperty(document, name, { configurable: true, get: () => value });
    } catch (e) {
      // Leave it.
    }
  }
  for (const type of ["visibilitychange", "webkitvisibilitychange"]) {
    window.addEventListener(type, (event) => event.stopImmediatePropagation(), true);
    document.addEventListener(type, (event) => event.stopImmediatePropagation(), true);
  }

  // --- Full screen is YouTube's player going full screen ---------------------------------

  function nativeFullscreen() {
    try {
      window.ytwebNative.fullscreen(true);
    } catch (e) {
      // Not in the app.
    }
    return Promise.resolve();
  }
  Element.prototype.requestFullscreen = nativeFullscreen;
  Element.prototype.webkitRequestFullscreen = nativeFullscreen;
  Element.prototype.webkitRequestFullScreen = nativeFullscreen;
  if (window.HTMLVideoElement) {
    HTMLVideoElement.prototype.webkitEnterFullscreen = nativeFullscreen;
  }

  // --- Playback ------------------------------------------------------------------------

  function video() {
    return document.querySelector(".html5-video-player video") || document.querySelector("video");
  }

  function inAd() {
    return !!document.querySelector(".html5-video-player.ad-showing, .html5-video-player.ad-interrupting");
  }

  // Start each new video by itself (the app already chose to play it).
  const started = new WeakMap();
  document.addEventListener("canplay", (event) => {
    const v = event.target;
    if (!(v instanceof HTMLVideoElement)) {
      return;
    }
    const src = v.currentSrc || v.src;
    if (started.get(v) !== src) {
      started.set(v, src);
      if (v.paused) {
        v.play().catch(() => {});
      }
      unmute();
    }
  }, true);

  // The mobile site starts videos muted ("tap to unmute"); the app's player plays with sound.
  function unmute() {
    if (inAd()) {
      return; // the ad remover mutes ads and restores the sound itself
    }
    const player = document.getElementById("movie_player");
    if (player && typeof player.unMute === "function") {
      player.unMute();
    }
    const v = video();
    if (v && v.muted) {
      v.muted = false;
    }
  }

  // Stop just before the end, so the website never moves on to another video by itself.
  document.addEventListener("timeupdate", (event) => {
    const v = event.target;
    if (v instanceof HTMLVideoElement && !v.paused && !inAd()
        && Number.isFinite(v.duration) && v.duration > 1 && v.currentTime >= v.duration - 0.3) {
      v.pause();
    }
  }, true);

  window.ytweb = {
    play() {
      const v = video();
      if (v && v.paused) {
        v.play().catch(() => {});
      }
    },
    pause() {
      const v = video();
      if (v && !v.paused) {
        v.pause();
      }
    },
    setMini(on) {
      document.documentElement.classList.toggle("ytweb-mini", !!on);
    },
  };
})();
