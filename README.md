# Floating

A lightweight personal floating browser for Android, built in native Kotlin with Android WebView (no third-party libraries) and released by GitHub Actions.

- **Stage 1:** floating overlay window, bubble, Quick Settings tile, app on/off, synced state, running notification, permission/setup screen, crash log, browser tabs/bookmarks, media pause, RAM/cache handling.
- **Stage 2:** Notes with preview + full-note copy, Translate, URL visit box on Floating Home, Download/Upload, in-window text select/copy/paste toolbar across Browser/Notes/Translate, app theme (Dark / Light / System) synced with page appearance, wide-range text resize with configurable step, unlimited Notes, full settings (bookmarks, homepage, languages, theme, clear cache), polish.
- **Build 13 additions:** whole-page zoom (text + buttons + images + layout) in Browser and Translate, overlay chrome / Notes / Translate controls scaling with Aa, Browser fullscreen-webview button with three overlay controls (close, minimize, exit fullscreen), colored close (red) / minimize (yellow), icon-only Browser/Notes/Translate mode buttons, and guidance for Android's system overlay notification.
- **Build 14 fixes:** working Auto ON/OFF with clear recalculation and wider clickable mode-icon tabs up to the Aa button.
- **Build 15 fixes:** resize-target mode button (**T+U / Text / UI**) moved into the `Aa` panel with A− / A+ / Auto / Reset, text and UI zoom stored separately so switching mode never changes either value.
- **Build 16 fixes:** repaired the Build 15 huge default text/UI bug (wrong T+U page-zoom multiplier) and added a one-time safe zoom reset; live window resize is restored (no lag).
- **Build 17:** four independent Aa modes — **T+W** (web text + elements), **T** (web text), **W** (web elements), **UI** (floating-window + Notes UI).
- **Build 18:** UI mode now resizes text, padding, margins and button boxes together from one synchronised factor, so the floating window and Notes scale as one controllable unit. Web modes still never resize the floating UI.
- **Build 19 (YouTube resize fix):** YouTube pauses a playing video when its viewport turns landscape, so on `youtube.com` and its subdomains the WebView is capped to at most 0.95x its height in width and centred; the rest of the window width stays empty. No reload, no JS, no crop. All other sites still fill the full width.
- **Build 44 (YouTube settings + speed fix):** New **YouTube.com default video settings** card in the main app (default speed, quality/resolution, captions and autoplay). Defaults apply on every YouTube.com visit. A speed chosen from the YouTube player is remembered per tab and overrides only the app default speed for that tab, across every next video in the tab; minimizing to the bubble and reopening now restores the chosen playback speed instead of falling back to 1x.
- **Build 45 (YouTube settings + cache fixes):** Default speed is now also pushed through YouTube's player API so the player settings menu reflects it; speed changes picked from desktop or mobile YouTube settings are captured reliably per tab and override the app default for that tab; captions and autoplay defaults now support mobile and desktop YouTube controls plus player-API fallbacks and are re-checked after YouTube re-initialises the player. **Clear cache** now clears every open tab's WebView cache, CacheStorage/service-worker caches, and app/Chromium disk caches while keeping cookies/logins intact.
- **Build 46 (YouTube resolution/captions/autoplay respect manual changes):** App defaults for quality/resolution, captions and autoplay still apply when YouTube loads, but a change made from YouTube's own video settings/controls now sticks for that tab (including next videos in the tab) instead of being overwritten by the app default. These per-tab overrides are reported back to the app so minimizing/reopening or changing app defaults does not revert the user's choice; new tabs still use the app defaults.
- **Build 47 (video fullscreen minimize):** In video fullscreen the **Exit fullscreen** button now has a yellow window **minimize** button next to it in one movable group (long-press the group to move it, same as before). Minimizing pauses playback and goes to the bubble; restoring the window returns to video fullscreen with both buttons, and Exit fullscreen works as usual.
- **Build 48 (per-site video fullscreen scale):** Per-site tuning now has a **Fullscreen %** control (60–100, default 100, YouTube default 90) for every bookmarked site, including YouTube. It scales the native video-fullscreen view, so the video and YouTube's own fullscreen controls no longer look oversized inside a small floating window. The page viewport floor/hold tuning stays separate; the Exit fullscreen + minimize group is unchanged and still movable.
- **Build 49 (fullscreen scale applies to video + controls):** The custom fullscreen view is now wrapped in a centred host that is resized to the configured percentage. Video, seek bar, play/pause, settings, captions and every other fullscreen overlay lay out at the same size and remain proportional at 60/80/90/100%. The Exit fullscreen + minimize group stays outside that host at full size, and exiting fullscreen restores the WebView exactly as before.
- **Build 50 (fullscreen video + all controls scale together):** Fullscreen % now scales the page's active fullscreen element (video frames, play/pause, seek bar, settings, YouTube overlays, native HTML5 video controls and captions) with a single CSS transform, while the native fullscreen view stays full-size and touch coordinates follow the same transform. This fixes Build 49 where only the viewport shrank and control buttons stayed large. The Exit fullscreen + minimize group stays outside the scaled page at full size, and exiting fullscreen or changing the site setting restores everything cleanly; non-bookmarked sites stay at 100% (YouTube fallback 90%).
- **Build 51 (fullscreen scale diagnostic + CSS scale fix):** Chromium's UA fullscreen stylesheet forces `transform: none !important`, so Fullscreen % now uses the independent CSS `scale` property on the page's active fullscreen element, saving and restoring its previous inline value. Added **Copy fullscreen log** inside the Crash log card on App Settings; it keeps the last fullscreen session's app build, WebView version, host, saved/applied %, script result, fullscreen element tag/class, computed `scale`/`transform` and rects (no full URLs). Legacy saved site entries without `fullScale` now fall back to the host default (YouTube 90, others 100). WebView remote debugging is enabled in debug builds only.

