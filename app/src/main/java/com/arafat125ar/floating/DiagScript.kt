package com.arafat125ar.floating

/**
 * Temporary diagnostic JavaScript (YouTube hosts only, diagnostic build only).
 *
 * Safety rules for the logger itself:
 * - installs at most once per frame (`window.__floatingDiagInstalled`);
 * - wraps HTMLMediaElement.pause/play at most once (`__floatingWrapped`);
 * - never throws into the page (every entry point is wrapped in try/catch).
 *
 * Nothing here changes playback or layout: it only observes.
 */
object DiagScript {
    private const val HEAD =
        "(function(){try{" +
            "if(window.__floatingDiagInstalled)return;window.__floatingDiagInstalled=true;" +
            "function pad(n,l){return ('000'+n).slice(-l);}" +
            "function stamp(){var d=new Date();return pad(d.getHours(),2)+':'+pad(d.getMinutes(),2)+':'+" +
            "pad(d.getSeconds(),2)+'.'+pad(d.getMilliseconds(),3);}" +
            "function bridge(){try{return window.__floatingDiagLog||null;}catch(e){return null;}}" +
            "var queue=[];" +
            "function flush(){" +
            "var b=bridge();if(!b||!queue.length)return;" +
            "var q=queue;queue=[];" +
            "for(var i=0;i<q.length;i++){try{if(q[i][0]==='system'&&b.system)b.system(q[i][1]);else b.event(q[i][1]);}catch(e){}}" +
            "}" +
            "function emit(kind,tag,msg){" +
            "var line=stamp()+' ['+tag+'] '+msg;" +
            "try{var b=bridge();" +
            "if(b){if(kind==='system'&&b.system)b.system(line);else b.event(line);}else{queue.push([kind,line]);if(queue.length>200)queue.shift();}" +
            "}catch(e){}}" +
            "function env(){var mq='?';try{mq=window.matchMedia('(orientation:portrait)').matches?'portrait':'landscape';}catch(e){}" +
            "return 'inner='+window.innerWidth+'x'+window.innerHeight+" +
            "' orientation='+mq+' vis='+document.visibilityState+' hasFocus='+document.hasFocus();}"

    private const val RESIZE_STATE =
        "var rz={startW:window.innerWidth,startH:window.innerHeight,lastW:window.innerWidth,lastH:window.innerHeight," +
            "lastAt:Date.now(),dragging:false,landscape:false,timer:null};" +
            "function lastResize(){var age=Date.now()-rz.lastAt;return 'lastResize='+rz.lastW+'x'+rz.lastH+' age='+age+'ms';}" +
            "function onResize(){" +
            "var w=window.innerWidth,h=window.innerHeight;" +
            "if(!rz.dragging){rz.dragging=true;rz.startW=rz.lastW||w;rz.startH=rz.lastH||h;rz.landscape=false;}" +
            "rz.lastW=w;rz.lastH=h;rz.lastAt=Date.now();" +
            "if(w>h&&!rz.landscape){rz.landscape=true;emit('event','landscape-moment','inner='+w+'x'+h);}" +
            "clearTimeout(rz.timer);" +
            "rz.timer=setTimeout(function(){rz.dragging=false;" +
            "emit('system','resize-drag','start='+rz.startW+'x'+rz.startH+' final='+rz.lastW+'x'+rz.lastH+' '+env());},450);" +
            "}" +
            "window.addEventListener('resize',onResize,true);"

    private const val EVENTS =
        "var evs=['play','playing','pause','ended','waiting','stalled','emptied','abort','seeking','seeked'];" +
            "function videoInfo(t){var r=t.getBoundingClientRect();" +
            "return 'cur='+(t.currentTime?t.currentTime.toFixed(2):'?')+' dur='+(t.duration?t.duration.toFixed(1):'?')+" +
            "' ready='+t.readyState+' paused='+t.paused+' rect='+Math.round(r.width)+'x'+Math.round(r.height)+" +
            "'@'+Math.round(r.left)+','+Math.round(r.top);}" +
            "evs.forEach(function(ev){document.addEventListener(ev,function(e){var t=e.target;" +
            "if(!t||t.tagName!=='VIDEO')return;" +
            "emit('event','video-'+ev,videoInfo(t)+(ev==='pause'?' '+lastResize():''));" +
            "},true);});" +
            "(function(){var orig=HTMLMediaElement.prototype.pause;" +
            "if(!orig||orig.__floatingWrapped)return;" +
            "var wrapped=function(){emit('event','pause-call','stack='+(new Error().stack||'no-stack')+' '+lastResize());" +
            "return orig.apply(this,arguments);};" +
            "wrapped.__floatingWrapped=true;HTMLMediaElement.prototype.pause=wrapped;})();" +
            "(function(){var orig=HTMLMediaElement.prototype.play;" +
            "if(!orig||orig.__floatingWrapped)return;" +
            "var wrapped=function(){emit('event','play-call','cur='+(this.currentTime?this.currentTime.toFixed(2):'?')+" +
            "' stack='+(new Error().stack||'no-stack'));return orig.apply(this,arguments);};" +
            "wrapped.__floatingWrapped=true;HTMLMediaElement.prototype.play=wrapped;})();"

