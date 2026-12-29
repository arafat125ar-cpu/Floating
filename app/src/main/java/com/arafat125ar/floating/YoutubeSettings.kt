package com.arafat125ar.floating

import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

/**
 * YouTube.com default player settings and per-tab playback speed recovery.
 *
 * The WebView's onPause/onResume (used when minimizing the floating window to the bubble) can make
 * YouTube's player reset the media element's playbackRate back to 1x even though YouTube's own
 * settings menu still shows the saved speed. This script keeps the desired rate applied on every
 * video/ratechange/resume event, and reports user-picked speed menu selections back to Kotlin so
 * each tab remembers its own speed independently from the app defaults.
 */
object YoutubeSettings {
    private val ORIGINS = setOf(
        "https://youtube.com",
        "https://*.youtube.com"
    )

    private val API_BODY = """
        var existing = window.__floatingYoutubeSettings;
        var api = existing;
        if (!api) {
          api = {};
          api.enabled = true;
          api.configured = false;
          api.defaults = { speed: 1, quality: 'auto', captions: 'default', autoplay: 'default' };
          api.tabSpeed = null;
          api.reportedTabSpeed = null;
          api.userSpeedUntil = 0;
          api.lastRate = 0;
          api.pageKey = '';
          api.settingsKey = '';
          api.settingsToken = 0;
          api.settingsTimers = [];
          api.qualityDone = '';
          api.captionDone = '';
          api.autoplayDone = '';
          api.installed = false;

          api.validSpeed = function(v) {
            return typeof v === 'number' && isFinite(v) && v >= 0.25 && v <= 4;
          };

          api.desiredSpeed = function() {
            var s = (api.tabSpeed !== null && typeof api.tabSpeed !== 'undefined')
              ? api.tabSpeed : api.defaults.speed;
            if (!api.validSpeed(s)) s = 1;
            return s;
          };

          api.player = function() {
            try {
              var p = document.getElementById('movie_player');
              if (p) return p;
              return document.querySelector('.html5-video-player');
            } catch (e) { return null; }
          };

          api.isAd = function() {
            try {
              var p = api.player();
              if (!p || !p.classList) return false;
              return p.classList.contains('ad-showing') || p.classList.contains('ad-interrupting');
            } catch (e) { return false; }
          };

          api.primaryVideo = function() {
            try {
              var p = api.player();
              if (p) {
                var pv = p.querySelector('video.html5-main-video') || p.querySelector('video');
                if (pv) return pv;
              }
            } catch (e) {}
            try {
              var all = document.querySelectorAll('video');
              for (var i = 0; i < all.length; i++) {
                if (!all[i].paused && !all[i].ended) return all[i];
              }
              if (all.length) return all[0];
            } catch (e) {}
            return null;
          };

          api.videoKey = function() {
            try {
              var p = api.player();
              if (p && p.getVideoData) {
                var data = p.getVideoData();
                if (data && data.video_id) return String(data.video_id);
              }
            } catch (e) {}
            try { return String(location.href || ''); } catch (e) { return ''; }
          };

          api.applySpeedTo = function(v) {
            if (!v || api.isAd()) return;
            var now = Date.now();
            if (api.userSpeedUntil > 0 && now <= api.userSpeedUntil) return;
            var rate = api.desiredSpeed();
            try {
              if (Math.abs((v.defaultPlaybackRate || 1) - rate) > 0.001) {
                v.defaultPlaybackRate = rate;
              }
              if (Math.abs((v.playbackRate || 1) - rate) > 0.001) {
                v.playbackRate = rate;
                api.lastRate = rate;
              }
            } catch (e) {}
          };

          api.applySpeedAll = function() {
            if (!api.enabled) return;
            try {
              var all = document.querySelectorAll('video');
              for (var i = 0; i < all.length; i++) api.applySpeedTo(all[i]);
            } catch (e) {}
          };

          api.speedBurst = function() {
            var delays = [0, 120, 350, 800, 1500, 2600];
            for (var i = 0; i < delays.length; i++) {
              (function(d) {
                setTimeout(function() {
                  try { api.applySpeedAll(); } catch (e) {}
                }, d);
              })(delays[i]);
            }
          };

          api.setTabSpeedFromUser = function(rate) {
            rate = Number(rate);
            if (!api.validSpeed(rate)) return;
            api.tabSpeed = rate;
            api.userSpeedUntil = 0;
            api.lastRate = rate;
            if (api.reportedTabSpeed !== rate) {
              api.reportedTabSpeed = rate;
              try {
                var b = window.__floatingYoutubeBridge;
                if (b && b.setSpeed) b.setSpeed(rate);
              } catch (e) {}
            }
            api.applySpeedAll();
          };

          api.onRateChange = function(ev) {
            var v = ev && ev.target;
            if (!v || String(v.tagName || '').toUpperCase() !== 'VIDEO') return;
            var rate = Number(v.playbackRate);
            if (!api.validSpeed(rate)) return;
            var now = Date.now();
            if (api.userSpeedUntil > 0 && now <= api.userSpeedUntil) {
              api.setTabSpeedFromUser(rate);
              return;
            }
            var desired = api.desiredSpeed();
            if (Math.abs(rate - desired) > 0.001) {
              // YouTube/WebView reset the rate (minimize/restore, new pipeline, etc.).
              api.applySpeedTo(v);
              setTimeout(api.applySpeedAll, 60);
              setTimeout(api.applySpeedAll, 450);
            } else {
              api.lastRate = rate;
            }
          };

          api.speedFromLabel = function(text) {
            var t = String(text || '').replace(/\s+/g, ' ').trim().toLowerCase();
            if (!t) return null;
            var m = /^([0-9]+([.,][0-9]+)?)\s*[x×]\s*/.exec(t);
            if (m && m[0].length === t.length) {
              var v = parseFloat(m[1].replace(',', '.'));
              return api.validSpeed(v) ? v : null;
            }
            if (t === 'normal' || t === 'স্বাভাবিক' || t === 'सामान्य' || t === 'साधारण') return 1;
            return null;
          };

          api.isNonSpeedMenuLabel = function(text) {
            var t = String(text || '').replace(/\s+/g, ' ').trim().toLowerCase();
            if (!t) return true;
            if (/^[0-9]+\s*p/.test(t)) return true;
            var words = ['playback speed', 'speed', 'quality', 'resolution', 'subtitles',
              'captions', 'autoplay', 'stable volume', 'annotations', 'ambient', 'loop',
              'mute', 'volume', 'settings', 'watch later', 'share'];
            for (var i = 0; i < words.length; i++) {
              if (t.indexOf(words[i]) >= 0) return true;
            }
            return false;
          };

          api.onClick = function(ev) {
            try {
              var target = ev && ev.target;
              if (!target || !target.closest) return;
              var item = target.closest('.ytp-menuitem');
              if (!item) return;
              if (!item.closest('.ytp-settings-menu') && !item.closest('.ytp-popup')) return;
              var text = item.textContent || '';
              var parsed = api.speedFromLabel(text);
              if (parsed !== null) {
                api.setTabSpeedFromUser(parsed);
                api.speedBurst();
                return;
              }
              if (api.isNonSpeedMenuLabel(text)) return;
              // Unknown/localized label (for example "Normal" in another language): let the
              // ratechange that follows this click become this tab's speed.
              api.userSpeedUntil = Date.now() + 1200;
            } catch (e) {}
          };

          api.onKeyDown = function(ev) {
            try {
              var k = ev && ev.key;
              if (k === '<' || k === '>' || (ev.shiftKey && (k === ',' || k === '.'))) {
                api.userSpeedUntil = Date.now() + 1000;
              }
            } catch (e) {}
          };

          api.applyQuality = function() {
            var want = String(api.defaults.quality || 'auto');
            var p = api.player();
            if (!p) return false;
            if (want === 'auto') {
              try {
                if (p.setPlaybackQualityRange) {
                  try { p.setPlaybackQualityRange('auto', 'auto'); }
                  catch (e1) { try { p.setPlaybackQualityRange('auto'); } catch (e2) {} }
                }
                if (p.setPlaybackQuality) {
                  try { p.setPlaybackQuality('auto'); } catch (e3) {}
                }
              } catch (e) {}
              return true;
            }
            if (!p.getAvailableQualityLevels) return false;
            if (!p.setPlaybackQualityRange && !p.setPlaybackQuality) return false;
            var available = [];
            try { available = p.getAvailableQualityLevels() || []; } catch (e) { available = []; }
            if (!available || !available.length) return false;
            var ranks = {
              tiny: 144, small: 240, medium: 360, large: 480,
              hd720: 720, hd1080: 1080, hd1440: 1440, hd2160: 2160,
              hd2880: 2880, highres: 4320
            };
            var wantRank = ranks[want] || 0;
            if (!wantRank) return false;
            var best = null;
            var bestRank = -1;
            var lowest = null;
            var lowestRank = 999999;
            for (var i = 0; i < available.length; i++) {
              var q = String(available[i] || '').toLowerCase();
              var r = ranks[q];
              if (!r) continue;
              if (r < lowestRank) { lowestRank = r; lowest = q; }
              if (r <= wantRank && r > bestRank) { bestRank = r; best = q; }
            }
            var pick = best || lowest;
            if (!pick) return false;
            try {
              if (p.setPlaybackQualityRange) {
                try { p.setPlaybackQualityRange(pick, pick); }
                catch (e1) { try { p.setPlaybackQualityRange(pick); } catch (e2) {} }
              }
              if (p.setPlaybackQuality) {
                try { p.setPlaybackQuality(pick); } catch (e3) {}
              }
              return true;
            } catch (e) {
              return false;
            }
          };

          api.applyCaptions = function() {
            var want = String(api.defaults.captions || 'default');
            if (want === 'default') return true;
            var btn = null;
            try { btn = document.querySelector('.ytp-subtitles-button'); } catch (e) {}
            if (!btn) return false;
            var on = false;
            try {
              var pressed = btn.getAttribute('aria-pressed');
              if (pressed === 'true') on = true;
              else if (pressed === 'false') on = false;
              else if (btn.getAttribute('data-value') === 'true') on = true;
              else if (btn.classList.contains('ytp-button-active') ||
                btn.classList.contains('ytp-subtitles-button-active')) on = true;
            } catch (e) {}
            var wantOn = want === 'on';
            if (on !== wantOn) {
              try { btn.click(); } catch (e) {}
            }
            return true;
          };

          api.autoplayState = function(btn) {
            try {
              var checked = btn.getAttribute('aria-checked');
              if (checked === 'true') return true;
              if (checked === 'false') return false;
              var val = btn.getAttribute('data-value');
              if (val === 'true') return true;
              if (val === 'false') return false;
              if (btn.classList.contains('ytp-autonav-toggle-button-checked')) return true;
              if (btn.querySelector &&
                btn.querySelector('.ytp-autonav-toggle-button-checked')) return true;
            } catch (e) {}
            return null;
          };

          api.applyAutoplay = function() {
            var want = String(api.defaults.autoplay || 'default');
            if (want === 'default') return true;
            var wantOn = want === 'on';
            var btn = null;
            try { btn = document.querySelector('.ytp-autonav-toggle-button'); } catch (e) {}
            if (btn) {
              var on = api.autoplayState(btn);
              if (on === null) {
                var p = api.player();
                if (p && typeof p.setAutoplay === 'function') {
                  try { p.setAutoplay(wantOn); return true; } catch (e) {}
                }
                return false;
              }
              if (on !== wantOn) {
                try { btn.click(); } catch (e) {}
              }
              return true;
            }
            var p2 = api.player();
            if (p2 && typeof p2.setAutoplay === 'function') {
              try { p2.setAutoplay(wantOn); return true; } catch (e) {}
            }
            return false;
          };

          api.applyPlayerSettingsOnce = function(tok) {
            if (tok !== api.settingsToken) return;
            if (!api.enabled || api.isAd()) return;
            var key = api.videoKey() + '|' + (location.href || '');
            if (key !== api.settingsKey) {
              api.settingsKey = key;
              api.qualityDone = '';
              api.captionDone = '';
              api.autoplayDone = '';
            }
            var qKey = key + '|' + api.defaults.quality;
            if (api.qualityDone !== qKey) {
              if (api.applyQuality()) api.qualityDone = qKey;
            }
            var cKey = key + '|' + api.defaults.captions;
            if (api.captionDone !== cKey) {
              if (api.applyCaptions()) api.captionDone = cKey;
            }
            var aKey = key + '|' + api.defaults.autoplay;
            if (api.autoplayDone !== aKey) {
              if (api.applyAutoplay()) api.autoplayDone = aKey;
            }
          };

          api.scheduleSettings = function(delays) {
            for (var i = 0; i < api.settingsTimers.length; i++) {
              try { clearTimeout(api.settingsTimers[i]); } catch (e) {}
            }
            api.settingsTimers = [];
            var token = ++api.settingsToken;
            if (!delays) delays = [250, 800, 1800, 3500, 5500];
            for (var j = 0; j < delays.length; j++) {
              (function(d, tok) {
                var id = setTimeout(function() {
                  if (tok !== api.settingsToken) return;
                  try { api.applyPlayerSettingsOnce(tok); } catch (e) {}
                }, d);
                api.settingsTimers.push(id);
              })(delays[j], token);
            }
          };

          api.onPageMaybeChanged = function() {
            if (!api.enabled) return;
            var key = api.videoKey() + '|' + (location.href || '') + '|' +
              (api.isAd() ? 'ad' : 'main');
            if (key === api.pageKey) return;
            api.pageKey = key;
            api.settingsKey = '';
            api.qualityDone = '';
            api.captionDone = '';
            api.autoplayDone = '';
            api.applySpeedAll();
            api.speedBurst();
            api.scheduleSettings();
          };

          api.applyAll = function(force) {
            if (!api.enabled) return;
            api.applySpeedAll();
            api.speedBurst();
            if (force) {
              api.qualityDone = '';
              api.captionDone = '';
              api.autoplayDone = '';
            }
            api.settingsKey = '';
            api.pageKey = '';
            api.scheduleSettings(force ? [150, 600, 1500, 3000, 5000] : null);
            api.applyPlayerSettingsOnce(api.settingsToken);
          };

          api.configure = function(cfg) {
            if (!cfg) return;
            if (cfg.enabled === false) {
              api.enabled = false;
              api.settingsToken++;
              return;
            }
            api.enabled = true;
            var ns = Number(cfg.speed);
            api.defaults = {
              speed: api.validSpeed(ns) ? ns : 1,
              quality: String(cfg.quality || 'auto'),
              captions: String(cfg.captions || 'default'),
              autoplay: String(cfg.autoplay || 'default')
            };
            if (typeof cfg.tabSpeed === 'number' && api.validSpeed(cfg.tabSpeed)) {
              api.tabSpeed = cfg.tabSpeed;
              api.reportedTabSpeed = cfg.tabSpeed;
            } else {
              api.tabSpeed = null;
              api.reportedTabSpeed = null;
            }
            api.configured = true;
            api.applyAll(true);
          };

          api.reapply = function() {
            if (!api.enabled) return;
            api.onPageMaybeChanged();
            api.applySpeedAll();
            api.speedBurst();
            api.scheduleSettings([150, 700, 1800, 3500]);
            api.applyPlayerSettingsOnce(api.settingsToken);
          };

          api.poll = function() {
            try {
              if (!api.enabled) return;
              api.onPageMaybeChanged();
              var v = api.primaryVideo();
              if (v) {
                var desired = api.desiredSpeed();
                if (Math.abs((v.playbackRate || 1) - desired) > 0.001) {
                  api.applySpeedTo(v);
                }
              }
            } catch (e) {}
          };

          api.install = function() {
            if (api.installed) return;
            api.installed = true;
            try { document.addEventListener('ratechange', api.onRateChange, true); } catch (e) {}
            try { document.addEventListener('click', api.onClick, true); } catch (e) {}
            try { window.addEventListener('keydown', api.onKeyDown, true); } catch (e) {}
            var mediaEvents = ['loadedmetadata', 'durationchange', 'play', 'playing',
              'canplay', 'loadeddata', 'emptied', 'seeking', 'seeked'];
            for (var i = 0; i < mediaEvents.length; i++) {
              (function(evName) {
                try {
                  document.addEventListener(evName, function(ev) {
                    var v = ev && ev.target;
                    if (!v || String(v.tagName || '').toUpperCase() !== 'VIDEO') return;
                    api.applySpeedTo(v);
                    api.onPageMaybeChanged();
                  }, true);
                } catch (e) {}
              })(mediaEvents[i]);
            }
            try {
              document.addEventListener('visibilitychange', function() {
                if (document.visibilityState === 'visible') api.reapply();
              }, true);
            } catch (e) {}
            try {
              window.addEventListener('focus', function() { api.applySpeedAll(); }, true);
            } catch (e) {}
            try {
              window.addEventListener('pageshow', function() { api.reapply(); }, true);
            } catch (e) {}
            try {
              window.addEventListener('yt-navigate-finish', function() {
                api.onPageMaybeChanged();
              }, true);
            } catch (e) {}
            try {
              document.addEventListener('yt-page-data-updated', function() {
                api.onPageMaybeChanged();
              }, true);
            } catch (e) {}
            try {
              window.addEventListener('popstate', function() { api.onPageMaybeChanged(); }, true);
            } catch (e) {}
            try {
              window.addEventListener('hashchange', function() { api.onPageMaybeChanged(); }, true);
            } catch (e) {}
            try {
              if (document.readyState === 'loading') {
                document.addEventListener('DOMContentLoaded', function() {
                  api.onPageMaybeChanged();
                  api.speedBurst();
                }, true);
              }
            } catch (e) {}
            try {
              window.addEventListener('load', function() {
                api.onPageMaybeChanged();
                api.speedBurst();
              }, true);
            } catch (e) {}
            try { setInterval(api.poll, 600); } catch (e) {}
            api.onPageMaybeChanged();
            api.speedBurst();
          };

          window.__floatingYoutubeSettings = api;
          api.install();
        }
    """.trimIndent()