## Download / install

1. Open **Releases** on the right side of the repository.
2. Download the latest `Floating-<version>-build-<run>.apk`.
3. Install it on the phone (allow "Install unknown apps" for the browser/file manager you use).
4. Open **Floating** → allow **Overlay** and **Notifications**.
5. On HyperOS also open **App info > Battery saver > No restrictions** and enable **Autostart** if available. If Android blocks permissions for a sideloaded app, use **App info > 3-dot menu > Allow restricted settings**.

CI only proves that the Gradle build succeeded. It does not install or test the APK on a device; please test on your Redmi 15 4G (Android 16 / HyperOS 3) and report issues.

## What is in Floating (Stage 1 + Stage 2)

### Floating window
- Own overlay window (`TYPE_APPLICATION_OVERLAY`), because HyperOS floating window is not supported on this phone.
- Compact top bar/toolbar/tab chips to save space in the floating window; the tab strip appears once 2+ tabs are open.
- Move by dragging the `⠿` handle in the top bar; resize with the bottom-right `◢` handle. Open `Aa` to find the **T+W / T / W / UI** button, which changes which parts scale.
- Size is stored as fractions of the screen, position/size separately for portrait and landscape.
- **Text & UI size:** `Aa` opens A− / A+ (base 30–300%, effective zoom 20–500%), Auto ON/OFF and Reset. The mode button cycles **T+W** (web text + element buttons/images/layout), **T** (web text only), **W** (web elements only, text unchanged), and **UI** (floating-window chrome and Notes scale text, padding, margins and buttons together). Web modes never scale the floating window chrome. Text, web-element and UI values are stored independently, so switching mode never changes an existing size. In **Browser** and **Translate**, CSS zoom scales web elements while an inverse native text zoom keeps net text on the stored text value; **Notes** follows the UI text zoom. The A− / A+ step is configurable in the main app Settings (1–50%, default **5%**). **Auto ON** recalculates web zoom from the window width (0.75–1.35x, 1% steps); **Auto OFF** keeps the base zoom fixed.
- **Text select / copy / paste:** long-press text anywhere in the floating window (Browser pages, Notes preview/editor, Translate) to select it; the Copy / Cut / Paste / Select all menu appears inside the floating window itself (the overlay has no Activity action-mode bar) and stays above the content. Tap the menu buttons to act, or `✕` to close.
- Minimize (`—`, yellow) turns the window into a draggable circular bubble (`F`); tap the bubble to restore.
- Close (`✕`, red) turns the whole feature off and stops the service.
- Mode switch: **🌐 Browser | 📝 Notes | 文A Translate** (icon-only tabs; the three tab hit areas flex to fill all space up to the Aa button). Browser media pauses when you switch away to Notes or Translate; returning resumes it. Browser toolbar/tab strip hide outside Browser mode.
- **Browser fullscreen webview:** the toolbar's **Full** button hides the top bar, toolbar and tab strip so the WebView fills the whole floating window. Only the three fullscreen controls remain on top (red close `✕`, yellow minimize `—`, and **Exit** which restores the previous layout/panel state), plus the pinned window **⠿** move handle at top-left and **◢** resize handle at bottom-right. Long-press the control bar (or video **Exit fullscreen** button) and drag to reposition it; those floating buttons stay clamped inside the window. Minimizing to the bubble keeps this mode, so reopening restores the fullscreen WebView; tapping **Exit** or switching to Notes/Translate leaves it.
- **Notes:** unlimited notes (no cap) with title + body. Tapping a note in the list opens a read-only **preview** first (selectable text); **Edit** opens the editor, **Copy** copies the full title + body, and **← List** goes back. Auto-save while typing, delete, and blank-note cleanup. Notes are stored locally in app prefs.
- **Translate:** Google Translate runs inside the Translate tab (no API key), with a language label, Swap and Reload buttons. Source/target languages are chosen in the main app settings. Switching away pauses its audio.