    private const val OBSERVERS =
        "document.addEventListener('visibilitychange',function(){emit('event','visibilitychange',env());},true);" +
            "window.addEventListener('blur',function(){emit('event','blur',env());},true);" +
            "window.addEventListener('focus',function(){emit('event','focus',env());},true);" +
            "document.addEventListener('fullscreenchange',function(){emit('event','fullscreenchange'," +
            "'fs='+(document.fullscreenElement?document.fullscreenElement.tagName:'null')+' '+env());},true);" +
            "document.addEventListener('webkitfullscreenchange',function(){emit('event','webkitfullscreenchange'," +
            "'fs='+(document.webkitFullscreenElement?document.webkitFullscreenElement.tagName:'null')+' '+env());},true);" +
            "window.addEventListener('pagehide',function(){emit('event','pagehide',env());},true);" +
            "window.addEventListener('pageshow',function(){emit('event','pageshow',env());},true);" +
            "try{window.matchMedia('(orientation:portrait)').addEventListener('change',function(e){" +
            "emit('event','orientation-change','portrait='+e.matches+' '+env());});}catch(e){}" +
            "setInterval(flush,1200);"

    private const val FOOT =
        "emit('event','JS_LOGGER_READY',location.host+' href='+location.href+' frames='+window.frames.length);" +
            "info();" +
            "}catch(e){}})()"

    /**
     * A per-frame installer plus a walker for same-origin child frames. Cross-origin frames cannot
     * be reached (browser security), but YouTube's player lives in the same document.
     */
    private const val FRAME_WALKER =
        "(function(){try{" +
            "function install(win){try{if(!win||win.__floatingDiagInstalled)return;" +
            "var doc=win.document;if(!doc)return;" +
            "win.__floatingDiagInstalled=true;" +
            "var log=win.__floatingDiagLog;" +
            "function pad(n,l){return ('000'+n).slice(-l);}" +
            "function stamp(){var d=new Date();return pad(d.getHours(),2)+':'+pad(d.getMinutes(),2)+':'+" +
            "pad(d.getSeconds(),2)+'.'+pad(d.getMilliseconds(),3);}" +
            "function emit(kind,tag,msg){try{var line=stamp()+' ['+tag+'] '+msg;" +
            "if(log&&log.event&&kind!=='system')log.event(line);" +
            "else if(log&&log.system&&kind==='system')log.system(line);" +
            "else if(window.__floatingDiagLog){var p=window.__floatingDiagLog;" +
            "if(kind==='system')p.system(line);else p.event(line);}}catch(e){}}" +
            "var rz={startW:win.innerWidth,startH:win.innerHeight,lastW:win.innerWidth,lastH:win.innerHeight,lastAt:Date.now(),dragging:false,landscape:false,timer:null};" +
            "function lastResize(){return 'lastResize='+rz.lastW+'x'+rz.lastH+' age='+(Date.now()-rz.lastAt)+'ms';}" +
            "function env(){return 'inner='+win.innerWidth+'x'+win.innerHeight+' vis='+doc.visibilityState;}" +
            "win.addEventListener('resize',function(){var w=win.innerWidth,h=win.innerHeight;" +
            "if(!rz.dragging){rz.dragging=true;rz.startW=rz.lastW||w;rz.startH=rz.lastH||h;rz.landscape=false;}" +
            "rz.lastW=w;rz.lastH=h;rz.lastAt=Date.now();" +
            "if(w>h&&!rz.landscape){rz.landscape=true;emit('event','frame-landscape-moment','inner='+w+'x'+h);}" +
            "clearTimeout(rz.timer);rz.timer=setTimeout(function(){rz.dragging=false;" +
            "emit('system','frame-resize-drag','start='+rz.startW+'x'+rz.startH+' final='+rz.lastW+'x'+rz.lastH);},450);" +
            "},true);" +
            "var evs=['play','playing','pause','ended','waiting','stalled'];" +
            "function attach(v){if(!v||v.__floatingDiagVideo)return;v.__floatingDiagVideo=true;" +
            "evs.forEach(function(ev){v.addEventListener(ev,function(e){var t=e.target;" +
            "if(t&&t.tagName==='VIDEO')emit('event','frame-video-'+ev,'cur='+(t.currentTime||0)+' paused='+t.paused+' '+lastResize());" +
            "},true);});}" +
            "function scan(){try{var vs=doc.querySelectorAll('video');for(var i=0;i<vs.length;i++)attach(vs[i]);}catch(e){}}" +
            "scan();setInterval(scan,1000);" +
            "try{var orig=win.HTMLMediaElement&&win.HTMLMediaElement.prototype.pause;" +
            "if(orig&&!orig.__floatingWrapped){var wrapped=function(){emit('event','frame-pause-call','stack='+(new Error().stack||'no-stack')+' '+lastResize());return orig.apply(this,arguments);};" +
            "wrapped.__floatingWrapped=true;win.HTMLMediaElement.prototype.pause=wrapped;}}catch(e){}" +
            "doc.addEventListener('visibilitychange',function(){emit('event','frame-visibilitychange',env());},true);" +
            "emit('event','JS_LOGGER_READY',win.location.host+' href='+win.location.href);" +
            "}catch(e){}}" +
            "install(window);" +
            "function walk(){try{var fs=window.frames;for(var i=0;i<fs.length;i++){try{install(fs[i]);}catch(e){}}}" +
            "catch(e){}}" +
            "walk();setInterval(walk,1500);" +
            "}catch(e){}})()"

    /** Main document-start payload: per-frame guard, then same-origin frame walker. */
    val youtube: String = HEAD + RESIZE_STATE + EVENTS + OBSERVERS +
        "function info(){emit('event','env','initial '+env());}" + FOOT + FRAME_WALKER

    /** Re-run after page load / SPA navigation; guarded so nothing is installed twice. */
    val environment: String = "(function(){try{" +
        "if(window.__floatingDiagLog&&window.__floatingDiagLog.event){" +
        "window.__floatingDiagLog.event(new Date().toISOString()+' [env-now] inner='+window.innerWidth+'x'+window.innerHeight" +
        "+' vis='+document.visibilityState+' hasFocus='+document.hasFocus());}" +
        "}catch(e){}})()"
}
