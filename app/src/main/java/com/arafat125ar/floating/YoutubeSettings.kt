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
 * video/ratechange/resume event, syncs YouTube's player API so its settings UI matches, and reports
 * user-picked speed menu selections back to Kotlin so each tab remembers its own speed
 * independently from the app defaults.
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
          api.applyingSpeed = false;
          api.lastAppliedAt = 0;
          api.lastPointerAt = 0;
          api.userSpeedUntil = 0;
          api.gestureKey = '';
          api.lastRate = 0;
          api.pageKey = '';
          api.settingsKey = '';
          api.settingsToken = 0;
          api.settingsTimers = [];
          api.qualityDone = '';
          api.settingsWindowUntil = 0;
          api.lastSettingsKick = 0;
          api.lastCaptionActionAt = 0;
          api.lastAutoplayActionAt = 0;
          api.tabCaptions = null;
          api.tabAutoplay = null;
          api.tabQualityUser = false;
          api.reportedCaptions = null;
          api.reportedAutoplay = null;
          api.reportedQualityUser = false;
          api.userEditUntil = 0;
          api.editSnap = null;
          api.editSnapAt = 0;
          api.menuIntent = '';
          api.menuIntentUntil = 0;
          api.installed = false;

          api.validSpeed = function(v) {
            return typeof v === 'number' && isFinite(v) && v >= 0.25 && v <= 4;
          };

          api.cleanText = function(s) {
            return String(s || '').replace(/[\u200B-\u200D\uFEFF]/g, '')
              .replace(/\s+/g, ' ').trim();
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

          api.pageIdentity = function() {
            try {
              return api.videoKey() + '|' + (location.href || '') + '|' +
                (api.isAd() ? 'ad' : 'main');
            } catch (e) { return ''; }
          };

          api.isUserGestureActive = function() {
            return api.userSpeedUntil > 0 && Date.now() <= api.userSpeedUntil &&
              api.pageIdentity() === api.gestureKey;
          };

          api.isElementVisible = function(el) {
            if (!el) return false;
            try {
              if (el.hidden) return false;
              var ah = el.getAttribute ? el.getAttribute('aria-hidden') : null;
              if (ah === 'true') return false;
              var cs = typeof getComputedStyle === 'function' ? getComputedStyle(el) : null;
              if (cs && (cs.display === 'none' || cs.visibility === 'hidden' ||
                  cs.opacity === '0')) return false;
              if (el.getBoundingClientRect) {
                var r = el.getBoundingClientRect();
                if (r && r.width === 0 && r.height === 0) return false;
                var vw = Number(window.innerWidth) || 0;
                var vh = Number(window.innerHeight) || 0;
                if (r && vw > 0 && vh > 0 &&
                    (r.bottom <= 0 || r.right <= 0 || r.top >= vh || r.left >= vw)) {
                  return false;
                }
              }
              return true;
            } catch (e) { return false; }
          };

          api.isSpeedUiOpen = function() {
            var selectors = [
              '.ytp-settings-menu', '.ytp-popup', 'ytm-bottom-sheet',
              'ytm-bottom-sheet-renderer', 'bottom-sheet-container', 'tp-yt-paper-dialog',
              'ytm-menu', '.ytm-menu', '[role="menu"]', '[role="dialog"]'
            ];
            for (var i = 0; i < selectors.length; i++) {
              try {
                var list = document.querySelectorAll(selectors[i]);
                for (var j = 0; j < list.length; j++) {
                  if (api.isElementVisible(list[j])) return true;
                }
              } catch (e) {}
            }
            return false;
          };

          api.applySpeedTo = function(v) {
            if (!v || api.isAd()) return;
            if (api.isUserGestureActive()) return;
            var rate = api.desiredSpeed();
            var changed = false;
            try {
              if (Math.abs((v.defaultPlaybackRate || 1) - rate) > 0.001) {
                v.defaultPlaybackRate = rate;
                changed = true;
              }
            } catch (e) {}
            try {
              if (Math.abs((v.playbackRate || 1) - rate) > 0.001) {
                api.lastAppliedAt = Date.now();
                api.applyingSpeed = true;
                try {
                  v.playbackRate = rate;
                } finally {
                  api.applyingSpeed = false;
                }
                api.lastRate = rate;
                changed = true;
              }
            } catch (e) {
              api.applyingSpeed = false;
            }
            try {
              var p = api.player();
              if (p && typeof p.setPlaybackRate === 'function' &&
                  (!p.contains || p.contains(v))) {
                var pr = null;
                try {
                  if (typeof p.getPlaybackRate === 'function') pr = Number(p.getPlaybackRate());
                } catch (e) {}
                if (!isFinite(pr) || Math.abs(pr - rate) > 0.001) {
                  api.lastAppliedAt = Date.now();
                  api.applyingSpeed = true;
                  try {
                    p.setPlaybackRate(rate);
                  } finally {
                    api.applyingSpeed = false;
                  }
                  changed = true;
                }
              }
            } catch (e) {
              api.applyingSpeed = false;
            }
            if (changed) api.lastRate = rate;
          };

          api.applySpeedAll = function() {
            if (!api.enabled) return;
            try {
              api.hookPlayer();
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

          api.captureSpeedAllowed = function() {
            if (api.applyingSpeed || api.isAd()) return false;
            if (api.isUserGestureActive()) return true;
            return api.isSpeedUiOpen() && Date.now() - api.lastPointerAt < 1500 &&
              Date.now() - api.lastAppliedAt > 400;
          };

          api.hookPlayer = function() {
            var p = api.player();
            if (!p || p.__floatingSpeedHooked) return;
            try {
              if (typeof p.setPlaybackRate !== 'function') return;
              var orig = p.setPlaybackRate;
              var wrapped = function(rate) {
                var r = Number(rate);
                var res;
                if (!api.enabled) return orig.apply(this, arguments);
                try {
                  if (api.validSpeed(r) && api.captureSpeedAllowed() &&
                      Math.abs(r - api.desiredSpeed()) > 0.001) {
                    api.setTabSpeedFromUser(r);
                  }
                } catch (e) {}
                res = orig.apply(this, arguments);
                try {
                  if (api.enabled && !api.applyingSpeed && !api.isUserGestureActive()) {
                    var desired = api.desiredSpeed();
                    var v = api.primaryVideo();
                    if (v && Math.abs((v.playbackRate || 1) - desired) > 0.001) {
                      api.applySpeedTo(v);
                    }
                    if (typeof p.getPlaybackRate === 'function') {
                      var pr = Number(p.getPlaybackRate());
                      if (isFinite(pr) && api.validSpeed(pr) &&
                          Math.abs(pr - desired) > 0.001) {
                        api.applySpeedTo(v);
                      }
                    }
                  }
                } catch (e) {}
                return res;
              };
              p.setPlaybackRate = wrapped;
              p.__floatingSpeedHooked = true;
            } catch (e) {}
          };

          api.setTabSpeedFromUser = function(rate) {
            rate = Number(rate);
            if (!api.validSpeed(rate)) return;
            api.tabSpeed = rate;
            api.userSpeedUntil = 0;
            api.gestureKey = '';
            api.lastRate = rate;
            if (api.reportedTabSpeed !== rate) {
              api.reportedTabSpeed = rate;
              try {
                var b = window.__floatingYoutubeBridge;
                if (b && b.setSpeed) b.setSpeed(rate);
              } catch (e) {}
            }
            api.applySpeedAll();
            api.speedBurst();
          };

          api.onRateChange = function(ev) {
            if (!api.enabled) return;
            var v = ev && ev.target;
            if (!v || String(v.tagName || '').toUpperCase() !== 'VIDEO') return;
            var rate = Number(v.playbackRate);
            if (!api.validSpeed(rate)) return;
            try {
              if (api.applyingSpeed) return;
              var desired = api.desiredSpeed();
              if (Math.abs(rate - desired) > 0.001 && api.captureSpeedAllowed()) {
                api.setTabSpeedFromUser(rate);
                return;
              }
              if (Math.abs(rate - desired) > 0.001) {
                // YouTube/WebView reset the rate (minimize/restore, new pipeline, etc.).
                api.applySpeedTo(v);
                setTimeout(function() {
                  try { api.applySpeedAll(); } catch (e) {}
                }, 60);
                setTimeout(function() {
                  try { api.applySpeedAll(); } catch (e) {}
                }, 450);
              } else {
                api.lastRate = rate;
              }
            } catch (e) {}
          };

          api.speedFromLabel = function(text) {
            var t = api.cleanText(text).toLowerCase().replace(/[✓✔√•]/g, ' ');
            t = api.cleanText(t);
            if (!t) return null;
            var m = /^([0-9]+([.,][0-9]+)?)\s*[x×]/.exec(t);
            if (m && m[0].length === t.length) {
              var v = parseFloat(m[1].replace(',', '.'));
              return api.validSpeed(v) ? v : null;
            }
            if (t === 'normal' || t === 'normal.' || t === 'স্বাভাবিক' ||
                t === 'সাধারণ' || t === 'सामान्य' || t === 'साधारण' ||
                t === 'normaal' || t === '通常' || t === '正常' || t === '标准') {
              return 1;
            }
            return null;
          };

          api.gestureCandidates = function(ev) {
            var out = [];
            function push(el) {
              if (!el || el.nodeType !== 1) return;
              if (out.indexOf(el) < 0) out.push(el);
            }
            try {
              var path = ev && ev.composedPath ? ev.composedPath() : null;
              if (path) {
                for (var i = 0; i < path.length && i < 12; i++) push(path[i]);
              }
            } catch (e) {}
            var cur = ev && ev.target;
            for (var j = 0; cur && j < 7; j++) {
              push(cur);
              var next = null;
              try { next = cur.parentElement; } catch (e) {}
              if (!next && cur.getRootNode) {
                try {
                  var root = cur.getRootNode();
                  if (root && root.host) next = root.host;
                } catch (e) {}
              }
              cur = next;
            }
            return out;
          };

          api.gestureTexts = function(ev) {
            var cands = api.gestureCandidates(ev);
            var texts = [];
            for (var i = 0; i < cands.length; i++) {
              var el = cands[i];
              var vals = [];
              try { vals.push(el.textContent); } catch (e) {}
              try { vals.push(el.getAttribute && el.getAttribute('aria-label')); } catch (e) {}
              try { vals.push(el.getAttribute && el.getAttribute('title')); } catch (e) {}
              try { vals.push(el.getAttribute && el.getAttribute('data-tooltip-text')); } catch (e) {}
              for (var k = 0; k < vals.length; k++) {
                var t = api.cleanText(vals[k]);
                if (t && t.length <= 120 && texts.indexOf(t) < 0) texts.push(t);
              }
            }
            texts.sort(function(a, b) { return a.length - b.length; });
            return texts;
          };

          api.gestureLabel = function(ev) {
            var texts = api.gestureTexts(ev);
            return texts.length ? texts[0] : '';
          };

          api.parseGestureSpeed = function(ev) {
            var texts = api.gestureTexts(ev);
            for (var i = 0; i < texts.length; i++) {
              var v = api.speedFromLabel(texts[i]);
              if (v !== null) return v;
            }
            return null;
          };

          api.isNonSpeedMenuLabel = function(text) {
            var t = api.cleanText(text).toLowerCase();
            if (!t) return false;
            if (/^[0-9]+\s*p\b/.test(t)) return true;
            var sm = /^([0-9]+([.,][0-9]+)?)\s*[x×]/.exec(t);
            if (sm && sm[0].length === t.length) return false;
            var words = [
              'playback speed', 'speed', 'quality', 'resolution', 'subtitles',
              'captions', 'autoplay', 'stable volume', 'annotations', 'ambient',
              'loop', 'mute', 'volume', 'settings', 'watch later', 'share',
              'গুণমান', 'রেজোলিউশন', 'সাবটাইটেল', 'ক্যাপশন', 'অটোপ্লে',
              'ভলিউম', 'সেটিংস', 'गुणवत्ता', 'रेज़ोल्यूशन', 'उपशीर्षक',
              'कैप्शन', 'ऑटोप्ले', 'सेटिंग'
            ];
            for (var i = 0; i < words.length; i++) {
              if (t.indexOf(words[i]) >= 0) return true;
            }
            return false;
          };

          api.isMenuTarget = function(ev) {
            try {
              var cands = api.gestureCandidates(ev);
              for (var i = 0; i < cands.length && i < 12; i++) {
                var el = cands[i];
                var tag = String(el.tagName || '').toLowerCase();
                var cls = '';
                try {
                  cls = typeof el.className === 'string'
                    ? el.className
                    : (el.getAttribute && el.getAttribute('class')) || '';
                } catch (e) {}
                var id = String(el.id || '').toLowerCase();
                var role = '';
                try {
                  role = String(el.getAttribute ? el.getAttribute('role') : '').toLowerCase();
                } catch (e) {}
                if (role === 'menuitem' || role === 'menuitemradio' ||
                    role === 'menuitemcheckbox' || role === 'option' ||
                    role === 'listbox') return true;
                if (tag === 'tp-yt-paper-item' || tag === 'tp-yt-paper-listbox' ||
                    tag === 'tp-yt-paper-dialog' || tag === 'ytm-menu' ||
                    tag === 'ytm-menu-item' || tag === 'ytm-list-item' ||
                    tag === 'ytm-bottom-sheet' || tag === 'ytm-bottom-sheet-renderer' ||
                    tag === 'yt-bottom-sheet' || tag === 'bottom-sheet-container') {
                  return true;
                }
                var lc = String(cls || '').toLowerCase();
                var all = tag + ' ' + id + ' ' + lc;
                if (all.indexOf('menuitem') >= 0 || all.indexOf('menu-item') >= 0 ||
                    all.indexOf('speed-item') >= 0 || all.indexOf('speed-menu') >= 0 ||
                    all.indexOf('settings-menu') >= 0 || all.indexOf('bottom-sheet') >= 0 ||
                    all.indexOf('action-sheet') >= 0 || all.indexOf('popup') >= 0 ||
                    all.indexOf('dialog') >= 0 || all.indexOf('action-menu') >= 0) {
                  return true;
                }
                if (id === 'menu' || id.indexOf('menu') >= 0 || id.indexOf('sheet') >= 0) {
                  return true;
                }
                if (lc) {
                  var tokens = lc.split(/\s+/);
                  for (var j = 0; j < tokens.length; j++) {
                    var tok = tokens[j];
                    if (tok === 'menu' || tok.indexOf('menu') >= 0 ||
                        tok.indexOf('sheet') >= 0) return true;
                  }
                }
                if (el.id === 'movie_player' || tag === 'video') break;
              }
            } catch (e) {}
            return false;
          };

          api.noteGesture = function(ev) {
            try {
              if (!api.enabled) return;
              var target = ev && ev.target;
              if (!target) return;
              api.lastPointerAt = Date.now();
              var menu = api.isMenuTarget(ev);
              if (ev.type !== 'click') {
                // pointerdown/touchstart/mousedown: arm only for likely menu/control items.
                if (menu) {
                  var lab = api.gestureLabel(ev);
                  if (!api.isNonSpeedMenuLabel(lab)) {
                    api.gestureKey = api.pageIdentity();
                    api.userSpeedUntil = Date.now() + 1600;
                  } else if (lab && !api.parseGestureSpeed(ev)) {
                    api.armSettingsEdit();
                  }
                } else {
                  api.setMenuIntent('');
                  if (api.detectControlIntent(ev)) api.armSettingsEdit();
                }
                return;
              }
              if (!menu) {
                api.setMenuIntent('');
                if (api.detectControlIntent(ev)) api.armSettingsEdit();
                return;
              }
              var parsed = api.parseGestureSpeed(ev);
              if (parsed !== null) {
                api.setMenuIntent('');
                api.setTabSpeedFromUser(parsed);
                return;
              }
              var label = api.gestureLabel(ev);
              var active = api.activeMenuIntent();
              var settingsIntent = active === 'captions' || active === 'autoplay' ||
                active === 'quality';
              if (!api.isNonSpeedMenuLabel(label) && !settingsIntent) {
                // Unknown/localized menu item: let an immediate rate change be captured as
                // tab speed, while also watching state changes for localized quality/captions/
                // autoplay options.
                api.gestureKey = api.pageIdentity();
                api.userSpeedUntil = Date.now() + 1400;
                api.armSettingsEdit();
                return;
              }
              api.userSpeedUntil = 0;
              api.gestureKey = '';
              var t = api.cleanText(label).toLowerCase();
              var intent = '';
              if (api.isQualityCategoryLabel(t)) intent = 'quality';
              else if (api.isCaptionLabel(t)) intent = 'captions';
              else if (api.isAutoplayLabel(t)) intent = 'autoplay';
              else if (api.isQualityChoiceLabel(t)) {
                api.setTabQualityUser();
                intent = 'quality';
              } else if (active === 'quality') {
                api.setTabQualityUser();
              }
              if (intent) api.setMenuIntent(intent);
              api.armSettingsEdit();
            } catch (e) {}
          };

          api.onKeyDown = function(ev) {
            try {
              var k = ev && ev.key;
              if (k === '<' || k === '>' || (ev.shiftKey && (k === ',' || k === '.'))) {
                api.gestureKey = api.pageIdentity();
                api.userSpeedUntil = Date.now() + 1300;
                return;
              }
              if (k === 'c' || k === 'C') {
                var target = ev && ev.target;
                var tag = String((target && target.tagName) || '').toLowerCase();
                if (tag === 'input' || tag === 'textarea' ||
                    (target && target.isContentEditable)) return;
                api.armSettingsEdit();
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

          api.isInsideOpenMenu = function(el) {
            try {
              if (!el || !el.closest) return false;
              return !!el.closest('.ytp-settings-menu, .ytp-popup, ytm-menu, ' +
                'ytm-bottom-sheet, ytm-bottom-sheet-renderer, bottom-sheet-container, ' +
                'tp-yt-paper-dialog, [role="menu"], [role="dialog"]');
            } catch (e) { return false; }
          };

          api.captionButton = function() {
            var selectors = [
              '.ytp-subtitles-button',
              'button.ytp-subtitles-button',
              'button[data-tooltip-target-id="ytp-subtitles-button"]',
              'ytm-closed-captioning-button button',
              '.ytmClosedCaptioningButtonButton',
              'ytm-closed-captioning-button',
              'yt-closed-captions-toggle-button button',
              'yt-closed-captions-toggle-button',
              '[class*="ClosedCaptioning"] button',
              '[class*="closed-captioning"] button'
            ];
            var first = null;
            for (var i = 0; i < selectors.length; i++) {
              try {
                var el = document.querySelector(selectors[i]);
                if (el) {
                  if (!first) first = el;
                  if (api.isElementVisible(el)) return el;
                }
              } catch (e) {}
            }
            if (first) return first;
            try {
              var all = document.querySelectorAll(
                'button, [role="button"], ytm-closed-captioning-button, ' +
                'yt-closed-captions-toggle-button'
              );
              for (var j = 0; j < all.length; j++) {
                var b = all[j];
                var label = api.cleanText(
                  (b.getAttribute('aria-label') || '') + ' ' +
                  (b.getAttribute('title') || '') + ' ' + (b.textContent || '')
                ).toLowerCase();
                if (!/(caption|subtitle|closed.?caption|\bcc\b|সাবটাইটেল|ক্যাপশন|उपशीर्षक|कैप्शन)/.test(label)) {
                  continue;
                }
                if (api.isInsideOpenMenu(b)) continue;
                return b;
              }
            } catch (e) {}
            return null;
          };

          api.captionButtonOn = function(btn) {
            if (!btn) return null;
            try {
              var nodes = [btn];
              var inner = btn.querySelectorAll
                ? btn.querySelectorAll('[aria-pressed],[aria-checked],[aria-selected]')
                : null;
              if (inner) {
                for (var i = 0; i < inner.length && i < 4; i++) nodes.push(inner[i]);
              }
              var attrs = ['aria-pressed', 'aria-checked', 'aria-selected', 'data-value'];
              for (var n = 0; n < nodes.length; n++) {
                var el = nodes[n];
                for (var a = 0; a < attrs.length; a++) {
                  var v = el.getAttribute ? el.getAttribute(attrs[a]) : null;
                  if (v === 'true') return true;
                  if (v === 'false') return false;
                }
                if (el.classList &&
                    (el.classList.contains('ytp-button-active') ||
                     el.classList.contains('ytp-subtitles-button-active'))) {
                  return true;
                }
              }
            } catch (e) {}
            return null;
          };

          api.validTrack = function(track) {
            if (!track) return false;
            if (typeof track === 'string') return track.length > 0;
            return !!(track.languageCode || track.vss_id || track.vssId ||
              track.name || track.languageName);
          };

          api.captionApiOn = function() {
            var p = api.player();
            if (!p || typeof p.getOption !== 'function') return null;
            try {
              var track = p.getOption('captions', 'track');
              if (!track) return false;
              if (typeof track === 'object') return api.validTrack(track);
              if (typeof track === 'string') return track.length > 0;
            } catch (e) {}
            return null;
          };

          api.captionTextTrackOn = function() {
            try {
              var v = api.primaryVideo();
              if (!v || !v.textTracks) return null;
              var found = false;
              for (var i = 0; i < v.textTracks.length; i++) {
                var tr = v.textTracks[i];
                if (!tr) continue;
                found = true;
                if (tr.mode === 'showing') return true;
              }
              return found ? false : null;
            } catch (e) { return null; }
          };

          api.captionsOn = function() {
            var apiOn = api.captionApiOn();
            if (apiOn === true) return true;
            var btn = api.captionButton();
            var btnOn = btn ? api.captionButtonOn(btn) : null;
            if (btnOn === true) return true;
            var ttOn = api.captionTextTrackOn();
            if (ttOn === true) return true;
            if (apiOn === false || btnOn === false || ttOn === false) return false;
            return null;
          };

          api.desiredCaptions = function() {
            if (api.tabCaptions === 'on' || api.tabCaptions === 'off') return api.tabCaptions;
            return String(api.defaults.captions || 'default');
          };

          api.desiredAutoplay = function() {
            if (api.tabAutoplay === 'on' || api.tabAutoplay === 'off') return api.tabAutoplay;
            return String(api.defaults.autoplay || 'default');
          };

          api.currentQuality = function() {
            var p = api.player();
            if (!p || typeof p.getPlaybackQuality !== 'function') return null;
            try {
              var q = p.getPlaybackQuality();
              return q ? String(q) : null;
            } catch (e) { return null; }
          };

          api.reportSetting = function(kind, value) {
            try {
              var b = window.__floatingYoutubeBridge;
              if (b && typeof b.setOverride === 'function') b.setOverride(kind, String(value));
            } catch (e) {}
          };

          api.setTabCaptionsFromUser = function(on) {
            if (typeof on !== 'boolean') return;
            var value = on ? 'on' : 'off';
            if (api.tabCaptions === value) return;
            api.tabCaptions = value;
            api.reportedCaptions = value;
            api.reportSetting('captions', value);
          };

          api.setTabAutoplayFromUser = function(on) {
            if (typeof on !== 'boolean') return;
            var value = on ? 'on' : 'off';
            if (api.tabAutoplay === value) return;
            api.tabAutoplay = value;
            api.reportedAutoplay = value;
            api.reportSetting('autoplay', value);
          };

          api.setTabQualityUser = function() {
            if (api.tabQualityUser) return;
            api.tabQualityUser = true;
            api.reportedQualityUser = true;
            api.reportSetting('quality', 'user');
          };

          api.isEditingSettings = function() {
            return api.userEditUntil > 0 && Date.now() <= api.userEditUntil;
          };

          api.candidateText = function(el) {
            var parts = [];
            try { parts.push(el.id); } catch (e) {}
            try {
              parts.push(typeof el.className === 'string'
                ? el.className : (el.getAttribute && el.getAttribute('class')));
            } catch (e) {}
            try { parts.push(el.getAttribute && el.getAttribute('aria-label')); } catch (e) {}
            try { parts.push(el.getAttribute && el.getAttribute('title')); } catch (e) {}
            try {
              var tc = api.cleanText(el.textContent);
              if (tc && tc.length <= 80) parts.push(tc);
            } catch (e) {}
            return api.cleanText(parts.join(' ')).toLowerCase();
          };

          api.isCaptionLabel = function(text) {
            return /(caption|subtitle|closed.?caption|\bcc\b|সাবটাইটেল|ক্যাপশন|उपशीर्षक|कैप्शन)/.test(text);
          };

          api.isAutoplayLabel = function(text) {
            return /(autonav|autoplay|auto.?play|অটোপ্লে|ऑटोप्ले)/.test(text);
          };

          api.isQualityCategoryLabel = function(text) {
            return /(quality|resolution|গুণমান|রেজোলিউশন|गुणवत्ता|रेज़ोल्यूशन)/.test(text);
          };

          api.isQualityChoiceLabel = function(text) {
            if (/^[0-9]+\s*p/.test(text)) return true;
            if (/^(auto|automatic)\b/.test(text)) return true;
            return false;
          };

          api.detectControlIntent = function(ev) {
            var cands = api.gestureCandidates(ev);
            var capBtn = api.captionButton();
            var autoBtn = api.autoplayButton();
            for (var i = 0; i < cands.length && i < 12; i++) {
              var el = cands[i];
              if (capBtn && (el === capBtn || (capBtn.contains && capBtn.contains(el)) ||
                  (el.contains && el.contains(capBtn)))) return 'captions';
              if (autoBtn && (el === autoBtn || (autoBtn.contains && autoBtn.contains(el)) ||
                  (el.contains && el.contains(autoBtn)))) return 'autoplay';
              var txt = api.candidateText(el);
              if (api.isCaptionLabel(txt)) return 'captions';
              if (api.isAutoplayLabel(txt)) return 'autoplay';
            }
            return '';
          };

          api.setMenuIntent = function(kind) {
            api.menuIntent = kind || '';
            api.menuIntentUntil = kind ? Date.now() + 15000 : 0;
          };

          api.activeMenuIntent = function() {
            if (!api.menuIntent || Date.now() > api.menuIntentUntil) return '';
            return api.menuIntent;
          };

          api.takeSettingSnapshot = function() {
            api.editSnap = {
              captions: api.captionsOn(),
              autoplay: api.autoplayOn(),
              quality: api.currentQuality()
            };
            api.editSnapAt = Date.now();
          };

          api.captureUserSettings = function() {
            if (!api.enabled || api.isAd()) return;
            if (!api.editSnap) return;
            var snap = api.editSnap;
            var cap = api.captionsOn();
            if ((cap === true || cap === false) && snap.captions !== cap) {
              if (!(snap.captions === null && cap === false)) {
                api.setTabCaptionsFromUser(cap);
              }
            }
            var auto = api.autoplayOn();
            if ((auto === true || auto === false) && snap.autoplay !== auto) {
              if (!(snap.autoplay === null && auto === false)) {
                api.setTabAutoplayFromUser(auto);
              }
            }
            var q = api.currentQuality();
            if (q && snap.quality && q !== snap.quality) {
              api.setTabQualityUser();
            }
            snap.captions = (cap === true || cap === false) ? cap : snap.captions;
            snap.autoplay = (auto === true || auto === false) ? auto : snap.autoplay;
            snap.quality = q || snap.quality;
          };

          api.armSettingsEdit = function() {
            var now = Date.now();
            if (!api.editSnap || now - api.editSnapAt > 250) api.takeSettingSnapshot();
            api.userEditUntil = now + 2800;
            api.settingsWindowUntil = Math.max(api.settingsWindowUntil || 0, now + 6000);
            var delays = [0, 150, 400, 800, 1500, 2400, 3200];
            for (var i = 0; i < delays.length; i++) {
              (function(d) {
                setTimeout(function() {
                  try { api.captureUserSettings(); } catch (e) {}
                }, d);
              })(delays[i]);
            }
          };

          api.applyCaptions = function() {
            var want = api.desiredCaptions();
            if (want === 'default') return true;
            var wantOn = want === 'on';
            var current = api.captionsOn();
            if (current === wantOn) return true;
            var now = Date.now();
            if (now - api.lastCaptionActionAt < 1200) return false;
            var p = api.player();
            var btn = api.captionButton();
            var acted = false;
            if (wantOn) {
              var bOn = btn ? api.captionButtonOn(btn) : null;
              if (btn && bOn !== true) {
                try { btn.click(); acted = true; } catch (e) {}
              }
              if (api.captionApiOn() !== true) {
                if (p && typeof p.setOption === 'function') {
                  try {
                    if (typeof p.loadModule === 'function') p.loadModule('captions');
                  } catch (e) {}
                  try {
                    var track = null;
                    if (typeof p.getOption === 'function') {
                      track = p.getOption('captions', 'track');
                      if (!api.validTrack(track)) {
                        track = null;
                        var list = p.getOption('captions', 'tracklist');
                        if (list && list.length) {
                          for (var i = 0; i < list.length; i++) {
                            if (api.validTrack(list[i])) {
                              if (!track || list[i].is_default || list[i].isDefault) {
                                track = list[i];
                              }
                              if (list[i].is_default || list[i].isDefault) break;
                            }
                          }
                        }
                      }
                    }
                    if (api.validTrack(track)) {
                      p.setOption('captions', 'track', track);
                      acted = true;
                    }
                  } catch (e) {}
                }
              }
            } else {
              var bOn2 = btn ? api.captionButtonOn(btn) : null;
              if (btn && bOn2 !== false) {
                try { btn.click(); acted = true; } catch (e) {}
              }
              if (p) {
                try {
                  if (typeof p.setOption === 'function') {
                    p.setOption('captions', 'track', {});
                    acted = true;
                  }
                } catch (e) {}
                try {
                  if (typeof p.unloadModule === 'function') p.unloadModule('captions');
                } catch (e) {}
              }
            }
            if (acted) api.lastCaptionActionAt = Date.now();
            return api.captionsOn() === wantOn;
          };

          api.autoplayButton = function() {
            var selectors = [
              '.ytp-autonav-toggle-button',
              '.ytp-autonav-toggle',
              'button[data-tooltip-target-id="ytp-autonav-toggle-button"]',
              'button.ytm-autonav-toggle-button-container',
              '.ytm-autonav-toggle-button-container',
              '[class*="autonav-toggle"]'
            ];
            var first = null;
            for (var i = 0; i < selectors.length; i++) {
              try {
                var el = document.querySelector(selectors[i]);
                if (el) {
                  if (!first) first = el;
                  if (api.isElementVisible(el)) return el;
                }
                var list = document.querySelectorAll(selectors[i]);
                for (var k = 0; k < list.length; k++) {
                  var item = list[k];
                  if (!item) continue;
                  if (!first) first = item;
                  if (api.isElementVisible(item)) return item;
                }
              } catch (e) {}
            }
            return first;
          };

          api.autoplayButtonOn = function(btn) {
            if (!btn) return null;
            try {
              var attrs = ['aria-checked', 'aria-pressed', 'aria-selected', 'data-value'];
              var nodes = [btn];
              try {
                var inner = btn.querySelectorAll
                  ? btn.querySelectorAll('[aria-checked],[aria-pressed],[aria-selected]')
                  : null;
                if (inner) {
                  for (var i = 0; i < inner.length && i < 4; i++) nodes.push(inner[i]);
                }
              } catch (e) {}
              for (var n = 0; n < nodes.length; n++) {
                var el = nodes[n];
                for (var a = 0; a < attrs.length; a++) {
                  var v = el.getAttribute ? el.getAttribute(attrs[a]) : null;
                  if (v === 'true') return true;
                  if (v === 'false') return false;
                }
                if (el.classList &&
                    el.classList.contains('ytp-autonav-toggle-button-checked')) return true;
              }
              if (btn.querySelector) {
                var inner2 = btn.querySelector(
                  '.ytp-autonav-toggle-button-checked,[aria-checked="true"],[aria-pressed="true"]'
                );
                if (inner2) return true;
                var off = btn.querySelector(
                  '[aria-checked="false"],[aria-pressed="false"]'
                );
                if (off) return false;
              }
            } catch (e) {}
            return null;
          };

          api.autoplayApiOn = function() {
            var p = api.player();
            if (!p) return null;
            try {
              if (typeof p.getAutonav === 'function') {
                var v = p.getAutonav();
                if (typeof v === 'boolean') return v;
              }
              if (typeof p.getAutonavState === 'function') {
                var s = Number(p.getAutonavState());
                if (s === 1) return false;
                if (s === 2) return true;
              }
            } catch (e) {}
            return null;
          };

          api.autoplayOn = function() {
            var btn = api.autoplayButton();
            var b = btn ? api.autoplayButtonOn(btn) : null;
            if (b !== null) return b;
            return api.autoplayApiOn();
          };

          api.applyAutoplay = function() {
            var want = api.desiredAutoplay();
            if (want === 'default') return true;
            var wantOn = want === 'on';
            var current = api.autoplayOn();
            if (current === wantOn) return true;
            var now = Date.now();
            if (now - api.lastAutoplayActionAt < 1200) return false;
            var p = api.player();
            var btn = api.autoplayButton();
            var acted = false;
            var bOn = btn ? api.autoplayButtonOn(btn) : null;
            if (btn && bOn !== wantOn) {
              try { btn.click(); acted = true; } catch (e) {}
            }
            if (api.autoplayOn() !== wantOn) {
              try {
                if (p && typeof p.setAutonav === 'function') {
                  p.setAutonav(wantOn);
                  acted = true;
                } else if (p && typeof p.setAutonavState === 'function') {
                  p.setAutonavState(wantOn ? 2 : 1);
                  acted = true;
                } else if (p && typeof p.setAutoplay === 'function') {
                  p.setAutoplay(wantOn);
                  acted = true;
                }
              } catch (e) {}
            }
            if (acted) api.lastAutoplayActionAt = Date.now();
            return api.autoplayOn() === wantOn;
          };

          api.applyPlayerSettingsOnce = function(tok) {
            if (tok !== api.settingsToken) return;
            if (!api.enabled || api.isAd()) return;
            api.hookPlayer();
            var key = api.videoKey() + '|' + (location.href || '');
            if (key !== api.settingsKey) {
              api.settingsKey = key;
              api.qualityDone = '';
            }
            var editing = api.isEditingSettings();
            if (!api.tabQualityUser && !editing) {
              var qKey = key + '|' + api.defaults.quality;
              if (api.qualityDone !== qKey) {
                if (api.applyQuality()) api.qualityDone = qKey;
              }
            }
            if (!editing) {
              // Keep checking captions/autoplay during the first seconds: YouTube
              // re-initialises its toggles after navigation and can undo one early change.
              api.applyCaptions();
              api.applyAutoplay();
            }
          };

          api.scheduleSettings = function(delays) {
            for (var i = 0; i < api.settingsTimers.length; i++) {
              try { clearTimeout(api.settingsTimers[i]); } catch (e) {}
            }
            api.settingsTimers = [];
            var token = ++api.settingsToken;
            if (!delays) delays = [200, 700, 1500, 2800, 4500, 6500, 8500];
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
            var key = api.pageIdentity();
            if (key === api.pageKey) return;
            api.pageKey = key;
            api.settingsKey = '';
            api.qualityDone = '';
            api.settingsWindowUntil = Date.now() + 12000;
            api.applySpeedAll();
            api.speedBurst();
            api.scheduleSettings();
          };

          api.applyAll = function(force) {
            if (!api.enabled) return;
            api.hookPlayer();
            api.applySpeedAll();
            api.speedBurst();
            if (force) {
              api.qualityDone = '';
              api.lastCaptionActionAt = 0;
              api.lastAutoplayActionAt = 0;
            }
            api.settingsKey = '';
            api.pageKey = api.pageIdentity();
            api.settingsWindowUntil = Date.now() + 12000;
            api.scheduleSettings(force ? [150, 600, 1400, 2600, 4200, 6200, 8500] : null);
            api.applyPlayerSettingsOnce(api.settingsToken);
          };

          api.applyConfig = function(cfg) {
            if (!cfg) return false;
            if (cfg.enabled === false) {
              api.enabled = false;
              api.settingsToken++;
              return false;
            }
            api.enabled = true;
            var ns = Number(cfg.speed);
            api.defaults = {
              speed: api.validSpeed(ns) ? ns : 1,
              quality: String(cfg.quality || 'auto'),
              captions: String(cfg.captions || 'default'),
              autoplay: String(cfg.autoplay || 'default')
            };
            // A null tabSpeed from a stale Kotlin snapshot must not erase a speed the user just
            // picked in this document (the bridge post may still be in flight). New documents
            // start with tabSpeed = null anyway, so preserving an existing choice is safe.
            if (typeof cfg.tabSpeed === 'number' && api.validSpeed(cfg.tabSpeed)) {
              api.tabSpeed = cfg.tabSpeed;
              api.reportedTabSpeed = cfg.tabSpeed;
            }
            if (cfg.tabQualityUser === true) {
              api.tabQualityUser = true;
              api.reportedQualityUser = true;
            }
            if (cfg.tabCaptions === 'on' || cfg.tabCaptions === 'off') {
              api.tabCaptions = cfg.tabCaptions;
              api.reportedCaptions = cfg.tabCaptions;
            }
            if (cfg.tabAutoplay === 'on' || cfg.tabAutoplay === 'off') {
              api.tabAutoplay = cfg.tabAutoplay;
              api.reportedAutoplay = cfg.tabAutoplay;
            }
            api.configured = true;
            return true;
          };

          api.configure = function(cfg) {
            if (!api.applyConfig(cfg)) return;
            api.applyAll(true);
          };

          api.reapply = function(cfg) {
            if (cfg) api.applyConfig(cfg);
            if (!api.enabled) return;
            api.hookPlayer();
            api.onPageMaybeChanged();
            api.applySpeedAll();
            api.speedBurst();
            api.settingsWindowUntil = Math.max(api.settingsWindowUntil || 0, Date.now() + 6000);
            api.scheduleSettings([150, 700, 1600, 3000]);
            api.applyPlayerSettingsOnce(api.settingsToken);
          };

          api.onPlayerUpdated = function() {
            try {
              if (!api.enabled) return;
              var now = Date.now();
              if (now > api.settingsWindowUntil) return;
              if (now - api.lastSettingsKick < 300) return;
              api.lastSettingsKick = now;
              api.applyPlayerSettingsOnce(api.settingsToken);
            } catch (e) {}
          };

          api.poll = function() {
            try {
              if (!api.enabled) return;
              api.hookPlayer();
              api.onPageMaybeChanged();
              var now = Date.now();
              if (api.userSpeedUntil > 0 && now > api.userSpeedUntil) {
                api.userSpeedUntil = 0;
                api.gestureKey = '';
              }
              if (!api.isUserGestureActive()) {
                var desired = api.desiredSpeed();
                var p = api.player();
                var v = api.primaryVideo();
                if (v && Math.abs((v.playbackRate || 1) - desired) > 0.001) {
                  api.applySpeedTo(v);
                }
                if (p && typeof p.getPlaybackRate === 'function') {
                  var pr = null;
                  try { pr = Number(p.getPlaybackRate()); } catch (e) {}
                  if (isFinite(pr) && api.validSpeed(pr) &&
                      Math.abs(pr - desired) > 0.001) {
                    api.applySpeedTo(v);
                  }
                }
              }
              if (now <= api.settingsWindowUntil &&
                  now - api.lastSettingsKick >= 1200) {
                api.lastSettingsKick = now;
                api.applyPlayerSettingsOnce(api.settingsToken);
              }
            } catch (e) {}
          };

          api.install = function() {
            if (api.installed) return;
            api.installed = true;
            try { document.addEventListener('ratechange', api.onRateChange, true); } catch (e) {}
            try { document.addEventListener('click', api.noteGesture, true); } catch (e) {}
            try { document.addEventListener('pointerdown', api.noteGesture, true); } catch (e) {}
            try { document.addEventListener('touchstart', api.noteGesture, true); } catch (e) {}
            try { document.addEventListener('mousedown', api.noteGesture, true); } catch (e) {}
            try { window.addEventListener('keydown', api.onKeyDown, true); } catch (e) {}
            try { document.addEventListener('yt-player-updated', api.onPlayerUpdated, true); } catch (e) {}
            try { window.addEventListener('yt-player-updated', api.onPlayerUpdated, true); } catch (e) {}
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
                    api.onPlayerUpdated();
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
              window.addEventListener('focus', function() {
                api.applySpeedAll();
              }, true);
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
              document.addEventListener('yt-navigate-finish', function() {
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

    private fun configJson(
        defaults: SettingsStore.YoutubeDefaults,
        tabSpeed: Float?,
        tabQualityUser: Boolean,
        tabCaptions: String?,
        tabAutoplay: String?
    ): String {
        return JSONObject()
            .put("enabled", true)
            .put("speed", defaults.speed.toDouble())
            .put("quality", defaults.quality)
            .put("captions", defaults.captions)
            .put("autoplay", defaults.autoplay)
            .put("tabSpeed", tabSpeed?.toDouble() ?: JSONObject.NULL)
            .put("tabQualityUser", tabQualityUser)
            .put("tabCaptions", tabCaptions ?: JSONObject.NULL)
            .put("tabAutoplay", tabAutoplay ?: JSONObject.NULL)
            .toString()
    }

    fun configure(
        wv: WebView,
        defaults: SettingsStore.YoutubeDefaults,
        tabSpeed: Float?,
        tabQualityUser: Boolean = false,
        tabCaptions: String? = null,
        tabAutoplay: String? = null
    ) {
        try {
            val json = configJson(defaults, tabSpeed, tabQualityUser, tabCaptions, tabAutoplay)
            val fast = "(function(){try{var a=window.__floatingYoutubeSettings;" +
                "if(!a)return 0;a.configure($json);return 1;}catch(e){return 0;}})()"
            wv.evaluateJavascript(fast) { result ->
                if (result?.toDoubleOrNull() != 1.0) injectAndConfigure(wv, json)
            }
        } catch (t: Throwable) {
            CrashLogger.log(wv.context, "YoutubeSettings.configure", t)
        }
    }

    fun reapply(
        wv: WebView,
        defaults: SettingsStore.YoutubeDefaults,
        tabSpeed: Float?,
        tabQualityUser: Boolean = false,
        tabCaptions: String? = null,
        tabAutoplay: String? = null
    ) {
        try {
            val json = configJson(defaults, tabSpeed, tabQualityUser, tabCaptions, tabAutoplay)
            val fast = "(function(){try{var a=window.__floatingYoutubeSettings;" +
                "if(!a)return 0;a.reapply($json);return 1;}catch(e){return 0;}})()"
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
