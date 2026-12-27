# Floating

A lightweight personal floating browser for Android, built in native Kotlin with Android WebView (no third-party libraries) and released by GitHub Actions.

- **Stage 1 (current):** floating overlay window, bubble, Quick Settings tile, app on/off, synced state, running notification, permission/setup screen, crash log, browser tabs/bookmarks, media pause, RAM/cache handling.
- **Stage 2 (next):** Notes, Translate, full settings (theme, languages), download/upload and polish.

## Download / install (Stage 1)

1. Open **Releases** on the right side of the repository.
2. Download the latest `Floating-<version>-build-<run>.apk`.
3. Install it on the phone (allow "Install unknown apps" for the browser/file manager you use).
4. Open **Floating** → allow **Overlay** and **Notifications**.
5. On HyperOS also open **App info > Battery saver > No restrictions** and enable **Autostart** if available. If Android blocks permissions for a sideloaded app, use **App info > 3-dot menu > Allow restricted settings**.

CI only proves that the Gradle build succeeded. It does not install or test the APK on a device; please test on your Redmi 15 4G (Android 16 / HyperOS 3) and report issues.

## What is in Stage 1

### Floating window
- Own overlay window (`TYPE_APPLICATION_OVERLAY`), because HyperOS floating window is not supported on this phone.
- Compact top bar/toolbar/tab chips to save space in the floating window; the tab strip appears once 2+ tabs are open.
- Move by dragging the `⠿` handle in the top bar; resize with the bottom-right `◢` handle.
- Size is stored as fractions of the screen, position/size separately for portrait and landscape.
- **Text size:** `Aa` opens A− / A+ (base 80–160%), Auto ON/OFF and Reset. Auto ON scales text with window width inside a controlled ±12% range (5% steps), so resizing never makes text jump dramatically.
- Minimize (`—`) turns the window into a draggable circular bubble (`F`); tap the bubble to restore.
- Close (`✕`) turns the whole feature off and stops the service.
- Mode switch: **Browser | Notes | Translate**. Notes/Translate are Stage 2 placeholders in this build; switching to them pauses browser media.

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

### Permissions, setup, crash log
- Main screen shows live status for overlay and notification permissions with buttons to grant/open settings.
- Guidance for HyperOS battery restrictions and Android "Restricted settings" for sideloaded apps.
- Crash logs are saved to the app-private file `files/crash_log.txt` (uncaught Java/Kotlin exceptions and service errors, up to 128 KB). **Copy crash log** copies the saved text to the clipboard. Native WebView/Chromium renderer crashes cannot always be caught by the Java handler; renderer death is logged via `onRenderProcessGone` where possible.

### Browser
- Multiple tabs (up to 8), compact tab strip with per-tab close, new tab, back/forward/reload/home, desktop mode per tab.
- Start page is the built-in **Floating Home** bookmark page (dark theme, visible even before network loads); a custom homepage URL can be set in the main app, leave it empty to use the bookmark page. Bookmarks are added/deleted/set-home from the main app.
- While the floating window is ON, **every open tab keeps its own WebView loaded**. Switching tabs only changes visibility and pauses media in the hidden tab; nothing is destroyed or reloaded. There is still no session restore after the service is stopped/restarted (by design).
- Cookies, logins and site storage are kept (CookieManager + DOM storage). Tabs are not persisted across restarts.
- If a page fails to load, a visible error card with detail + **Retry** appears instead of an unexplained black area.
- Links with non-`http/https/about` schemes (`intent://`, `market://`, `fb://`, `whatsapp://`, `mailto:`, `tel:` etc.) are blocked so websites cannot launch external apps.
- Google sign-in inside WebView is blocked by Google itself. This app does **not** spoof or bypass it. Guest YouTube browsing works (default homepage `https://www.youtube.com/`).
- Fullscreen video opens inside the floating window's own bounds (a full-size layer inside the overlay) with an **Exit fullscreen** button, not as a separate activity or external player.
- Downloads show a placeholder message in Stage 1; download/upload handling arrives in Stage 2.

### Media pause
Media is paused (JS pauses `<video>/<audio>`, then `WebView.onPause()` + `pauseTimers()`) when:
- minimized to the bubble,
- switching from Browser to Notes or Translate,
- the screen turns off (`ACTION_SCREEN_OFF`).
It resumes when returning to Browser in the visible window with the screen on.

### RAM / cache
- All open tabs keep a WebView while floating window is ON (as requested). More open tabs means more RAM use, so close unneeded tabs to free memory.
- A WebView renderer reclaimed/crashed is handled with `onRenderProcessGone`: the affected tab is recreated and reloaded automatically; crash log records a short note without a fake stack trace.
- On `onTrimMemory` / `onLowMemory`, WebView RAM cache is cleared (`clearCache(false)`).
- Disk cache is checked and cleared if WebView data exceeds 80 MB; **Clear cache (login thakbe)** clears WebView cache without clearing cookies, so logins stay.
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
  - `MainActivity.kt` — setup screen, app toggle, bookmarks/homepage, crash log card
  - `FloatingService.kt` — foreground service, overlay window/bubble, geometry, keyboard rules, media pause
  - `BrowserController.kt` — tabs (one live WebView per tab), WebViewClient/ChromeClient, bookmark home, text zoom, fullscreen video, cache
  - `FloatingController.kt` — single source of truth for state, start/stop, tile refresh
  - `FloatingTileService.kt` — Quick Settings tile
  - `SettingsStore.kt`, `OverlayGeometry.kt`, `CrashLogger.kt`, `FloatingApp.kt`, `Ui.kt`
- `.github/workflows/android.yml` — CI build, signing bootstrap, GitHub Release
- `signing/` — committed public signing setup (generated keystore appears after first CI run)
- `assets/app_icon.png`, `tools/generate_icon.py` — icon source/output
