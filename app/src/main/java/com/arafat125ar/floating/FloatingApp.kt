package com.arafat125ar.floating

import android.app.Application

class FloatingApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLogger.install(this)
        FloatingController.reconcile(this)
    }
}
