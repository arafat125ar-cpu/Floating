package com.arafat125ar.floating

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.webkit.ValueCallback

/** Holds the WebView file-chooser callback while the system picker Activity is open. */
object UploadBridge {
    private var callback: ValueCallback<Array<Uri>>? = null

    fun start(cb: ValueCallback<Array<Uri>>) {
        callback?.onReceiveValue(null)
        callback = cb
    }

    fun deliver(uris: Array<Uri>?) {
        val cb = callback
        callback = null
        try {
            cb?.onReceiveValue(uris)
        } catch (_: Throwable) {
            // Callback may already be invalid after WebView teardown.
        }
    }

    fun cancel() = deliver(null)
}

/** Transparent trampoline used from the overlay Service to run the system file picker and return its result. */
class FilePickerActivity : Activity() {
    companion object {
        const val EXTRA_PICKER_INTENT = "picker_intent"
        private const val REQ_PICK = 3101
    }

    private var delivered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            UploadBridge.cancel()
            delivered = true
            finish()
            return
        }
        val pickerIntent: Intent? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_PICKER_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_PICKER_INTENT)
        }
        if (pickerIntent == null) {
            UploadBridge.cancel()
            delivered = true
            finish()
            return
        }
        try {
            startActivityForResult(pickerIntent, REQ_PICK)
        } catch (t: Throwable) {
            CrashLogger.log(this, "FilePickerActivity.start", t)
            UploadBridge.cancel()
            delivered = true
            finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PICK) return
        delivered = true
        if (resultCode != RESULT_OK || data == null) {
            UploadBridge.cancel()
            finish()
            return
        }
        val uris = ArrayList<Uri>()
        val clip = data.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { uris.add(it) }
            }
        } else {
            data.data?.let { uris.add(it) }
        }
        UploadBridge.deliver(if (uris.isEmpty()) null else uris.toTypedArray())
        finish()
    }

    override fun onDestroy() {
        if (!delivered) {
            UploadBridge.cancel()
            delivered = true
        }
        super.onDestroy()
    }
}
