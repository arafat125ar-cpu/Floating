package com.arafat125ar.floating

import android.content.pm.ApplicationInfo
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * Shrinks ONLY the fullscreen control/caption overlays, never the video and never the fullscreen
 * root. The target overlay is discovered from the live DOM (largest visible <video>, then visible
 * positioned overlay containers that do not contain that video), so no site-specific selector is
 * hardcoded and mini-player/player-container elements are explicitly rejected.
 *
 * The app's Exit fullscreen + minimize group lives outside the WebView and stays unscaled.
 */
object FullscreenScale {
    private const val API_BODY = """
        var api = window.__floatingFullscreenScale;
        if (!api) {
          api = {};
          api.percent = 100;
          api.active = false;
          api.targets = [];
          api.timers = [];
          api.observer = null;
          api.mutTimer = null;
          api.session = 0;
          api.hadDomFullscreen = false;
          api.calls = [];
          api.apiFlags = {};
          api.reportCount = 0;

          api.emit = function(line) {
            try {
              var b = window.__floatingDiagLog;
              if (b && b.event) b.event('[fs] ' + line);
            } catch (e) {}
          };

          api.isTop = function() {
            try { return window.top === window; } catch (e) { return false; }
          };

          api.desc = function(el) {
            try {
              if (!el) return 'null';
              var tag = el.tagName ? String(el.tagName).toLowerCase() : '?';
              var id = el.id ? '#' + String(el.id).slice(0, 40) : '';
              var cls = '';
              if (typeof el.className === 'string') cls = el.className;
              else if (el.getAttribute) cls = el.getAttribute('class') || '';
              cls = String(cls).replace(/\s+/g, ' ').trim().slice(0, 100);
              return tag + id + (cls ? '.' + cls.split(' ').join('.') : '');
            } catch (e) { return '?'; }
          };

          api.rect = function(el) {
            try {
              var r = el.getBoundingClientRect();
              return Math.round(r.width) + 'x' + Math.round(r.height) +
                '@' + Math.round(r.left) + ',' + Math.round(r.top);
            } catch (e) { return '?'; }
          };

          api.chain = function(el, maxDepth) {
            try {
              var parts = [];
              var p = el ? el.parentElement : null;
              for (var i = 0; p && i < maxDepth; i++, p = p.parentElement) {
                parts.push(api.desc(p));
              }
              return parts.join(' <- ');
            } catch (e) { return '?'; }
          };

          api.patchFs = function() {
            try {
              var names = [
                'requestFullscreen', 'webkitRequestFullscreen',
                'mozRequestFullscreen', 'msRequestFullscreen',
                'webkitRequestFullScreen', 'mozRequestFullScreen', 'msRequestFullScreen'
              ];
              var proto = window.Element && Element.prototype;
              if (proto) {
                for (var i = 0; i < names.length; i++) {
                  var nm = names[i];
                  var orig = proto[nm];
                  if (typeof orig !== 'function' || orig.__floatingFsWrapped) continue;
                  (function(name, fn) {
                    var wrapped = function() {
                      try {
                        api.calls.push({
                          m: name,
                          desc: api.desc(this),
                          rect: api.rect(this),
                          at: Date.now()
                        });
                        if (api.calls.length > 20) api.calls.shift();
                        api.apiFlags[name] = true;
                      } catch (e) {}
                      return fn.apply(this, arguments);
                    };
                    try {
                      wrapped.__floatingFsWrapped = true;
                      proto[name] = wrapped;
                    } catch (e) {}
                  })(nm, orig);
                }
              }
              var vproto = window.HTMLVideoElement && HTMLVideoElement.prototype;
              if (vproto && typeof vproto.webkitEnterFullscreen === 'function' &&
                  !vproto.webkitEnterFullscreen.__floatingFsWrapped) {
                var vorig = vproto.webkitEnterFullscreen;
                var vwrap = function() {
                  try {
                    api.calls.push({
                      m: 'webkitEnterFullscreen',
                      desc: api.desc(this),
                      rect: api.rect(this),
                      at: Date.now()
                    });
                    if (api.calls.length > 20) api.calls.shift();
                    api.apiFlags.webkitEnterFullscreen = true;
                  } catch (e) {}
                  return vorig.apply(this, arguments);
                };
                try {
                  vwrap.__floatingFsWrapped = true;
                  vproto.webkitEnterFullscreen = vwrap;
                } catch (e) {}
              }
            } catch (e) {}
          };
          api.patchFs();

          api.src = function() {
            var fe = null;
            var wfe = null;
            try { fe = document.fullscreenElement || null; } catch (e) {}
            try { wfe = document.webkitFullscreenElement || null; } catch (e) {}
            var el = fe || wfe || null;
            var source = fe ? 'fullscreenElement' :
              (wfe ? 'webkitFullscreenElement' : 'null(page-resize/css mode)');
            return { fe: fe, wfe: wfe, el: el, source: source };
          };

          api.visArea = function(r) {
            try {
              var vw = window.innerWidth || 0;
              var vh = window.innerHeight || 0;
              var x = Math.max(0, Math.min(r.right, vw) - Math.max(r.left, 0));
              var y = Math.max(0, Math.min(r.bottom, vh) - Math.max(r.top, 0));
              return Math.max(0, x) * Math.max(0, y);
            } catch (e) { return 0; }
          };

          api.videos = function() {
            var out = [];
            try {
              var list = document.querySelectorAll('video');
              for (var i = 0; i < list.length && i < 20; i++) {
                var v = list[i];
                var r = v.getBoundingClientRect();
                out.push({
                  el: v,
                  idx: i,
                  desc: api.desc(v),
                  rect: api.rect(v),
                  paused: !!v.paused,
                  ready: v.readyState,
                  area: api.visArea(r),
                  chain: api.chain(v, 4)
                });
              }
            } catch (e) {}
            return out;
          };

          api.bestVideo = function(list) {
            var best = null;
            for (var i = 0; i < list.length; i++) {
              if (!best || list[i].area > best.area) best = list[i];
            }
            if (best && best.area <= 0) return null;
            return best;
          };

          api.sem = function(el) {
            try {
              var id = el.id || '';
              var cls = typeof el.className === 'string' ? el.className : '';
              return String(id + ' ' + cls).toLowerCase();
            } catch (e) { return ''; }
          };

          api.isForbidden = function(el) {
            if (!el || el.nodeType !== 1) return true;
            var tag = el.tagName.toLowerCase();
            if (tag === 'video' || tag === 'html' || tag === 'body' || tag === 'head' ||
                tag === 'script' || tag === 'style' || tag === 'link' || tag === 'meta') return true;
            var s = api.sem(el);
            // Never target the normal/mini player containers.
            if (s.indexOf('player-container') >= 0 || s.indexOf('sticky-player') >= 0 ||
                s.indexOf('miniplayer') >= 0 || s.indexOf('mini-player') >= 0) return true;
            return false;
          };

          api.visible = function(el) {
            try {
              if (!el || el.nodeType !== 1) return false;
              var r = el.getBoundingClientRect();
              if (r.width < 2 || r.height < 2) return false;
              var cs = window.getComputedStyle(el);
              if (!cs || cs.display === 'none' || cs.visibility === 'hidden' ||
                  Number(cs.opacity) === 0) return false;
              var vw = window.innerWidth || 0;
              var vh = window.innerHeight || 0;
              if (r.right <= 0 || r.bottom <= 0 || r.left >= vw || r.top >= vh) return false;
              return true;
            } catch (e) { return false; }
          };

          api.countControls = function(el) {
            try {
              var list = el.querySelectorAll(
                'button,[role="button"],input,select,[role="slider"],[role="progressbar"],[role="menuitem"]'
              );
              var n = 0;
              for (var i = 0; i < list.length && n < 30; i++) {
                if (api.visible(list[i])) n++;
              }
              return n;
            } catch (e) { return 0; }
          };

          api.capHint = function(el) {
            try { return /caption|subtitle|subscreen/i.test(api.sem(el)); } catch (e) { return false; }
          };

          api.sampleBtn = function(el) {
            try {
              var list = el.querySelectorAll(
                'button,[role="button"],input,[role="slider"],[role="progressbar"]'
              );
              for (var i = 0; i < list.length; i++) {
                if (api.visible(list[i])) return list[i];
              }
            } catch (e) {}
            return null;
          };

          api.scanRoots = function(vid) {
            var roots = [];
            try {
              var fe = api.src().el;
              if (fe && fe !== document.body && fe !== document.documentElement) roots.push(fe);
              var p = vid ? vid.parentElement : null;
              for (var d = 0; p && d < 7 && p !== document.body &&
                   p !== document.documentElement; d++, p = p.parentElement) {
                if (roots.indexOf(p) < 0) roots.push(p);
              }
            } catch (e) {}
            return roots;
          };

          api.overlayCandidates = function(vid) {
            var out = [];
            try {
              var vR = vid.getBoundingClientRect();
              var vw = window.innerWidth || 0;
              var vh = window.innerHeight || 0;
              var seen = [];
              var roots = api.scanRoots(vid);
              for (var ri = 0; ri < roots.length; ri++) {
                if (seen.length > 4000) break;
                var all = roots[ri].querySelectorAll('*');
                var lim = Math.min(all.length, 4000);
                for (var k = 0; k < lim; k++) {
                  if (seen.length > 4000) break;
                  var el = all[k];
                  if (seen.indexOf(el) >= 0) continue;
                  seen.push(el);
                  if (api.isForbidden(el) || el === vid || el.contains(vid)) continue;
                  if (!api.visible(el)) continue;
                  var r = el.getBoundingClientRect();
                  if (r.height > vh * 1.05 || r.width > vw * 1.5) continue;
                  var ox = Math.min(r.right, vR.right) - Math.max(r.left, vR.left);
                  var oy = Math.min(r.bottom, vR.bottom) - Math.max(r.top, vR.top);
                  if (ox <= 0) continue;
                  if (oy <= 0 && !(r.top >= vR.top - 12 && r.top <= vR.bottom + 48)) continue;
                  var ctrl = api.countControls(el);
                  var cap = api.capHint(el);
                  if (ctrl === 0 && !cap) continue;
                  var cs = window.getComputedStyle(el);
                  out.push({
                    el: el,
                    desc: api.desc(el),
                    rect: api.rect(el),
                    pos: cs.position,
                    ctrl: ctrl,
                    cap: cap,
                    depth: el.children.length,
                    area: r.width * r.height
                  });
                  if (out.length >= 40) { ri = roots.length; break; }
                }
              }
            } catch (e) {}
            return out;
          };

          api.findTargets = function(vid) {
            var selected = [];
            try {
              var vR = vid.getBoundingClientRect();
              var vw = window.innerWidth || 0;
              var vh = window.innerHeight || 0;
              var seen = [];
              var roots = api.scanRoots(vid);
              for (var ri = 0; ri < roots.length; ri++) {
                if (seen.length > 4000) break;
                var all = roots[ri].querySelectorAll('*');
                var lim = Math.min(all.length, 4000);
                for (var k = 0; k < lim; k++) {
                  if (seen.length > 4000) break;
                  var el = all[k];
                  if (seen.indexOf(el) >= 0) continue;
                  seen.push(el);
                  if (api.isForbidden(el) || el === vid || el.contains(vid)) continue;
                  if (!api.visible(el)) continue;
                  var r = el.getBoundingClientRect();
                  if (r.width > vw * 1.5 || r.height > vh * 1.5) continue;
                  var ox = Math.min(r.right, vR.right) - Math.max(r.left, vR.left);
                  if (ox <= 0) continue;
                  var oy = Math.min(r.bottom, vR.bottom) - Math.max(r.top, vR.top);
                  if (oy <= 0 && !(r.top >= vR.top - 12 && r.top <= vR.bottom + 48)) continue;
                  var cs = window.getComputedStyle(el);
                  var pos = cs.position;
                  if (pos !== 'absolute' && pos !== 'fixed' && pos !== 'sticky' &&
                      pos !== 'relative') continue;
                  var cap = api.capHint(el);
                  var ctrl = api.countControls(el);
                  var txt = cap ? String(el.textContent || '').trim().length : 0;
                  if (cap && ctrl === 0 && txt === 0) continue;
                  if (!cap && ctrl === 0) continue;
                  if (r.height > (cap ? vh * 1.05 : vh * 0.45)) continue;
                  var contained = false;
                  for (var a = 0; a < selected.length; a++) {
                    if (selected[a].el.contains(el)) { contained = true; break; }
                  }
                  if (contained) continue;
                  for (var b = selected.length - 1; b >= 0; b--) {
                    if (el.contains(selected[b].el)) selected.splice(b, 1);
                  }
                  selected.push({
                    el: el,
                    kind: cap ? 'caption' : 'control',
                    controls: ctrl,
                    cap: cap
                  });
                }
              }
            } catch (e) {}
            return selected;
          };

          api.originFor = function(el, vid, kind) {
            try {
              if (kind === 'caption') return 'center bottom';
              var r = el.getBoundingClientRect();
              var v = vid.getBoundingClientRect();
              var cy = (r.top + r.bottom) / 2;
              var vy = v.top + v.height / 2;
              if (cy >= vy) return 'center bottom';
              return 'center top';
            } catch (e) { return 'center center'; }
          };

          api.candidateRoot = function(vid) {
            try {
              if (!vid) return null;
              var vw = window.innerWidth || 0;
              var vh = window.innerHeight || 0;
              var best = vid;
              var p = vid.parentElement;
              for (var d = 0; p && d < 8; d++, p = p.parentElement) {
                if (p === document.body || p === document.documentElement) break;
                var pr = p.getBoundingClientRect();
                if (pr.width >= vw * 0.9 && pr.height >= vh * 0.85 &&
                    pr.width <= vw * 1.2 && pr.height <= vh * 1.2) best = p;
              }
              return best;
            } catch (e) { return null; }
          };

          api.resetTarget = function(t, reason) {
            if (!t || !t.el) return;
            try {
              var el = t.el;
              var saved = el.__floatingFsCtrlSaved || null;
              if (saved) {
                if (saved.transform) {
                  el.style.setProperty('transform', saved.transform, saved.transformPriority);
                } else {
                  el.style.removeProperty('transform');
                }
                if (saved.origin) {
                  el.style.setProperty('transform-origin', saved.origin, saved.originPriority);
                } else {
                  el.style.removeProperty('transform-origin');
                }
                try { delete el.__floatingFsCtrlSaved; } catch (e1) {}
              }
              el.removeAttribute('data-floating-fs-ctrl-scale');
              api.emit('clearTarget ' + api.desc(el) + ' rect=' + api.rect(el) +
                ' reason=' + reason);
            } catch (e) {}
          };

          api.resetAllTargets = function(reason, log) {
            for (var i = 0; i < api.targets.length; i++) {
              api.resetTarget(api.targets[i], reason);
            }
            api.targets = [];
          };

          api.saveTarget = function(el) {
            if (!el || el.__floatingFsCtrlSaved) return;
            try {
              el.__floatingFsCtrlSaved = {
                transform: el.style.getPropertyValue('transform'),
                transformPriority: el.style.getPropertyPriority('transform'),
                origin: el.style.getPropertyValue('transform-origin'),
                originPriority: el.style.getPropertyPriority('transform-origin')
              };
            } catch (e) {}
          };

          api.applyTarget = function(spec, pct, vid, log) {
            var el = spec.el;
            var s = Math.max(0.6, Math.min(1, Number(pct) / 100));
            if (!isFinite(s)) s = 1;
            var origin = api.originFor(el, vid, spec.kind);
            var beforeV = api.rect(vid);
            var beforeT = api.rect(el);
            var btn = log ? api.sampleBtn(el) : null;
            var beforeBtn = btn ? { el: btn, desc: api.desc(btn), rect: api.rect(btn) } : null;
            api.saveTarget(el);
            try {
              el.style.setProperty('transform', 'scale(' + String(s) + ')', 'important');
              el.style.setProperty('transform-origin', origin, 'important');
              el.setAttribute('data-floating-fs-ctrl-scale', String(pct));
            } catch (e) {}
            var afterV = api.rect(vid);
            var afterT = api.rect(el);
            if (log) {
              var afterBtn = btn ? { desc: api.desc(btn), rect: api.rect(btn) } : null;
              api.emit('target selector=' + api.desc(el) + ' kind=' + spec.kind +
                ' pct=' + pct + ' origin=' + origin +
                ' before=' + beforeT + ' after=' + afterT);
              if (beforeBtn && afterBtn) {
                var ratio = '?';
                try {
                  var bw = btn.getBoundingClientRect;
                  var br = beforeBtn.rect.split('x');
                  var ratioW = afterBtn.rect.split('x')[0];
                  var w0 = parseFloat(beforeBtn.rect.split('x')[0]);
                  var w1 = parseFloat(afterBtn.rect.split('x')[0]);
                  if (w0 > 0) ratio = (w1 / w0).toFixed(2);
                } catch (e2) {}
                api.emit('sampleButton target=' + api.desc(el) + ' btn=' + beforeBtn.desc +
                  ' before=' + beforeBtn.rect + ' after=' + afterBtn.rect + ' ratio=' + ratio);
              } else {
                api.emit('sampleButton target=' + api.desc(el) + ' btn=null');
              }
              api.emit('videoGuard before=' + beforeV + ' after=' + afterV +
                ' same=' + (beforeV === afterV ? 'yes' : 'no'));
            }
            return { el: el, kind: spec.kind, origin: origin, pct: pct };
          };

          api.applyTargets = function(vid, specs, pct, reason, log) {
            var next = [];
            var changed = false;
            for (var i = 0; i < specs.length; i++) {
              var spec = specs[i];
              var old = null;
              for (var j = 0; j < api.targets.length; j++) {
                if (api.targets[j].el === spec.el) { old = api.targets[j]; break; }
              }
              var origin = api.originFor(spec.el, vid, spec.kind);
              if (old && old.pct === pct && old.origin === origin &&
                  old.kind === spec.kind) {
                next.push(old);
                continue;
              }
              changed = true;
              var isNew = !old;
              var applied = api.applyTarget(spec, pct, vid, log || isNew);
              next.push(applied);
            }
            for (var k = 0; k < api.targets.length; k++) {
              var kept = false;
              for (var m = 0; m < next.length; m++) {
                if (next[m].el === api.targets[k].el &&
                    next[m].el !== undefined && api.targets[k].el !== undefined) {
                  // Same element either kept or re-applied in place.
                  kept = true;
                  break;
                }
              }
              if (!kept) {
                api.resetTarget(api.targets[k], reason + '-removed');
                changed = true;
              }
            }
            api.targets = next;
            if (changed) {
              try { window.dispatchEvent(new Event('resize')); } catch (e3) {}
            }
            return changed;
          };

          api.dispatchResize = function() {
            try { window.dispatchEvent(new Event('resize')); } catch (e) {}
          };

          api.disconnectObserver = function() {
            try { if (api.observer) api.observer.disconnect(); } catch (e) {}
            api.observer = null;
            try { if (api.mutTimer) clearTimeout(api.mutTimer); } catch (e2) {}
            api.mutTimer = null;
          };

          api.observe = function() {
            try {
              if (api.observer || typeof MutationObserver !== 'function') return;
              var target = document.body || document.documentElement;
              if (!target) return;
              api.observer = new MutationObserver(function() {
                if (!api.active || api.mutTimer) return;
                api.mutTimer = setTimeout(function() {
                  api.mutTimer = null;
                  if (api.active) api.sync('mutation');
                }, 120);
              });
              api.observer.observe(target, { childList: true, subtree: true });
            } catch (e) {}
          };

          api.clearTimers = function() {
            try {
              for (var i = 0; i < api.timers.length; i++) clearTimeout(api.timers[i]);
            } catch (e) {}
            api.timers = [];
          };

          api.sync = function(reason) {
            if (!api.active) return false;
            try {
              var vids = api.videos();
              var best = api.bestVideo(vids);
              if (!best) {
                if (api.targets.length) api.resetAllTargets('no-video', true);
                return false;
              }
              var src = api.src();
              if (src.el) api.hadDomFullscreen = true;
              var specs = api.findTargets(best.el);
              if (Number(api.percent) >= 100) {
                if (api.targets.length) api.resetAllTargets('pct100', true);
                return true;
              }
              if (!specs.length) {
                if (api.targets.length) api.resetAllTargets('no-target', true);
                return false;
              }
              var log = reason === 'apply';
              api.applyTargets(best.el, specs, api.percent, reason, log);
              return true;
            } catch (e) { return false; }
          };

          api.reportStructure = function(reason) {
            try {
              if (!api.isTop()) return 0;
              var src = api.src();
              var vids = api.videos();
              var best = api.bestVideo(vids);
              var lines = [];
              lines.push('struct reason=' + reason + ' pct=' + api.percent +
                ' active=' + api.active + ' inner=' + window.innerWidth + 'x' + window.innerHeight);
              lines.push('fsSource source=' + src.source +
                ' fe=' + (src.fe ? api.describe(src.fe) : 'null') +
                ' wfe=' + (src.wfe ? api.describe(src.wfe) : 'null'));
              var fl = [];
              try {
                var flags = api.apiFlags || {};
                var keys = ['requestFullscreen', 'webkitRequestFullscreen',
                  'mozRequestFullscreen', 'msRequestFullscreen',
                  'webkitEnterFullscreen'];
                for (var fi = 0; fi < keys.length; fi++) {
                  fl.push(keys[fi] + '=' + (flags[keys[fi]] ? 'yes' : 'no'));
                }
              } catch (e0) {}
              var recent = [];
              try {
                var start = Math.max(0, api.calls.length - 5);
                for (var ci = start; ci < api.calls.length; ci++) {
                  var c = api.calls[ci];
                  recent.push(c.m + ':' + c.desc + ':' + c.rect +
                    ':age=' + (Date.now() - c.at) + 'ms');
                }
              } catch (e1) {}
              var called = false;
              try {
                if (api.calls.length) {
                  called = (Date.now() - api.calls[api.calls.length - 1].at) < 5000;
                }
              } catch (e2) {}
              lines.push('fsCalls calledOnEntry=' + (called ? 'yes' : 'no') +
                ' flags[' + fl.join(',') + '] recent=[' + recent.join('; ') + ']');
              var root = src.el;
              if (root) {
                lines.push('fsRoot ' + api.desc(root) + ' rect=' + api.rect(root));
                var par = root.parentElement;
                lines.push('fsRootParent ' + (par ?
                  api.desc(par) + ' children=' + par.children.length : 'null'));
                var ch = root.children;
                var cl = [];
                for (var i = 0; i < ch.length && i < 40; i++) {
                  cl.push(api.desc(ch[i]) + '=' + api.rect(ch[i]));
                }
                lines.push('fsRootChildren count=' + ch.length + ' [' + cl.join('; ') + ']');
              } else {
                lines.push('fsRoot null (page-resize/css mode)');
                var croot = api.candidateRoot(best ? best.el : null);
                if (croot) {
                  lines.push('fsCandidateRoot ' + api.desc(croot) + ' rect=' + api.rect(croot));
                  var cc = croot.children;
                  var ccl = [];
                  for (var cj = 0; cj < cc.length && cj < 40; cj++) {
                    ccl.push(api.desc(cc[cj]) + '=' + api.rect(cc[cj]));
                  }
                  lines.push('fsCandidateChildren count=' + cc.length + ' [' +
                    ccl.join('; ') + ']');
                } else {
                  lines.push('fsCandidateRoot null');
                }
              }
              if (!vids.length) lines.push('videos=none');
              for (var vi = 0; vi < vids.length && vi < 8; vi++) {
                var v = vids[vi];
                lines.push('video[' + vi + '] ' + v.desc + ' rect=' + v.rect +
                  ' paused=' + v.paused + ' ready=' + v.ready +
                  ' visibleArea=' + Math.round(v.area) + ' chain=' + v.chain);
              }
              if (best) {
                var cr = api.candidateRoot(best.el);
                lines.push('largestVideo index=' + best.idx + ' ' + best.desc +
                  ' area=' + Math.round(best.area) + ' candidateRoot=' +
                  (cr ? api.desc(cr) + '=' + api.rect(cr) : 'null'));
                var cands = api.overlayCandidates(best.el);
                var cs = [];
                for (var oi = 0; oi < cands.length && oi < 12; oi++) {
                  var o = cands[oi];
                  cs.push(o.desc + ' rect=' + o.rect + ' pos=' + o.pos +
                    ' ctrl=' + o.ctrl + ' cap=' + o.cap);
                }
                lines.push('fsOverlayCandidates count=' + cands.length + ' [' +
                  cs.join('; ') + ']');
                var specs = api.findTargets(best.el);
                var ts = [];
                for (var ti = 0; ti < specs.length; ti++) {
                  ts.push(specs[ti].el ? api.desc(specs[ti].el) + ' kind=' + specs[ti].kind : '?');
                }
                lines.push('fsTargetsFound count=' + specs.length + ' [' + ts.join('; ') + ']');
              }
              for (var li = 0; li < lines.length; li++) api.emit(lines[li]);
              api.reportCount += lines.length;
              return lines.length;
            } catch (e) {
              api.emit('struct error=' + String(e));
              return 0;
            }
          };

          api.diag = function(stage) {
            try {
              if (!api.isTop()) return 'top=false';
              var src = api.src();
              return 'stage=' + stage + ' pct=' + api.percent +
                ' active=' + api.active + ' targets=' + api.targets.length +
                ' inDfs=' + api.hadDomFullscreen +
                ' source=' + src.source +
                ' fe=' + (src.fe ? api.describe(src.fe) : 'null') +
                ' calls=' + api.calls.length +
                ' reports=' + api.reportCount;
            } catch (e) { return 'diag=false'; }
          };

          api.apply = function(pct, stage) {
            try {
              if (!api.isTop()) return false;
              var n = Number(pct);
              if (!isFinite(n)) n = 100;
              api.percent = Math.max(60, Math.min(100, Math.round(n)));
              api.session++;
              api.active = true;
              api.hadDomFullscreen = !!api.src().el;
              api.clearTimers();
              api.disconnectObserver();
              api.resetAllTargets('reapply', true);
              api.patchFs();
              api.observe();
              api.sync('apply');
              api.reportStructure('apply');
              var delays = [40, 120, 300, 700, 1200, 2000];
              for (var i = 0; i < delays.length; i++) {
                (function(delay) {
                  var t = setTimeout(function() {
                    if (!api.active) return;
                    api.sync('retry-' + delay);
                    if (delay === 700 || delay === 1200) api.reportStructure('retry-' + delay);
                  }, delay);
                  api.timers.push(t);
                })(delays[i]);
              }
              return true;
            } catch (e) { return false; }
          };

          api.clear = function(reason) {
            try {
              var why = reason || 'clear';
              api.active = false;
              api.percent = 100;
              api.clearTimers();
              api.disconnectObserver();
              api.resetAllTargets(why, true);
              api.hadDomFullscreen = false;
              api.dispatchResize();
              api.emit('sessionClear reason=' + why);
            } catch (e) {}
          };

          api.onFsChange = function() {
            try {
              if (!api.active) return;
              var src = api.src();
              if (src.el) {
                api.hadDomFullscreen = true;
                api.observe();
                api.sync('fschange-enter');
                var t1 = setTimeout(function() { if (api.active) api.sync('fschange-enter-120'); }, 120);
                var t2 = setTimeout(function() { if (api.active) api.sync('fschange-enter-400'); }, 400);
                api.timers.push(t1);
                api.timers.push(t2);
              } else if (api.hadDomFullscreen) {
                api.clear('fullscreenchange-exit');
              }
            } catch (e) {}
          };

          try {
            document.addEventListener('fullscreenchange', api.onFsChange, true);
            document.addEventListener('webkitfullscreenchange', api.onFsChange, true);
          } catch (e) {}
          window.__floatingFullscreenScale = api;
        }
    """