### Keyboard rule
- Keyboard works in overlay inputs (the overlay window is focusable and uses `adjustResize`).
- **Only when the keyboard opens while in landscape:** the browser toolbar becomes smaller and the tab strip hides. It restores when the keyboard closes.
- Rotating the phone alone does not change the toolbar/tab-strip mode; it only restores that orientation's window geometry.

### On/off and sync
- Quick Settings tile **Floating window** toggles the window on/off.
- The main app has the same **Turn ON / Turn OFF** button.
- State is stored in one place (`FloatingController`), broadcast to the app, and pushed to the tile via `TileService.requestListeningState`, so tile ↔ app ↔ window stay in sync.
- While ON: foreground service + ongoing notification "Floating window cholche" with no Stop button.
- Turning OFF stops the service completely and removes the notification, windows and bubble.
- **Second (Android System) notification:** Android itself posts "Floating is displaying over other apps" from the `android` package because an overlay window is active. Apps cannot cancel another package's notification programmatically, so Floating keeps only its own single foreground notification. On the phone, open **Android System notifications** from the setup card (or Settings > Apps > Android System > Notifications) and turn off the **Display over other apps** channel to leave only the Floating notification.

### Permissions, setup, crash log
- Main screen shows live status for overlay and notification permissions with buttons to grant/open settings.
- Guidance for HyperOS battery restrictions and Android "Restricted settings" for sideloaded apps.
- Crash logs are saved to the app-private file `files/crash_log.txt` (uncaught Java/Kotlin exceptions and service errors, up to 128 KB). **Copy crash log** copies the saved text to the clipboard. Native WebView/Chromium renderer crashes cannot always be caught by the Java handler; renderer death is logged via `onRenderProcessGone` where possible.