    private val DOCUMENT_START_JS =
        "(function(){try{if(window.top!==window)return;" + API_BODY + "}catch(e){}})()"

    fun install(wv: WebView) {
        try {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                DiagLog.event("yt-settings", "DOCUMENT_START_SCRIPT unsupported; injection on navigation only")
                return
            }
            WebViewCompat.addDocumentStartJavaScript(wv, DOCUMENT_START_JS, ORIGINS)
            DiagLog.event("yt-settings", "document-start script installed")
        } catch (t: Throwable) {
            DiagLog.event("yt-settings", "document-start install failed: ${t.message}")
            CrashLogger.log(wv.context, "YoutubeSettings.install", t)
        }
    }

    private fun configJson(defaults: SettingsStore.YoutubeDefaults, tabSpeed: Float?): String {
        return JSONObject()
            .put("enabled", true)
            .put("speed", defaults.speed.toDouble())
            .put("quality", defaults.quality)
            .put("captions", defaults.captions)
            .put("autoplay", defaults.autoplay)
            .put("tabSpeed", tabSpeed?.toDouble() ?: JSONObject.NULL)
            .toString()
    }

    fun configure(wv: WebView, defaults: SettingsStore.YoutubeDefaults, tabSpeed: Float?) {
        try {
            val json = configJson(defaults, tabSpeed)
            val fast = "(function(){try{var a=window.__floatingYoutubeSettings;" +
                "if(!a)return 0;a.configure($json);return 1;}catch(e){return 0;}})()"
            wv.evaluateJavascript(fast) { result ->
                if (result?.toDoubleOrNull() != 1.0) injectAndConfigure(wv, json)
            }
        } catch (t: Throwable) {
            CrashLogger.log(wv.context, "YoutubeSettings.configure", t)
        }
    }

    fun reapply(wv: WebView, defaults: SettingsStore.YoutubeDefaults, tabSpeed: Float?) {
        try {
            val json = configJson(defaults, tabSpeed)
            val fast = "(function(){try{var a=window.__floatingYoutubeSettings;" +
                "if(!a)return 0;a.reapply();return 1;}catch(e){return 0;}})()"
            wv.evaluateJavascript(fast) { result ->
                if (result?.toDoubleOrNull() != 1.0) injectAndConfigure(wv, json)
            }
        } catch (t: Throwable) {
            CrashLogger.log(wv.context, "YoutubeSettings.reapply", t)
        }
    }

    private fun injectAndConfigure(wv: WebView, json: String) {
        try {
            val js = "(function(){try{" + API_BODY +
                "var a=window.__floatingYoutubeSettings;if(a)a.configure($json);" +
                "}catch(e){}})()"
            wv.evaluateJavascript(js, null)
        } catch (t: Throwable) {
            CrashLogger.log(wv.context, "YoutubeSettings.injectAndConfigure", t)
        }
    }
}
