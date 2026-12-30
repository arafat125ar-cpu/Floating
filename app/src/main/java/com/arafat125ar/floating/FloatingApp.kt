package com.arafat125ar.floating

import android.app.Application

class FloatingApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLogger.install(this)
        SettingsStore.migrateHomepage(this)
        SettingsStore.migrateDefaultBookmarks(this)
        SettingsStore.migrateRemoveFullscreenScale(this)
        FloatingController.reconcile(this)
    }
}