### Browser
- Multiple tabs (up to 8), compact tab strip with per-tab close, new tab, back/forward/reload/home, desktop mode per tab.
- Start page is the built-in **Floating Home** bookmark page (follows the app theme, visible offline); a custom homepage URL can be set in the main app, leave it empty to use the bookmark page. Bookmarks are added/deleted/set-home from the main app.
- On Floating Home, after the bookmark cards there is a **Visit a URL** box: type a domain or full URL (https:// is added automatically for bare domains) and tap **Go** to open it in the same tab.
- **Viewport floor:** every non-YouTube site automatically uses the default CSS-height floor of 420px (engage) / 450px (hold), so pages stay readable in a small window. Bookmarked sites also appear in **Per-site tuning**, where that site's ON/OFF, Floor and Hold can be changed; YouTube stays fixed at 420 / 450 for fullscreen safety.
- While the floating window is ON, **every open tab keeps its own WebView loaded**. Switching tabs only changes visibility and pauses media in the hidden tab; nothing is destroyed or reloaded. There is still no session restore after the service is stopped/restarted (by design).
- Cookies, logins and site storage are kept (CookieManager + DOM storage). Tabs are not persisted across restarts.
- If a page fails to load, a visible error card with detail + **Retry** appears instead of an unexplained black area.
- Links with non-`http/https/about` schemes (`intent://`, `market://`, `fb://`, `whatsapp://`, `mailto:`, `tel:` etc.) are blocked so websites cannot launch external apps.
- Google sign-in inside WebView is blocked by Google itself. This app does **not** spoof or bypass it. Guest YouTube browsing works (default homepage `https://www.youtube.com/`).
- Fullscreen video opens inside the floating window's own bounds (a full-size layer inside the overlay) with an **Exit fullscreen** button, not as a separate activity or external player. Long-press that button to drag it; it stays inside the window. Browser fullscreen-webview mode (**Full**) is separate and keeps the page itself full-window with three controls.
- **Download:** direct `http/https` file links go to Android's DownloadManager; the file is saved in the public Downloads folder on Android 10+ (app-specific Downloads folder on older supported versions) and a completion notification is shown. `blob:`/`data:` links are not supported yet.
- **Upload:** web pages with `<input type="file">` open the Android system file picker (single or multiple files as requested by the page); the chosen file URI is passed back to the WebView. No storage permission is needed.

### Appearance / theme
- Main app has an **Appearance** card with **System**, **Dark** and **Light** (theme control lives only in the main app, not in the floating window).
- Changing the theme re-themes the main app, floating window chrome, Notes, Translate, and the built-in Floating Home page.
- WebView pages use a matching light/dark framework theme (`isLightTheme`) so `prefers-color-scheme` follows the selected app theme. Chromium algorithmic darkening is allowed in Dark mode and disabled in Light mode (API 33+; legacy force-dark best-effort on API 29–32). Sites with their own theme toggle may still follow their own CSS.
- On theme change, open WebViews are recreated with the new theme and reload their current page so the page appearance updates immediately; tabs stay open.
- System mode follows the Android dark theme and switches live when the system theme changes.

### Settings (main app)
- **Bookmarks & homepage:** add/delete bookmarks, set a bookmark as homepage, or enter an optional custom homepage URL (blank = Floating Home).
- **Translate languages:** source (Auto + languages) and target language selectors; changing them refreshes the Translate tab.
- **Appearance:** Dark / Light / System, plus **Text size step** (A− / A+ step, 1–50%, default 5%).
- **YouTube.com default video settings:** default playback speed (0.25x–2x, default 1x), quality/resolution (Auto or 144p–2160p; unavailable qualities fall back to the best available below the chosen level), captions (Default / Off / On) and autoplay (Default / Off / On). Applied to every YouTube.com visit and reflected in YouTube's player settings/controls where available (desktop and mobile). Speed, resolution/quality, captions or autoplay picked inside the YouTube player are remembered per tab (including next videos in that tab) and override only the app defaults for that tab without changing the saved app defaults; a tab without its own choice uses the app defaults.
- **Clear cache (login thakbe):** clears every tab's WebView cache plus Chromium/app disk caches and CacheStorage while keeping cookies/logins.

### Media pause
Media is paused (JS pauses `<video>/<audio>`, then `WebView.onPause()` + `pauseTimers()`) when:
- minimized to the bubble,
- switching from Browser to Notes or Translate (Translate audio also pauses when leaving Translate or minimizing/screen-off),
- the screen turns off (`ACTION_SCREEN_OFF`).
It resumes when returning to Browser/Translate in the visible window with the screen on.
**YouTube resize behaviour:** YouTube (and its subdomains) keeps a native-height WebView whose meta viewport enforces a CSS-height floor of 420px (engage) / 450px (hold hysteresis), and on wide windows the WebView itself is capped to 0.95x the content height and centred so the CSS viewport always stays portrait (the rest of the width is empty on YouTube only). The portrait cap is applied inside the same layout pass as a resize, the floor is updated inside the page before YouTube sees the resize, and below-floor intermediate resize events are held back from YouTube. The page also reports virtual outer-window dimensions large enough not to trigger YouTube's small-window picture-in-picture pause on timeupdate. The WebView itself stays at scale 1 with no transform or reload; other sites use the default 420 / 450 floor, with per-site overrides available for bookmarked sites.

### RAM / cache
- All open tabs keep a WebView while floating window is ON (as requested). More open tabs means more RAM use, so close unneeded tabs to free memory.
- A WebView renderer reclaimed/crashed is handled with `onRenderProcessGone`: the affected tab is recreated and reloaded automatically; crash log records a short note without a fake stack trace.
- On `onTrimMemory` / `onLowMemory`, WebView RAM cache is cleared (`clearCache(false)`).
- Disk cache is checked and cleared if WebView data exceeds 80 MB; **Clear cache (login thakbe)** clears all open WebView caches, CacheStorage/service-worker caches and Chromium cache files without clearing cookies/localStorage logins, so logins stay.
- **Real limits:** Chromium's WebView renderer memory is managed by the OS/Chromium, not by this app. A long video page can still grow its renderer heap over time; the app can cap tab count, trim cache, handle renderer crashes, and let Chromium reclaim memory, but Android does not let an app set a hard memory ceiling on a WebView renderer. Closing tabs or turning the floating window OFF/ON is the reliable reset.

## Signing (as requested)

This public repo intentionally stores its release signing key and passwords inside the repo. `.github/workflows/android.yml` generates `signing/release.keystore` once in CI with `keytool` (using `signing/signing.properties`), commits it back with `[skip ci]`, and every later release reuses it. `versionCode` = GitHub Actions `run_number`, so every published release increases it and installs over older versions without data loss.

**Risk:** anyone can read the key and sign an APK that looks like this app. This is a deliberate personal-sideload trade-off. Details: `signing/README.md`.

## Build pipeline

- Workflow: `.github/workflows/android.yml` (push to `main` or manual `workflow_dispatch`).
- Toolchain: JDK 17, AGP 8.10.1, Gradle 8.11.1, Kotlin 2.1.21, compile/target SDK 36, min SDK 26.
- Builds `assembleRelease`, uploads the APK as an Actions artifact, and publishes a GitHub Release with the signed APK.
- The build job's release notes explicitly say the APK is build-verified only, not device-tested.

## Icon

The unique icon lives at `assets/app_icon.png` (1024×1024). `tools/generate_icon.py` generates it (pure Python stdlib) plus the adaptive foreground and legacy mipmaps. The user does not need to upload an icon.

## Project layout

- `app/src/main/java/com/arafat125ar/floating/`
  - `MainActivity.kt` — setup screen, app toggle, appearance, languages, bookmarks/homepage, cache, crash log
  - `FloatingService.kt` — foreground service, overlay window/bubble, geometry, keyboard rules, mode switching, theme sync, media pause
  - `BrowserController.kt` — tabs (one live WebView per tab), bookmark home + URL box, text zoom, fullscreen video, download/upload, cache, theme refresh
  - `YoutubeSettings.kt` — YouTube.com default player settings injection + per-tab playback speed persistence/recovery across minimize/restore
  - `NotesStore.kt`, `NotesController.kt` — local notes (unlimited), list/preview/editor, copy full note, auto-save, text-size scaling
  - `ActionModeHost.kt` — overlay root action-mode host; draws in-window text selection menu (Copy/Cut/Paste/Select all) for WebView and native text fields
  - `TranslateController.kt`, `Languages.kt` — embedded Google Translate tab + language list
  - `FilePickerActivity.kt` — transparent system file-picker trampoline for WebView uploads
  - `WebAppearance.kt` — themed WebView context + dark/light page appearance sync + text/UI/both page zoom (`WebZoom`)
  - `FloatingController.kt` — single source of truth for state, start/stop, tile refresh, live settings refresh
  - `FloatingTileService.kt` — Quick Settings tile
  - `SettingsStore.kt`, `OverlayGeometry.kt`, `CrashLogger.kt`, `FloatingApp.kt`, `Ui.kt`
- `.github/workflows/android.yml` — CI build, signing bootstrap, GitHub Release
- `signing/` — committed public signing setup (generated keystore appears after first CI run)
- `assets/app_icon.png`, `tools/generate_icon.py` — icon source/output
