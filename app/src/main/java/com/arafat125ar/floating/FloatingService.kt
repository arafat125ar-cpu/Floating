package com.arafat125ar.floating

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.hypot

class FloatingService : Service() {

    companion object {
        const val CHANNEL_ID = "floating_service"
        const val NOTIFICATION_ID = 4101

        @Volatile
        var isProcessRunning: Boolean = false
            private set
    }

    private enum class Mode(val label: String) {
        BROWSER("Browser"),
        NOTES("Notes"),
        TRANSLATE("Translate")
    }

    val mainHandler: Handler = Handler(Looper.getMainLooper())

    private lateinit var windowManager: WindowManager
    private lateinit var geometry: OverlayGeometry

    private var rootView: FrameLayout? = null
    private var mainParams: WindowManager.LayoutParams? = null
    private var bubbleView: TextView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    private var browser: BrowserController? = null
    private var mode = Mode.BROWSER
    private var minimized = false
    private var screenOn = true
    private var inLandscape = false
    private var compactMode = false
    private var imeVisible = false

    private var browserArea: FrameLayout? = null
    private var notesArea: FrameLayout? = null
    private var translateArea: FrameLayout? = null
    private var webContainer: FrameLayout? = null
    private var fullscreenLayer: FrameLayout? = null
    private var fullscreenExit: TextView? = null
    private var toolbarRow: LinearLayout? = null
    private var tabStripScroll: HorizontalScrollView? = null
    private var tabStrip: LinearLayout? = null
    private var desktopButton: TextView? = null
    private val modeButtons = LinkedHashMap<Mode, TextView>()
    private val toolbarButtons = ArrayList<TextView>()

    private var displayManager: DisplayManager? = null
    private var displayListener: DisplayManager.DisplayListener? = null
    private var screenReceiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenOn = false
                    updatePlaybackState()
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    updatePlaybackState()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        isProcessRunning = true
        CrashLogger.install(applicationContext)
        windowManager = getSystemService(WindowManager::class.java)
        geometry = OverlayGeometry(this)
        screenOn = getSystemService(PowerManager::class.java).isInteractive

        createNotificationChannel()
        startForegroundCompat()
        setupDisplayListener()
        registerScreenReceiver()

        if (!Settings.canDrawOverlays(this)) {
            CrashLogger.log(
                this,
                "FloatingService",
                IllegalStateException("Overlay permission missing when service started")
            )
            FloatingController.stop(this)
            stopSelf()
            return
        }
        showWindow()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            FloatingController.ACTION_CLEAR_CACHE -> {
                browser?.clearCache()
            }
            FloatingController.ACTION_START -> {
                if (rootView == null && !minimized) {
                    if (Settings.canDrawOverlays(this)) {
                        showWindow()
                    } else {
                        FloatingController.stop(this)
                        stopSelf()
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        syncOrientation()
    }

    override fun onLowMemory() {
        super.onLowMemory()
        browser?.onLowMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            browser?.onLowMemory(level)
        }
    }

    override fun onDestroy() {
        isProcessRunning = false
        try {
            browser?.destroy()
        } catch (t: Throwable) {
            CrashLogger.log(this, "FloatingService.onDestroy.browser", t)
        }
        browser = null

        removeBubble()

        val root = rootView
        rootView = null
        if (root != null) {
            try {
                windowManager.removeView(root)
            } catch (_: Throwable) {
                // Already detached (for example while minimized to the bubble).
            }
        }
        mainParams = null

        if (screenReceiverRegistered) {
            try {
                unregisterReceiver(screenReceiver)
            } catch (_: Throwable) {
                // Ignore.
            }
            screenReceiverRegistered = false
        }
        try {
            val dm = displayManager
            val dl = displayListener
            if (dm != null && dl != null) dm.unregisterDisplayListener(dl)
        } catch (_: Throwable) {
            // Ignore.
        }
        displayManager = null
        displayListener = null

        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Throwable) {
            // Ignore.
        }
        FloatingController.syncStopped(this)
        super.onDestroy()
    }

    // ---------------------------------------------------------------------------------------------
    // Notification + state
    // ---------------------------------------------------------------------------------------------

