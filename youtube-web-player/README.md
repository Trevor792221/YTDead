# YouTube web player mod

Replaces the video player in the YouTube Android app with YouTube's mobile website player
(`m.youtube.com`) running in a WebView. The real website does the playback, so nothing has to be
spoofed: no "Spoof video streams".

**Status: untested on a phone.** It builds, and the page script has been checked in a desktop
browser, but nothing has run inside the app yet.

## How it works

- A WebView is laid exactly over YouTube's player view (`YouTubePlayerViewNotForReflection`)
  and follows its size and position on every frame: normal, mini player, full screen, rotation.
- The page shows only the web player, filling the WebView, so it always matches the app's player.
- The video ID comes from ReVanced's *Video information* hooks
  (`app.revanced.extension.youtube.patches.VideoInformation.getVideoId()`), so the APK must already
  be patched with ReVanced.
- Touches: taps and sideways drags go to the web player (its controls and seeking). Vertical
  drags go to YouTube's UI, so swiping down to minimize and swiping into or out of full screen
  still work. In the mini player every touch goes to YouTube.
- The web player's full-screen button presses YouTube's own full-screen button.
- **Two-finger long press** on the player opens a menu: reload, sign in to YouTube in the web
  player, or use YouTube's own player for this video.
- YTDead's ad removal (`app/src/main/assets/extensions/tweaks/ads-page.js` and `ads-player.js`)
  runs in the page, and the same ad requests are blocked.
- The web player stops just before a video ends, so the website never moves to another video by
  itself; when it does go to another video (end screen), that video is opened in the app.

## Build

1. Patch YouTube with ReVanced (ReVanced Manager or the CLI): **GmsCore support** on,
   **Spoof video streams** off, and something that uses *Video information* on (SponsorBlock,
   Remember video quality or Playback speed).
2. Run:

   ```sh
   ANDROID_BUILD_TOOLS=~/android/build-tools/36.0.0 \
   ANDROID_JAR=~/android/platforms/android-36/android.jar \
   APKTOOL_JAR=~/apktool.jar \
   ./build.sh revanced-youtube.apk youtube-web-player.apk
   ```

   It needs a JDK, `zip` and `unzip`. It adds one call at the start of YouTube's
   `Application.onCreate()`, adds the mod as an extra `classesN.dex` and the page script as
   `assets/ytweb/inject.js`, then signs with `ytweb.jks` (created on first run, not committed).

Uninstall a copy signed with another key before installing. Sign in through GmsCore as with any
ReVanced build; the web player signs in separately (two-finger long press → Sign in).

Never commit YouTube APKs: they are Google's.