    private const val INSTALL_WRAPPER = "var api = (function(){try{" + API_BODY +
        "return window.__floatingFullscreenScale;}catch(e){return null;}})();"

    val INSTALL_JS: String = "(function(){try{" + INSTALL_WRAPPER + "}catch(e){}})()"

    fun install(wv: WebView) {
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                WebViewCompat.addDocumentStartJavaScript(wv, INSTALL_JS, setOf("*"))
            }
            // Debug builds only: allow chrome://inspect. Release APKs stay non-debuggable.
            val app = wv.context.applicationInfo
            if ((app.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
                WebView.setWebContentsDebuggingEnabled(true)
            }
        } catch (t: Throwable) {
            CrashLogger.log(wv.context, "FullscreenScale.install", t)
        }
    }

    fun apply(wv: WebView?, percent: Int, onLog: (String?) -> Unit = {}) {
        if (wv == null) return
        val pct = percent.coerceIn(60, 100)
        val js = "(function(){try{var pre=!!window.__floatingFullscreenScale;" +
            INSTALL_WRAPPER +
            "if(!api)return 'api-missing pre='+pre;api.apply(" + pct + ",'native');" +
            "return 'apiPre='+pre+' '+api.diag('apply-return');" +
            "}catch(e){return 'error:'+String(e);}})()"
        try {
            wv.evaluateJavascript(js) { result -> onLog(result) }
        } catch (t: Throwable) {
            CrashLogger.log(wv.context, "FullscreenScale.apply", t)
        }
    }

    fun probe(wv: WebView?, percent: Int, onLog: (String?) -> Unit) {
        if (wv == null) return
        val pct = percent.coerceIn(60, 100)
        val js = "(function(){try{var a=window.__floatingFullscreenScale;" +
            "if(!a)return 'api-missing';a.reportStructure('probe-$pct');" +
            "return a.diag('probe');}catch(e){return 'error:'+String(e);}})()"
        try {
            wv.evaluateJavascript(js) { result -> onLog(result) }
        } catch (t: Throwable) {
            CrashLogger.log(wv.context, "FullscreenScale.probe", t)
        }
    }

    fun clear(wv: WebView?, onLog: (String?) -> Unit = {}) {
        if (wv == null) {
            onLog("no-webview")
            return
        }
        val js = "(function(){try{var a=window.__floatingFullscreenScale;" +
            "var el=(a&&a.targets&&a.targets.length)?a.targets[0].el:null;" +
            "function st(e){try{var cs=window.getComputedStyle(e);" +
            "return 'transform='+cs.getPropertyValue('transform')+' origin='+" +
            "cs.getPropertyValue('transform-origin');}catch(x){return 'st=?';}}" +
            "var before=el?st(el):'';" +
            "if(a)a.clear('native-clear');" +
            "var after=el?st(el):'';" +
            "return 'clear target='+(el?(el.tagName||'?').toLowerCase():'none')+" +
            "' before['+before+'] after['+after+']';" +
            "}catch(e){return 'error:'+String(e);}})()"
        try {
            wv.evaluateJavascript(js) { result -> onLog(result) }
        } catch (t: Throwable) {
            CrashLogger.log(wv.context, "FullscreenScale.clear", t)
        }
    }
}