    private fun createNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Floating window",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Shown while the floating window is running"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun startForegroundCompat() {
        val launch = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pending = PendingIntent.getActivity(
            this,
            0,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Floating")
            .setContentText("Floating window cholche")
            .setContentIntent(pending)
            .setOngoing(true)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Main overlay window
    // ---------------------------------------------------------------------------------------------

    private fun showWindow() {
        if (rootView != null) return
        val (sw, sh) = screenSize()
        inLandscape = sw > sh
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            title = "Floating"
        }
        mainParams = params

        val root = buildRoot()
        rootView = root
        root.setOnApplyWindowInsetsListener { _, insets ->
            val imeNow = if (Build.VERSION.SDK_INT >= 30) {
                insets.isVisible(WindowInsets.Type.ime())
            } else {
                @Suppress("DEPRECATION")
                insets.systemWindowInsetBottom > dp(100)
            }
            handleImeChanged(imeNow)
            insets
        }

        applyGeometryToParams(params, sw, sh, geometry.loadWindow(inLandscape))
        try {
            windowManager.addView(root, params)
            minimized = false
            root.post { root.requestApplyInsets() }
            updatePlaybackState()
        } catch (t: Throwable) {
            CrashLogger.log(this, "FloatingService.showWindow", t)
            rootView = null
            mainParams = null
            try {
                windowManager.removeView(root)
            } catch (_: Throwable) {
                // Ignore.
            }
            FloatingController.stop(this)
        }
    }

    private fun restoreFromBubble() {
        if (!minimized) return
        removeBubble()
        minimized = false
        val root = rootView
        val params = mainParams
        if (root == null || params == null) {
            showWindow()
            return
        }
        val (sw, sh) = screenSize()
        inLandscape = sw > sh
        imeVisible = false
        compactMode = false
        applyCompactMode()
        applyGeometryToParams(params, sw, sh, geometry.loadWindow(inLandscape))
        try {
            windowManager.addView(root, params)
            root.post { root.requestApplyInsets() }
        } catch (t: Throwable) {
            CrashLogger.log(this, "FloatingService.restoreFromBubble", t)
            FloatingController.stop(this)
            return
        }
        updatePlaybackState()
    }

    private fun minimizeToBubble() {
        if (minimized || rootView == null) return
        saveGeometryFromParams()
        browser?.exitFullscreen()
        hideIme()
        val root = rootView
        if (root != null) {
            try {
                windowManager.removeView(root)
            } catch (t: Throwable) {
                CrashLogger.log(this, "FloatingService.minimizeToBubble", t)
            }
        }
        minimized = true
        imeVisible = false
        compactMode = false
        updatePlaybackState()
        showBubble()
    }

    private fun showBubble() {
        if (bubbleView != null) return
        val size = dp(58)
        val (sw, sh) = screenSize()
        val bubble = TextView(this).apply {
            text = "F"
            gravity = Gravity.CENTER
            textSize = 22f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Palette.MINT, Palette.ACCENT)
            ).apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(2), 0x88FFFFFF.toInt())
            }
            elevation = dpF(8f)
            contentDescription = "Restore Floating window"
            isClickable = true
        }
        val params = WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = "Floating bubble"
        }
        val (fx, fy) = geometry.loadBubble(inLandscape)
        params.x = (fx * (sw - size).coerceAtLeast(1)).toInt()
            .coerceIn(0, (sw - size).coerceAtLeast(0))
        params.y = (fy * (sh - size).coerceAtLeast(1)).toInt()
            .coerceIn(0, (sh - size).coerceAtLeast(0))
        attachBubbleTouch(bubble, params)
        try {
            windowManager.addView(bubble, params)
            bubbleView = bubble
            bubbleParams = params
        } catch (t: Throwable) {
            CrashLogger.log(this, "FloatingService.showBubble", t)
        }
    }

    private fun removeBubble() {
        val bubble = bubbleView ?: return
        bubbleView = null
        bubbleParams = null
        try {
            windowManager.removeView(bubble)
        } catch (_: Throwable) {
            // Ignore.
        }
    }

    private fun repositionBubble() {
        val bubble = bubbleView ?: return
        val params = bubbleParams ?: return
        val (sw, sh) = screenSize()
        val (fx, fy) = geometry.loadBubble(inLandscape)
        params.x = (fx * (sw - params.width).coerceAtLeast(1)).toInt()
            .coerceIn(0, (sw - params.width).coerceAtLeast(0))
        params.y = (fy * (sh - params.height).coerceAtLeast(1)).toInt()
            .coerceIn(0, (sh - params.height).coerceAtLeast(0))
        try {
            windowManager.updateViewLayout(bubble, params)
        } catch (t: Throwable) {
            CrashLogger.log(this, "FloatingService.repositionBubble", t)
        }
    }

    private fun attachBubbleTouch(view: View, params: WindowManager.LayoutParams) {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var dragging = false
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && hypot(dx.toDouble(), dy.toDouble()) > slop.toDouble()) dragging = true
                    if (dragging) {
                        val (sw, sh) = screenSize()
                        params.x = (startX + dx).toInt().coerceIn(0, (sw - params.width).coerceAtLeast(0))
                        params.y = (startY + dy).toInt().coerceIn(0, (sh - params.height).coerceAtLeast(0))
                        try {
                            windowManager.updateViewLayout(v, params)
                        } catch (_: Throwable) {
                            // Ignore.
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        val (sw, sh) = screenSize()
                        val spanX = (sw - params.width).coerceAtLeast(1)
                        val spanY = (sh - params.height).coerceAtLeast(1)
                        geometry.saveBubble(
                            inLandscape,
                            params.x.toFloat() / spanX,
                            params.y.toFloat() / spanY
                        )
                    } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                        restoreFromBubble()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun attachDrag(view: View) {
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var dragging = false
        view.setOnTouchListener { _, event ->
            val params = mainParams ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && abs(dx) + abs(dy) > 8) dragging = true
                    if (dragging) {
                        val (sw, sh) = screenSize()
                        params.x = (startX + dx).toInt().coerceIn(0, (sw - params.width).coerceAtLeast(0))
                        params.y = (startY + dy).toInt().coerceIn(0, (sh - params.height).coerceAtLeast(0))
                        rootView?.let { root ->
                            try {
                                windowManager.updateViewLayout(root, params)
                            } catch (_: Throwable) {
                                // Ignore.
                            }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) saveGeometryFromParams()
                    true
                }
                else -> false
            }
        }
    }

    private fun attachResize(view: View) {
        var downRawX = 0f
        var downRawY = 0f
        var startW = 0
        var startH = 0
        var dragging = false
        view.setOnTouchListener { _, event ->
            val params = mainParams ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startW = params.width
                    startH = params.height
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && abs(dx) + abs(dy) > 8) dragging = true
                    if (dragging) {
                        val (sw, sh) = screenSize()
                        val minW = minOf(dp(270), (sw - params.x).coerceAtLeast(dp(160)))
                        val minH = minOf(dp(230), (sh - params.y).coerceAtLeast(dp(160)))
                        params.width = (startW + dx).toInt()
                            .coerceIn(minW, (sw - params.x).coerceAtLeast(minW))
                        params.height = (startH + dy).toInt()
                            .coerceIn(minH, (sh - params.y).coerceAtLeast(minH))
                        rootView?.let { root ->
                            try {
                                windowManager.updateViewLayout(root, params)
                            } catch (_: Throwable) {
                                // Ignore.
                            }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) saveGeometryFromParams()
                    true
                }
                else -> false
            }
        }
    }

    private fun hideIme() {
        val root = rootView ?: return
        try {
            val imm = getSystemService(InputMethodManager::class.java)
            imm.hideSoftInputFromWindow(root.windowToken, 0)
            root.clearFocus()
        } catch (_: Throwable) {
            // Ignore.
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Geometry + orientation + keyboard rules
    // ---------------------------------------------------------------------------------------------

    private fun screenSize(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= 30) {
            val bounds = windowManager.currentWindowMetrics.bounds
            Pair(bounds.width(), bounds.height())
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            Pair(metrics.widthPixels, metrics.heightPixels)
        }
    }

    private fun applyGeometryToParams(
        params: WindowManager.LayoutParams,
        sw: Int,
        sh: Int,
        g: FloatArray
    ) {
        val minW = minOf(dp(280), sw)
        val minH = minOf(dp(240), sh)
        val width = (g[2] * sw).toInt().coerceIn(minW, sw)
        val height = (g[3] * sh).toInt().coerceIn(minH, sh)
        params.width = width
        params.height = height
        params.x = (g[0] * sw).toInt().coerceIn(0, (sw - width).coerceAtLeast(0))
        params.y = (g[1] * sh).toInt().coerceIn(0, (sh - height).coerceAtLeast(0))
    }

    private fun saveGeometryFromParams() {
        val params = mainParams ?: return
        val (sw, sh) = screenSize()
        if (sw <= 0 || sh <= 0) return
        geometry.saveWindow(
            inLandscape,
            params.x.toFloat() / sw,
            params.y.toFloat() / sh,
            params.width.toFloat() / sw,
            params.height.toFloat() / sh
        )
    }

    private fun setupDisplayListener() {
        try {
            val dm = getSystemService(DisplayManager::class.java)
            val listener = object : DisplayManager.DisplayListener {
                override fun onDisplayAdded(displayId: Int) = Unit
                override fun onDisplayRemoved(displayId: Int) = Unit
                override fun onDisplayChanged(displayId: Int) {
                    if (displayId == Display.DEFAULT_DISPLAY) {
                        mainHandler.post { syncOrientation() }
                    }
                }
            }
            dm.registerDisplayListener(listener, mainHandler)
            displayManager = dm
            displayListener = listener
        } catch (t: Throwable) {
            CrashLogger.log(this, "FloatingService.setupDisplayListener", t)
        }
    }

    private fun syncOrientation() {
        val (sw, sh) = screenSize()
        val landscape = sw > sh
        if (landscape == inLandscape) return
        inLandscape = landscape
        if (!imeVisible && compactMode) {
            compactMode = false
            applyCompactMode()
        }
        if (minimized) {
            repositionBubble()
            return
        }
        val root = rootView ?: return
        val params = mainParams ?: return
        applyGeometryToParams(params, sw, sh, geometry.loadWindow(inLandscape))
        try {
            windowManager.updateViewLayout(root, params)
        } catch (t: Throwable) {
            CrashLogger.log(this, "FloatingService.syncOrientation", t)
        }
        root.requestApplyInsets()
    }

    private fun handleImeChanged(visible: Boolean) {
        if (visible == imeVisible) return
        imeVisible = visible
        if (visible) {
            // Only a keyboard opening while landscape turns on compact chrome.
            if (inLandscape) {
                compactMode = true
                applyCompactMode()
            }
        } else {
            if (compactMode) {
                compactMode = false
                applyCompactMode()
            }
        }
    }

    private fun applyCompactMode() {
        val toolbar = toolbarRow ?: return
        val lp = toolbar.layoutParams as? LinearLayout.LayoutParams ?: return
        lp.height = if (compactMode) dp(28) else dp(40)
        toolbar.layoutParams = lp
        val padH = if (compactMode) dp(3) else dp(4)
        val padV = if (compactMode) 0 else dp(2)
        toolbar.setPadding(padH, padV, padH, padV)
        for (button in toolbarButtons) {
            val blp = button.layoutParams as? LinearLayout.LayoutParams ?: continue
            val margin = if (compactMode) dp(1) else dp(2)
            blp.setMargins(margin, 0, margin, 0)
            button.layoutParams = blp
            button.textSize = if (compactMode) 10f else 13f
        }
        tabStripScroll?.visibility = if (compactMode) View.GONE else View.VISIBLE
        toolbar.requestLayout()
    }

    private fun registerScreenReceiver() {
        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            }
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(screenReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                registerReceiver(screenReceiver, filter)
            }
            screenReceiverRegistered = true
        } catch (t: Throwable) {
            CrashLogger.log(this, "FloatingService.registerScreenReceiver", t)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // UI
    // ---------------------------------------------------------------------------------------------

    private fun buildRoot(): FrameLayout {
        modeButtons.clear()
        toolbarButtons.clear()

        val root = FrameLayout(this)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(Palette.OVERLAY, 16f, Palette.STROKE, 1f)
            clipToOutline = true
            outlineProvider = ViewOutlineProvider.BACKGROUND
        }
        root.addView(
            card,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // Top bar: drag handle, mode switch, minimize, close.
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), 0)
        }
        topBar.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(42))
        val dragHandle = makeText("⠿", 18f, Palette.MUTED, bold = true).apply {
            gravity = Gravity.CENTER
            contentDescription = "Move window"
        }
        attachDrag(dragHandle)
        topBar.addView(dragHandle, LinearLayout.LayoutParams(dp(30), LinearLayout.LayoutParams.MATCH_PARENT))

        val modeSwitch = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        modeSwitch.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
            setMargins(dp(2), dp(6), dp(4), dp(6))
        }
        for (m in Mode.values()) {
            val btn = makeText(m.label, 10f, Palette.OVERLAY_TEXT, bold = true).apply {
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                setOnClickListener { setMode(m) }
            }
            modeSwitch.addView(
                btn,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                    setMargins(dp(2), 0, dp(2), 0)
                }
            )
            modeButtons[m] = btn
        }
        topBar.addView(modeSwitch)

        val minBtn = makeTopButton("—", "Minimize to bubble").apply {
            setOnClickListener { minimizeToBubble() }
        }
        val closeBtn = makeTopButton("✕", "Close floating window").apply {
            setOnClickListener { closeWindow() }
        }
        topBar.addView(minBtn, LinearLayout.LayoutParams(dp(32), dp(30)).apply {
            setMargins(dp(2), 0, dp(2), 0)
        })
        topBar.addView(closeBtn, LinearLayout.LayoutParams(dp(32), dp(30)).apply {
            setMargins(dp(2), 0, 0, 0)
        })
        card.addView(topBar)

        // Browser toolbar.
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(2), dp(4), dp(2))
        }
        toolbar.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40))
        toolbarRow = toolbar
        val toolSpecs = listOf<Pair<String, () -> Unit>>(
            "◀" to { browser?.goBack() },
            "▶" to { browser?.goForward() },
            "⟳" to { browser?.reload() },
            "⌂" to { browser?.goHome() },
            "+" to { browser?.newTab() },
            "DT" to { browser?.toggleDesktop() }
        )
        toolSpecs.forEachIndexed { index, (label, action) ->
            val btn = makeToolButton(label).apply { setOnClickListener { action() } }
            if (label == "DT") desktopButton = btn
            toolbarButtons.add(btn)
            toolbar.addView(
                btn,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                    setMargins(dp(2), 0, dp(2), 0)
                }
            )
        }
        card.addView(toolbar)

        // Tab strip.
        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }
        scroll.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(34))
        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(2), dp(4), dp(2))
        }
        scroll.addView(
            strip,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        tabStripScroll = scroll
        tabStrip = strip
        card.addView(scroll)

        // Content host.
        val host = FrameLayout(this)
        host.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)

        val bArea = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val webBox = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        bArea.addView(webBox)
        browserArea = bArea
        webContainer = webBox
        host.addView(bArea)

        val nArea = makePlaceholder("Notes", "Notes feature Stage 2 te asbe — ekhon media pause thakbe.")
        val tArea = makePlaceholder("Translate", "Translator Stage 2 te asbe — ekhon media pause thakbe.")
        notesArea = nArea
        translateArea = tArea
        host.addView(nArea)
        host.addView(tArea)
        card.addView(host)

        // Resize handle (below fullscreen layer in z-order once fullscreen is added last).
        val resize = makeText("◢", 14f, Palette.MUTED, bold = true).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            setPadding(dp(3), dp(3), dp(3), dp(3))
            contentDescription = "Resize window"
        }
        root.addView(
            resize,
            FrameLayout.LayoutParams(dp(28), dp(28), Gravity.BOTTOM or Gravity.END)
        )
        attachResize(resize)

        // Fullscreen video layer covers the whole floating window (inside the window, not the device).
        val full = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
        }
        root.addView(
            full,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        val exit = makeText("Exit fullscreen", 12f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            background = roundedBg(0xCC000000.toInt(), 10f, 0x66FFFFFF, 1f)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            visibility = View.GONE
            contentDescription = "Exit fullscreen video"
            setOnClickListener { browser?.exitFullscreen() }
        }
        full.addView(
            exit,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply { setMargins(dp(8), dp(8), dp(8), dp(8)) }
        )
        fullscreenLayer = full
        fullscreenExit = exit

        val controller = BrowserController(
            service = this,
            webContainer = webBox,
            fullscreenContainer = full,
            fullscreenExit = exit,
            onTabsChanged = { refreshTabs() },
            onToast = { message -> showToast(message) }
        )
        browser = controller
        controller.start()

        refreshModeButtons()
        refreshModeAreas()
        applyCompactMode()
        return root
    }

    private fun makeTopButton(label: String, description: String): TextView {
        return makeText(label, 15f, Palette.MUTED, bold = true).apply {
            gravity = Gravity.CENTER
            background = roundedBg(Palette.OVERLAY_CHIP, 9f)
            contentDescription = description
            isClickable = true
            isFocusable = true
        }
    }

    private fun makeToolButton(label: String): TextView {
        return makeText(label, 13f, Palette.OVERLAY_TEXT).apply {
            gravity = Gravity.CENTER
            background = roundedBg(Palette.OVERLAY_CHIP, 7f)
            isClickable = true
            isFocusable = true
            maxLines = 1
        }
    }

    private fun makePlaceholder(title: String, subtitle: String): FrameLayout {
        val box = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            visibility = View.GONE
        }
        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = roundedBg(Palette.SURFACE, 14f, Palette.STROKE, 1f)
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        inner.addView(makeText(title, 20f, Palette.OVERLAY_TEXT, bold = true).apply {
            gravity = Gravity.CENTER
        })
        inner.addView(makeText(subtitle, 13f, Palette.MUTED).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        })
        box.addView(
            inner,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            ).apply { setMargins(dp(20), dp(20), dp(20), dp(20)) }
        )
        return box
    }

    private fun refreshTabs() {
        val strip = tabStrip ?: return
        val controller = browser ?: return
        strip.removeAllViews()
        for (tab in controller.tabList) {
            val active = tab.id == controller.activeTabId
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundedBg(if (active) Palette.ACCENT else Palette.OVERLAY_CHIP, 8f)
                setPadding(dp(8), 0, dp(4), 0)
                isClickable = true
                setOnClickListener { controller.selectTab(tab.id) }
            }
            val rawTitle = tab.title.ifBlank { SettingsStore.displayHost(tab.url) }
            val title = if (rawTitle.length > 16) rawTitle.take(15) + "…" else rawTitle
            val titleView = makeText(title, 11f, if (active) Color.WHITE else Palette.MUTED, bold = active).apply {
                maxLines = 1
                setPadding(0, 0, dp(6), 0)
            }
            chip.addView(titleView)
            val close = makeText("×", 14f, if (active) Color.WHITE else Palette.MUTED, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(4), 0, dp(4), 0)
                contentDescription = "Close tab"
                setOnClickListener { controller.closeTab(tab.id) }
            }
            chip.addView(close)
            strip.addView(
                chip,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    dp(28)
                ).apply { setMargins(dp(2), 0, dp(2), 0) }
            )
        }
        val add = makeText("+", 16f, Palette.MUTED, bold = true).apply {
            gravity = Gravity.CENTER
            background = roundedBg(Palette.OVERLAY_CHIP, 8f)
            contentDescription = "New tab"
            setOnClickListener { controller.newTab() }
        }
        strip.addView(
            add,
            LinearLayout.LayoutParams(dp(32), dp(28)).apply { setMargins(dp(3), 0, dp(3), 0) }
        )
        val desktop = desktopButton
        if (desktop != null) {
            val isDesktop = controller.desktopActive
            desktop.background = roundedBg(if (isDesktop) Palette.ACCENT else Palette.OVERLAY_CHIP, 7f)
            desktop.setTextColor(if (isDesktop) Color.WHITE else Palette.OVERLAY_TEXT)
        }
    }

    private fun refreshModeButtons() {
        for ((m, view) in modeButtons) {
            val selected = m == mode
            view.background = roundedBg(if (selected) Palette.ACCENT else Palette.OVERLAY_CHIP, 8f)
            view.setTextColor(if (selected) Color.WHITE else Palette.MUTED)
        }
    }

    private fun refreshModeAreas() {
        browserArea?.visibility = if (mode == Mode.BROWSER) View.VISIBLE else View.GONE
        notesArea?.visibility = if (mode == Mode.NOTES) View.VISIBLE else View.GONE
        translateArea?.visibility = if (mode == Mode.TRANSLATE) View.VISIBLE else View.GONE
    }

    private fun setMode(newMode: Mode) {
        if (mode == newMode) return
        if (mode == Mode.BROWSER && newMode != Mode.BROWSER) {
            browser?.exitFullscreen()
        }
        mode = newMode
        refreshModeButtons()
        refreshModeAreas()
        updatePlaybackState()
    }

    private fun updatePlaybackState() {
        val controller = browser ?: return
        val shouldPlay = !minimized && screenOn && mode == Mode.BROWSER
        if (shouldPlay) controller.resumePlayback() else controller.pausePlayback()
    }

    private fun closeWindow() {
        FloatingController.stop(this)
    }

    fun showToast(message: String) {
        try {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        } catch (_: Throwable) {
            // Ignore.
        }
    }
}
