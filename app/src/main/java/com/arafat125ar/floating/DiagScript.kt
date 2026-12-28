package com.arafat125ar.floating

/** Document-start diagnostics injected only on YouTube hosts (temporary build). */
object DiagScript {
    private fun js(body: String): String =
        "(function(){try{" +
            "if(window.__floatingDiagInstalled)return;window.__floatingDiagInstalled=true;" +
            "function ts(){var d=new Date();function p(n,l){return ('000'+n).slice(-l);}" +
            "return p(d.getHours(),2)+':'+p(d.getMinutes(),2)+':'+p(d.getSeconds(),2)+'.'+p(d.getMilliseconds(),3);}" +
            "function log(tag,msg){try{__floatingDiagLog(ts()+' '+tag+' '+msg);}catch(e){}}" +
            "window.__floatingDiagLogJs=function(tag,msg){log(tag,msg);};" +
            body +
            "}catch(e){}})()"

    val youtube: String = js(
        // pause / play / playing on document (capture)
        "['play','playing','pause','ended','waiting','stalled','emptied','abort','seeking','seeked']" +
            ".forEach(function(ev){document.addEventListener(ev,function(e){" +
            "var t=e.target;if(!t||t.tagName!=='VIDEO')return;" +
            "var r=t.getBoundingClientRect();" +
            "log('video-'+ev,'cur='+(t.currentTime?t.currentTime.toFixed(2):'?')" +
            "' dur='+(t.duration?t.duration.toFixed(1):'?')" +
            "' ready='+t.readyState+' paused='+t.paused" +
            "' rect='+Math.round(r.width)+'x'+Math.round(r.height)+'@'+Math.round(r.left)+','+Math.round(r.top));" +
            "},true);});" +
            // every HTMLMediaElement.prototype.pause call with stack
            "(function(){var orig=HTMLMediaElement.prototype.pause;" +
            "if(!orig||orig.__floatingWrapped)return;" +
            "var wrapped=function(){log('pause-call','stack='+(new Error().stack||'no-stack'));return orig.apply(this,arguments);};" +
            "wrapped.__floatingWrapped=true;HTMLMediaElement.prototype.pause=wrapped;})();" +
            // same for play(), to see who calls it
            "(function(){var orig=HTMLMediaElement.prototype.play;" +
            "if(!orig||orig.__floatingWrapped)return;" +
            "var wrapped=function(){log('play-call','cur='+(this.currentTime?this.currentTime.toFixed(2):'?')" +
            "' stack='+(new Error().stack||'no-stack'));return orig.apply(this,arguments);};" +
            "wrapped.__floatingWrapped=true;HTMLMediaElement.prototype.play=wrapped;})();" +
            // resize / orientation
            "function env(){var mq='?';try{mq=window.matchMedia('(orientation:portrait)').matches?'portrait':'landscape';}catch(e){}" +
            "return 'inner='+window.innerWidth+'x'+window.innerHeight+' outer='+window.outerWidth+'x'+window.outerHeight" +
            "' screen='+screen.width+'x'+screen.height+' orientation='+mq+" +
            "' vis='+document.visibilityState+' hasFocus='+document.hasFocus();}" +
            "log('env','initial '+env());" +
            "window.addEventListener('resize',function(){log('resize',env());},true);" +
            "try{window.matchMedia('(orientation:portrait)').addEventListener('change',function(e){log('orientation-change','matchesPortrait='+e.matches+' '+env());});}catch(e){}" +
            "document.addEventListener('visibilitychange',function(){log('visibilitychange',env());},true);" +
            "window.addEventListener('blur',function(){log('blur',env());},true);" +
            "window.addEventListener('focus',function(){log('focus',env());},true);" +
            "document.addEventListener('fullscreenchange',function(){log('fullscreenchange','fsElement='+(document.fullscreenElement?document.fullscreenElement.tagName:'null')+' '+env());},true);" +
            "document.addEventListener('webkitfullscreenchange',function(){log('webkitfullscreenchange','fsElement='+(document.webkitFullscreenElement?document.webkitFullscreenElement.tagName:'null')+' '+env());},true);" +
            "window.addEventListener('pagehide',function(){log('pagehide',env());},true);" +
            "window.addEventListener('pageshow',function(){log('pageshow',env());},true);" +
            "log('ready','document-start injection done url='+location.href);"
    )

    /** Small helper used right after a page (re)load to log the current environment again. */
    val environment: String =
        "(function(){try{window.__floatingDiagLogJs&&window.__floatingDiagLogJs('env-now'," +
            "'inner='+window.innerWidth+'x'+window.innerHeight+' vis='+document.visibilityState" +
            "+' hasFocus='+document.hasFocus());}catch(e){}})()"
}
