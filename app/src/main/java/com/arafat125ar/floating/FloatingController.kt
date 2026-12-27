package com.arafat125ar.floating

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.TileService
import android.webkit.WebView

object FloatingController {
    const val ACTION_START = "com.arafat125ar.floating.action.START"
    const val ACTION_CLEAR_CACHE = "com.arafat125ar.floating.action.CLEAR_CACHE"
    const val ACTION_REFRESH = "com.arafat125ar.floating.action.REFRESH"
    const val ACTION_STATE_CHANGED = "com.arafat125ar.floating.action.STATE_CHANGED"

    private const val PREFS = "floating_state"
    private const val KEY_ON = "floating_on"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isOn(context: Context): Boolean = prefs(context).getBoolean(KEY_ON, false)

    private fun setState(context: Context, on: Boolean) {
        val app = context.applicationContext
        prefs(app).edit().putBoolean(KEY_ON, on).apply()
        val intent = Intent(ACTION_STATE_CHANGED).setPackage(app.packageName)
        app.sendBroadcast(intent)
        refreshTile(app)
    }

    fun refreshTile(context: Context) {
        try {
            TileService.requestListeningState(
                context.applicationContext,
                ComponentName(context.applicationContext, FloatingTileService::class.java)
            )
        } catch (_: Throwable) {
            // Tile may not exist on this device/ROM.
        }
    }

    fun start(context: Context): Boolean {
        val app = context.applicationContext
        if (!Settings.canDrawOverlays(app)) return false
        setState(app, true)
        return try {
            val intent = Intent(app, FloatingService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                app.startForegroundService(intent)
            } else {
                app.startService(intent)
            }
            true
        } catch (t: Throwable) {
            CrashLogger.log(app, "FloatingController.start", t)
            setState(app, false)
            false
        }
    }

    fun stop(context: Context) {
        val app = context.applicationContext
        setState(app, false)
        try {
            app.stopService(Intent(app, FloatingService::class.java))
        } catch (t: Throwable) {
            CrashLogger.log(app, "FloatingController.stop", t)
        }
    }

    /** Called by the service when it is destroyed or fails to show, so tile/app state can never stay stale-on. */
    fun syncStopped(context: Context) {
        val app = context.applicationContext
        if (isOn(app)) setState(app, false) else refreshTile(app)
    }

    /** If the process was killed and restarted, a persisted "on" flag has no live service behind it. */
    fun reconcile(context: Context) {
        val app = context.applicationContext
        if (isOn(app) && !FloatingService.isProcessRunning) {
            setState(app, false)
        }
    }

    /** Tells a live floating service to pick up theme/language/bookmark changes. Never starts an off service. */
    fun refreshRunning(context: Context) {
        val app = context.applicationContext
        if (!FloatingService.isProcessRunning || !isOn(app)) return
        try {
            app.startService(
                Intent(app, FloatingService::class.java).setAction(ACTION_REFRESH)
            )
        } catch (t: Throwable) {
            CrashLogger.log(app, "FloatingController.refreshRunning", t)
        }
    }

    fun requestClearCache(context: Context) {
        val app = context.applicationContext
        if (isOn(app)) {
            try {
                app.startService(
                    Intent(app, FloatingService::class.java).setAction(ACTION_CLEAR_CACHE)
                )
            } catch (t: Throwable) {
                CrashLogger.log(app, "FloatingController.requestClearCache", t)
            }
            return
        }
        try {
            val wv = WebView(app)
            wv.clearCache(true)
            wv.destroy()
        } catch (t: Throwable) {
            CrashLogger.log(app, "FloatingController.clearCache", t)
        }
    }
}
