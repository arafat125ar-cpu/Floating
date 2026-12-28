package com.arafat125ar.floating

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CrashLogger {
    private const val FILE_NAME = "crash_log.txt"
    private const val MAX_BYTES = 128L * 1024L
    private val lock = Any()

    @Volatile
    private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                append(app, format("Uncaught exception on thread ${thread.name}", throwable))
            } catch (_: Throwable) {
                // Never let logging hide the original crash.
            }
            if (previous != null) {
                previous.uncaughtException(thread, throwable)
            } else {
                android.os.Process.killProcess(android.os.Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }

    fun log(context: Context, tag: String, throwable: Throwable) {
        try {
            append(context.applicationContext, format(tag, throwable))
        } catch (_: Throwable) {
            // Best effort only.
        }
    }

    fun note(context: Context, message: String) {
        try {
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            append(context.applicationContext, "\n===== $stamp | $message =====\n")
        } catch (_: Throwable) {
            // Best effort only.
        }
    }

    fun read(context: Context): String {
        return try {
            val file = File(context.applicationContext.filesDir, FILE_NAME)
            if (file.exists()) file.readText() else ""
        } catch (_: Throwable) {
            ""
        }
    }

    fun clear(context: Context) {
        synchronized(lock) {
            try {
                val file = File(context.applicationContext.filesDir, FILE_NAME)
                if (file.exists()) file.delete()
            } catch (_: Throwable) {
                // Ignore.
            }
        }
    }

    private fun format(label: String, throwable: Throwable): String {
        val sw = StringWriter()
        val pw = PrintWriter(sw)
        throwable.printStackTrace(pw)
        pw.flush()
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        return "\n===== $stamp | $label =====\n${sw}\n"
    }

    private fun append(context: Context, text: String) {
        synchronized(lock) {
            val file = File(context.filesDir, FILE_NAME)
            try {
                if (file.exists() && file.length() > MAX_BYTES) {
                    val old = file.readText()
                    val keep = old.takeLast((MAX_BYTES / 2).toInt())
                    file.writeText(keep)
                }
                file.appendText(text)
            } catch (_: Throwable) {
                // Best effort only.
            }
        }
    }
}
