package com.arafat125ar.floating

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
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
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Display
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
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

    private enum class Mode(val label: String, val icon: String) {
        BROWSER("Browser", "🌐"),
        NOTES("Notes", "📝"),
        TRANSLATE("Translate", "文A")
    }

    val mainHandler: Handler = Handler(Looper.getMainLooper())

    private lateinit var windowManager: WindowManager
    private lateinit var geometry: OverlayGeometry

    private var rootView: FrameLayout? = null
    private var mainParams: WindowManager.LayoutParams? = null
    private var bubbleView: TextView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    private var browser: BrowserController? = null
    private var notes: NotesController? = null
    private var translate: TranslateController? = null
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
    private var fullscreenControls: LinearLayout? = null
    private var fullscreenExit: TextView? = null
    private var fullscreenMin: TextView? = null
    private var topBarRow: LinearLayout? = null
    private var modeSwitchRow: LinearLayout? = null
    private var textSizeButton: TextView? = null
    private var minimizeButton: TextView? = null
    private var closeButton: TextView? = null
    private var toolbarRow: LinearLayout? = null
    private var browserFullscreenMode = false
    private var browserFullscreenBar: LinearLayout? = null
    private var browserFullscreenClose: TextView? = null
    private var browserFullscreenMin: TextView? = null
    private var browserFullscreenExit: TextView? = null
    private var tabStripScroll: HorizontalScrollView? = null
    private var tabStrip: LinearLayout? = null
    private var desktopButton: TextView? = null
    private var textPanel: LinearLayout? = null
    private var textZoomLabel: TextView? = null
    private var autoTextButton: TextView? = null
    private var textPanelOpen = false
    private var browserStatusOverlay: FrameLayout? = null
    private var browserStatusTitle: TextView? = null
    private var browserStatusDetail: TextView? = null
    private var browserStatusRetry: TextView? = null
    private val modeButtons = LinkedHashMap<Mode, TextView>()
    private val topBarButtons = ArrayList<TextView>()
    private val panelButtons = ArrayList<TextView>()
    private val toolbarButtons = ArrayList<TextView>()
    private var overlayCard: LinearLayout? = null
    private var dragHandleView: TextView? = null
    private var resizeHandleView: TextView? = null
    private var fullscreenDragHandle: TextView? = null
    private var fullscreenResizeHandle: TextView? = null
    private var fullscreenDebugBadge: TextView? = null
    private var resizeModeButton: TextView? = null
    private var statusBoxView: LinearLayout? = null
    private var lastStatusTabId = -1L
    private var lastStatusLoading = false
    private var lastStatusError: String? = null
    private var appliedDark: Boolean = true
    private var lastChromeScaleFactor: Float = -1f

    private var audioPlaybackCallback: AudioManager.AudioPlaybackCallback? = null
    private var displayManager: DisplayManager? = null
    private var displayListener: DisplayManager.DisplayListener? = null
    private var screenReceiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    DiagLog.event("screen", "ACTION_SCREEN_OFF")
                    screenOn = false
                    updatePlaybackState()
                }
                Intent.ACTION_SCREEN_ON -> {
                    DiagLog.event("screen", "ACTION_SCREEN_ON")
                    screenOn = true
                    updatePlaybackState()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        DiagLog.event("service", "onCreate webview=${DiagLog.webViewVersion(this)}")
        isProcessRunning = true
        CrashLogger.install(applicationContext)
        appliedDark = SettingsStore.effectiveDark(this)
        Palette.applyTheme(appliedDark)
        SettingsStore.ensureZoomValuesInitialized(this)
        SettingsStore.migrateZoomDefaults(this)
        windowManager = getSystemService(WindowManager::class.java)
        geometry = OverlayGeometry(this)
        screenOn = getSystemService(PowerManager::class.java).isInteractive

        createNotificationChannel()
        startForegroundCompat()
        setupDisplayListener()
        registerScreenReceiver()
        registerAudioDiagnostics()
        FullscreenDiag.onUpdate = { text ->
            mainHandler.post { updateFullscreenDebugBadge(text) }
        }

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
                val controller = browser
                if (controller != null) controller.clearCache()
                else FloatingController.clearStandaloneCache(this)
            }
            FloatingController.ACTION_REFRESH -> {
                refreshFromSettings()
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
        syncThemeIfNeeded()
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
        FullscreenDiag.onUpdate = null
        isProcessRunning = false
        try {
            notes?.destroy()
        } catch (t: Throwable) {
            CrashLogger.log(this, "FloatingService.onDestroy.notes", t)
        }
        notes = null
        try {
            translate?.destroy()
        } catch (t: Throwable) {
            CrashLogger.log(this, "FloatingService.onDestroy.translate", t)
        }
        translate = null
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
            val am = getSystemService(AudioManager::class.java)
            val cb = audioPlaybackCallback
            if (am != null && cb != null) am.unregisterAudioPlaybackCallback(cb)
        } catch (_: Throwable) {
            // Ignore.
        }
        audioPlaybackCallback = null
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
            browser?.updateTextZoomForWidth(params.width)
            refreshTextZoomUi()
            browser?.start()
            browser?.postContentWidthRefresh()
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
            refreshModeAreas()
            browser?.updateTextZoomForWidth(params.width)
            refreshTextZoomUi()
            browser?.postContentWidthRefresh()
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
        // Native video fullscreen is kept alive while the window is in the bubble. Restoring the
        // window then returns to the same fullscreen state with Exit fullscreen + minimize controls.
        notes?.flushPending()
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

    /**
     * Long-press to move a floating control group inside its container. A normal tap still reaches
     * the original button, and dragging is clamped so the whole group always stays in the window.
     */
    private fun attachMoveWithinWindow(
        target: View,
        parent: ViewGroup,
        sources: List<View> = listOf(target)
    ) {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downRawX = 0f
        var downRawY = 0f
        var startTransX = 0f
        var startTransY = 0f
        var tracking = false
        var longPressed = false

        val longPress = Runnable {
            if (!tracking) return@Runnable
            longPressed = true
            target.alpha = 0.82f
            try {
                target.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            } catch (_: Throwable) {
                // Ignore.
            }
        }

        fun handleTouch(view: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startTransX = target.translationX
                    startTransY = target.translationY
                    tracking = true
                    longPressed = false
                    target.alpha = 1f
                    target.removeCallbacks(longPress)
                    view.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                    return false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!tracking) return false
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!longPressed) {
                        if (hypot(dx.toDouble(), dy.toDouble()) > slop.toDouble()) {
                            tracking = false
                            target.removeCallbacks(longPress)
                        }
                        return false
                    }
                    val minX = -target.left.toFloat()
                    val maxX = (parent.width - target.width - target.left)
                        .coerceAtLeast(0).toFloat()
                    val minY = -target.top.toFloat()
                    val maxY = (parent.height - target.height - target.top)
                        .coerceAtLeast(0).toFloat()
                    target.translationX = (startTransX + dx).coerceIn(minX, maxX)
                    target.translationY = (startTransY + dy).coerceIn(minY, maxY)
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!tracking && !longPressed) return false
                    view.removeCallbacks(longPress)
                    val consumed = longPressed
                    tracking = false
                    longPressed = false
                    target.alpha = 1f
                    if (consumed) clampMoveInsideWindow(target, parent)
                    return consumed
                }
                else -> return false
            }
        }

        for (source in sources) {
            source.setOnTouchListener { view, event -> handleTouch(view, event) }
        }
        parent.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            clampMoveInsideWindow(target, parent)
        }
    }

    private fun clampMoveInsideWindow(view: View, parent: ViewGroup) {
        if (parent.width <= 0 || parent.height <= 0) return
        val minX = -view.left.toFloat()
        val maxX = (parent.width - view.width - view.left).coerceAtLeast(0).toFloat()
        val minY = -view.top.toFloat()
        val maxY = (parent.height - view.height - view.top).coerceAtLeast(0).toFloat()
        view.translationX = view.translationX.coerceIn(minX, maxX)
        view.translationY = view.translationY.coerceIn(minY, maxY)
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
                    DiagResize.onDragStart()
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
                        applyResizeLayout(params)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        applyResizeLayout(params)
                        DiagResize.onDragEnd()
                        saveGeometryFromParams()
                        browser?.updateTextZoomForWidth(params.width)
                        refreshTextZoomUi()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun applyResizeLayout(params: WindowManager.LayoutParams) {
        rootView?.let { root ->
            try {
                windowManager.updateViewLayout(root, params)
            } catch (_: Throwable) {
                // Ignore.
            }
            // Window size is known now, but the WebView content area only has its new size after
            // this layout pass, so cap the YouTube width both immediately and after layout.
            browser?.refreshContentWidth()
            browser?.postContentWidthRefresh()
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

    fun currentWindowWidthPx(): Int {
        val width = mainParams?.width ?: 0
        return if (width > 0) width else screenSize().first
    }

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
        browser?.updateTextZoomForWidth(params.width)
        refreshTextZoomUi()
        browser?.postContentWidthRefresh()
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
        refreshChromeMetrics()
        refreshTextPanelVisibility()
        updateTabStripVisibility()
        toolbarRow?.requestLayout()
        browser?.postContentWidthRefresh()
    }

    private fun sx(baseDp: Int): Int = OverlayScale.px(this, baseDp)

    private fun ss(baseSp: Float): Float = OverlayScale.sp(baseSp)

    private fun refreshChromeMetrics() {
        val scaleFactor = OverlayScale.factor
        val scaleChanged = scaleFactor != lastChromeScaleFactor
        lastChromeScaleFactor = scaleFactor
        val top = topBarRow
        if (top != null) {
            val hPad = sx(2)
            top.setPadding(hPad, 0, hPad, 0)
            (top.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.height = sx(if (compactMode) 30 else 34)
                top.layoutParams = lp
            }
        }
        dragHandleView?.let { drag ->
            drag.textSize = ss(15f)
            (drag.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.width = sx(24)
                drag.layoutParams = lp
            }
        }
        fullscreenDragHandle?.let { drag ->
            drag.textSize = ss(15f)
            (drag.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                lp.width = sx(24)
                lp.height = sx(if (compactMode) 30 else 34)
                lp.leftMargin = sx(2)
                drag.layoutParams = lp
            }
        }
        modeSwitchRow?.let { row ->
            (row.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.width = 0
                lp.height = LinearLayout.LayoutParams.MATCH_PARENT
                lp.weight = 1f
                lp.setMargins(sx(1), sx(2), sx(2), sx(2))
                row.layoutParams = lp
            }
        }
        for (view in modeButtons.values) {
            view.textSize = ss(15f)
            (view.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                // The three icon tabs share all space up to the Aa button.
                lp.width = 0
                lp.height = LinearLayout.LayoutParams.MATCH_PARENT
                lp.weight = 1f
                val m = sx(1)
                lp.setMargins(m, 0, m, 0)
                view.layoutParams = lp
            }
        }
        fun sizeTopButton(button: TextView?, baseW: Int, endMarginDp: Int) {
            button ?: return
            button.textSize = ss(12.5f)
            val lp = button.layoutParams as? LinearLayout.LayoutParams ?: return
            lp.width = sx(baseW)
            lp.height = sx(25)
            val m = sx(1)
            lp.setMargins(m, 0, sx(endMarginDp), 0)
            button.layoutParams = lp
        }
        sizeTopButton(textSizeButton, 28, 1)
        sizeTopButton(minimizeButton, 26, 1)
        sizeTopButton(closeButton, 26, 0)

        textPanel?.let { panel ->
            val pad = sx(3)
            panel.setPadding(pad, 0, pad, 0)
            (panel.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.height = sx(28)
                panel.layoutParams = lp
            }
        }
        for (button in panelButtons) {
            button.textSize = ss(10f)
            (button.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.height = sx(23)
                val m = sx(1)
                lp.setMargins(m, 0, m, 0)
                button.layoutParams = lp
            }
        }
        textZoomLabel?.let { label ->
            label.textSize = ss(10.5f)
            (label.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.height = sx(23)
                lp.setMargins(0, 0, 0, 0)
                label.layoutParams = lp
            }
        }

        toolbarRow?.let { toolbar ->
            (toolbar.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.height = sx(if (compactMode) 25 else 30)
                toolbar.layoutParams = lp
            }
            val padH = sx(if (compactMode) 1 else 2)
            val padV = if (compactMode) 0 else sx(1)
            toolbar.setPadding(padH, padV, padH, padV)
            for (button in toolbarButtons) {
                button.textSize = ss(if (compactMode) 10f else 11f)
                (button.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                    val m = if (compactMode) 0 else sx(1)
                    lp.setMargins(m, 0, m, 0)
                    button.layoutParams = lp
                }
            }
        }
        tabStripScroll?.let { scroll ->
            (scroll.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.height = sx(26)
                scroll.layoutParams = lp
            }
        }
        tabStrip?.setPadding(sx(2), sx(1), sx(2), sx(1))

        statusBoxView?.let { box ->
            val px = sx(14)
            val py = sx(10)
            box.setPadding(px, py, px, py)
            (box.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                val m = sx(14)
                lp.setMargins(m, m, m, m)
                box.layoutParams = lp
            }
        }
        browserStatusTitle?.textSize = ss(12f)
        browserStatusDetail?.let { detail ->
            detail.textSize = ss(11f)
            detail.setPadding(0, sx(4), 0, sx(6))
        }
        browserStatusRetry?.let { retry ->
            retry.textSize = ss(11f)
            retry.setPadding(sx(12), sx(6), sx(12), sx(6))
        }

        resizeHandleView?.let { resize ->
            resize.textSize = ss(14f)
            val p = sx(3)
            resize.setPadding(p, p, p, p)
            (resize.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                val size = sx(28)
                lp.width = size
                lp.height = size
                resize.layoutParams = lp
            }
        }
        fullscreenResizeHandle?.let { resize ->
            resize.textSize = ss(14f)
            val p = sx(3)
            resize.setPadding(p, p, p, p)
            (resize.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                val size = sx(28)
                lp.width = size
                lp.height = size
                resize.layoutParams = lp
            }
        }
        fullscreenControls?.let { group ->
            val p = sx(4)
            group.setPadding(p, p, p, p)
            group.elevation = sx(6).toFloat()
            (group.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                val m = sx(8)
                lp.setMargins(m, m, m, m)
                group.layoutParams = lp
            }
        }
        fullscreenExit?.let { exit ->
            exit.textSize = ss(12f)
            exit.setPadding(sx(9), sx(6), sx(9), sx(6))
        }
        fullscreenMin?.let { min ->
            min.textSize = ss(13f)
            min.setPadding(sx(9), sx(6), sx(9), sx(6))
        }
        browserFullscreenBar?.let { bar ->
            val p = sx(4)
            bar.setPadding(p, p, p, p)
            bar.elevation = sx(6).toFloat()
            (bar.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                lp.setMargins(0, sx(8), sx(8), 0)
                bar.layoutParams = lp
            }
        }
        fun sizeBfButton(button: TextView?) {
            button ?: return
            button.textSize = ss(13f)
            button.setPadding(sx(9), sx(6), sx(9), sx(6))
            (button.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                val m = sx(2)
                lp.setMargins(m, 0, m, 0)
                button.layoutParams = lp
            }
        }
        sizeBfButton(browserFullscreenClose)
        sizeBfButton(browserFullscreenMin)
        sizeBfButton(browserFullscreenExit)
        if (browser != null && scaleChanged) refreshTabs()
    }

    private fun updateTabStripVisibility() {
        val tabCount = browser?.tabCount ?: 0
        tabStripScroll?.visibility =
            if (mode == Mode.BROWSER && !browserFullscreenMode && !compactMode && tabCount > 1) {
                View.VISIBLE
            } else {
                View.GONE
            }
    }

    private fun refreshTextPanelVisibility() {
        textPanel?.visibility =
            if (textPanelOpen && !compactMode && !browserFullscreenMode) View.VISIBLE else View.GONE
    }

    private fun toggleTextPanel() {
        textPanelOpen = !textPanelOpen
        refreshTextPanelVisibility()
        refreshTextZoomUi()
    }

    private fun adjustTextZoom(delta: Int) {
        browser?.adjustTextZoom(delta) ?: return
        refreshTextZoomUi()
    }

    private fun toggleAutoTextZoom() {
        val enabled = browser?.toggleAutoTextZoom() ?: return
        refreshTextZoomUi()
        showToast(
            if (enabled) "Auto zoom ON — window width onujayi scale"
            else "Auto zoom OFF — fixed zoom"
        )
    }

    private fun cycleResizeMode() {
        val next = SettingsStore.resizeMode(this).next()
        SettingsStore.setResizeMode(this, next)
        browser?.applyZoomMode()
        refreshTextZoomUi()
        showToast("Resize mode: ${next.label}")
    }

    private fun refreshResizeModeButton() {
        val current = SettingsStore.resizeMode(this)
        resizeModeButton?.let { button ->
            button.text = current.shortLabel
            button.contentDescription = "Resize mode: ${current.label}. Tap to change."
            button.setTextColor(Palette.OVERLAY_TEXT)
            button.background = roundedBg(Palette.OVERLAY_CHIP, 6f, Palette.ACCENT, 1f)
        }
    }

    private fun resetTextZoom() {
        browser?.resetTextZoom() ?: return
        refreshTextZoomUi()
    }

    private fun refreshTextZoomUi() {
        val controller = browser ?: return
        val mode = SettingsStore.resizeMode(this)
        val textZoom = controller.effectiveTextZoom()
        val elementZoom = controller.effectiveElementZoom()
        val uiZoom = controller.effectiveUiZoom()
        // Chrome text follows only the UI value; web modes never touch floating-window chrome.
        OverlayScale.updateForZoom(uiZoom)
        textZoomLabel?.text = if (mode == ResizeMode.UI) {
            "UI $uiZoom"
        } else {
            "T$textZoom W$elementZoom"
        }
        val auto = SettingsStore.autoTextZoom(this)
        autoTextButton?.text = if (auto) "Auto ON" else "Auto OFF"
        autoTextButton?.background = roundedBg(
            if (auto) Palette.ACCENT else Palette.OVERLAY_CHIP,
            6f
        )
        autoTextButton?.setTextColor(if (auto) Color.WHITE else Palette.OVERLAY_TEXT)
        notes?.applyUiZoom(uiZoom)
        translate?.applyZoom(textZoom, elementZoom)
        refreshChromeMetrics()
        refreshResizeModeButton()
    }

    private fun handleBrowserStatus(tabId: Long, loading: Boolean, error: String?) {
        val controller = browser ?: return
        if (controller.activeTabId != tabId) return
        lastStatusTabId = tabId
        lastStatusLoading = loading
        lastStatusError = error
        val overlay = browserStatusOverlay ?: return
        val title = browserStatusTitle ?: return
        val detail = browserStatusDetail ?: return
        val retry = browserStatusRetry ?: return
        when {
            error != null -> {
                overlay.visibility = View.VISIBLE
                overlay.setBackgroundColor(0x77000000)
                overlay.isClickable = true
                title.text = "Page load hoyni"
                title.setTextColor(Palette.WARN)
                detail.text = error
                detail.visibility = View.VISIBLE
                retry.visibility = View.VISIBLE
                retry.background = roundedBg(Palette.ACCENT, 8f)
                retry.setTextColor(Color.WHITE)
            }
            loading -> {
                overlay.visibility = View.VISIBLE
                overlay.setBackgroundColor(Color.TRANSPARENT)
                overlay.isClickable = false
                title.text = "Loading…"
                title.setTextColor(Palette.OVERLAY_TEXT)
                detail.visibility = View.GONE
                retry.visibility = View.GONE
            }
            else -> {
                overlay.visibility = View.GONE
                overlay.setBackgroundColor(Color.TRANSPARENT)
                overlay.isClickable = false
            }
        }
    }

    private fun syncThemeIfNeeded(): Boolean {
        val dark = SettingsStore.effectiveDark(this)
        if (dark == appliedDark) return false
        appliedDark = dark
        Palette.applyTheme(dark)
        applyOverlayTheme()
        return true
    }

    private fun refreshFromSettings() {
        syncThemeIfNeeded()
        browser?.refreshHomePages()
        browser?.refreshSiteSettings()
        refreshTextZoomUi()
        translate?.refreshLanguages()
    }

    private fun applyOverlayTheme() {
        overlayCard?.background = roundedBg(Palette.OVERLAY, 16f, Palette.STROKE, 1f)
        dragHandleView?.setTextColor(Palette.MUTED)
        resizeHandleView?.setTextColor(Palette.MUTED)
        fullscreenDragHandle?.setTextColor(Palette.MUTED)
        fullscreenResizeHandle?.setTextColor(Palette.MUTED)
        for (button in topBarButtons) {
            button.setTextColor(Palette.MUTED)
            button.background = roundedBg(Palette.OVERLAY_CHIP, 8f)
        }
        minimizeButton?.let { styleMinimizeButton(it) }
        closeButton?.let { styleCloseButton(it) }
        for (button in panelButtons) {
            button.setTextColor(Palette.OVERLAY_TEXT)
            button.background = roundedBg(Palette.OVERLAY_CHIP, 6f)
        }
        textZoomLabel?.setTextColor(Palette.MUTED)
        for (button in toolbarButtons) {
            button.setTextColor(Palette.OVERLAY_TEXT)
            button.background = roundedBg(Palette.OVERLAY_CHIP, 6f)
        }
        statusBoxView?.background = roundedBg(Palette.SURFACE, 12f, Palette.STROKE, 1f)
        browserStatusTitle?.setTextColor(if (lastStatusError != null) Palette.WARN else Palette.OVERLAY_TEXT)
        browserStatusDetail?.setTextColor(Palette.MUTED)
        browserStatusRetry?.background = roundedBg(Palette.ACCENT, 8f)
        browserStatusRetry?.setTextColor(Color.WHITE)
        fullscreenControls?.background = roundedBg(Palette.OVERLAY_BAR, 12f, Palette.STROKE, 1f)
        fullscreenExit?.setTextColor(Color.WHITE)
        fullscreenExit?.background = roundedBg(Palette.ACCENT, 8f)
        fullscreenMin?.setTextColor(0xFF1B1B1B.toInt())
        fullscreenMin?.background = roundedBg(0xFFFFC107.toInt(), 8f)
        browserFullscreenBar?.background = roundedBg(Palette.OVERLAY_BAR, 12f, Palette.STROKE, 1f)
        browserFullscreenClose?.setTextColor(Color.WHITE)
        browserFullscreenClose?.background = roundedBg(0xFFE53935.toInt(), 8f)
        browserFullscreenMin?.setTextColor(0xFF1B1B1B.toInt())
        browserFullscreenMin?.background = roundedBg(0xFFFFC107.toInt(), 8f)
        browserFullscreenExit?.setTextColor(Color.WHITE)
        browserFullscreenExit?.background = roundedBg(Palette.ACCENT, 8f)
        refreshModeButtons()
        refreshResizeModeButton()
        refreshTabs()
        notes?.refreshTheme()
        translate?.refreshTheme()
        browser?.refreshTheme()
        refreshTextZoomUi()
        bubbleView?.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Palette.MINT, Palette.ACCENT)
        ).apply {
            shape = GradientDrawable.OVAL
            setStroke(dp(2), 0x88FFFFFF.toInt())
        }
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

    private fun registerAudioDiagnostics() {
        try {
            val am = getSystemService(AudioManager::class.java) ?: return
            val callback = object : AudioManager.AudioPlaybackCallback() {
                override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
                    val summary = configs?.joinToString(",") { cfg ->
                        val attrs = cfg.audioAttributes
                        "usage=${attrs.usage} content=${attrs.contentType}"
                    } ?: "none"
                    DiagLog.event("audio-playback", "configs=[$summary] isMusicActive=${am.isMusicActive}")
                }
            }
            am.registerAudioPlaybackCallback(callback, mainHandler)
            audioPlaybackCallback = callback
            DiagLog.event("audio-playback", "callback registered isMusicActive=${am.isMusicActive}")
        } catch (t: Throwable) {
            DiagLog.event("audio-playback", "register failed: ${t.message}")
            CrashLogger.log(this, "FloatingService.registerAudioDiagnostics", t)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // UI
    // ---------------------------------------------------------------------------------------------

    private fun buildRoot(): FrameLayout {
        OverlayScale.reset()
        lastChromeScaleFactor = -1f
        modeButtons.clear()
        topBarButtons.clear()
        panelButtons.clear()
        toolbarButtons.clear()

        val root = ActionModeHost(this)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(Palette.OVERLAY, 16f, Palette.STROKE, 1f)
        }
        overlayCard = card
        root.addView(
            card,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // Compact top bar: drag handle, mode switch, text size, minimize, close.
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, dp(2), 0)
        }
        topBar.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(34))
        topBarRow = topBar
        val dragHandle = makeText("⠿", 15f, Palette.MUTED, bold = true).apply {
            gravity = Gravity.CENTER
            contentDescription = "Move window"
        }
        dragHandleView = dragHandle
        attachDrag(dragHandle)
        topBar.addView(dragHandle, LinearLayout.LayoutParams(dp(24), LinearLayout.LayoutParams.MATCH_PARENT))

        val modeSwitch = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        modeSwitch.layoutParams = LinearLayout.LayoutParams(
            0,
            LinearLayout.LayoutParams.MATCH_PARENT,
            1f
        ).apply {
            setMargins(dp(1), dp(2), dp(2), dp(2))
        }
        modeSwitchRow = modeSwitch
        for (m in Mode.values()) {
            val btn = makeText(m.icon, 15f, Palette.OVERLAY_TEXT, bold = true).apply {
                gravity = Gravity.CENTER
                contentDescription = m.label
                isClickable = true
                isFocusable = true
                setPadding(0, 0, 0, 0)
                setOnClickListener { setMode(m) }
            }
            modeSwitch.addView(
                btn,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                    setMargins(dp(1), 0, dp(1), 0)
                }
            )
            modeButtons[m] = btn
        }
        topBar.addView(modeSwitch)

        val textBtn = makeTopButton("Aa", "Text size").apply {
            setOnClickListener { toggleTextPanel() }
        }
        textSizeButton = textBtn
        val minBtn = makeTopButton("—", "Minimize to bubble").apply {
            setOnClickListener { minimizeToBubble() }
        }
        minimizeButton = minBtn
        val closeBtn = makeTopButton("✕", "Close floating window").apply {
            setOnClickListener { closeWindow() }
        }
        closeButton = closeBtn
        styleMinimizeButton(minBtn)
        styleCloseButton(closeBtn)
        topBarButtons.add(textBtn)
        topBarButtons.add(minBtn)
        topBarButtons.add(closeBtn)
        topBar.addView(textBtn, LinearLayout.LayoutParams(dp(28), dp(25)).apply {
            setMargins(dp(1), 0, dp(1), 0)
        })
        topBar.addView(minBtn, LinearLayout.LayoutParams(dp(26), dp(25)).apply {
            setMargins(dp(1), 0, dp(1), 0)
        })
        topBar.addView(closeBtn, LinearLayout.LayoutParams(dp(26), dp(25)).apply {
            setMargins(dp(1), 0, 0, 0)
        })
        card.addView(topBar)

        // Collapsible text-size panel (Aa).
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(3), 0, dp(3), 0)
            visibility = View.GONE
        }
        panel.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(28))
        textPanel = panel
        val minusBtn = makePanelButton("A−").apply {
            setOnClickListener { adjustTextZoom(-SettingsStore.textZoomStep(this@FloatingService)) }
        }
        textZoomLabel = makeText("100%", 10.5f, Palette.MUTED, bold = true).apply {
            gravity = Gravity.CENTER
        }
        val plusBtn = makePanelButton("A+").apply {
            setOnClickListener { adjustTextZoom(SettingsStore.textZoomStep(this@FloatingService)) }
        }
        val autoBtn = makePanelButton("Auto ON").apply { setOnClickListener { toggleAutoTextZoom() } }
        autoTextButton = autoBtn
        val modeBtn = makePanelButton(SettingsStore.resizeMode(this).shortLabel).apply {
            setOnClickListener { cycleResizeMode() }
        }
        resizeModeButton = modeBtn
        val resetBtn = makePanelButton("Reset").apply { setOnClickListener { resetTextZoom() } }
        panelButtons.add(minusBtn)
        panelButtons.add(plusBtn)
        panelButtons.add(autoBtn)
        panelButtons.add(modeBtn)
        panelButtons.add(resetBtn)
        panel.addView(minusBtn, LinearLayout.LayoutParams(0, dp(23), 0.75f).apply { setMargins(dp(1), 0, dp(1), 0) })
        panel.addView(textZoomLabel, LinearLayout.LayoutParams(0, dp(23), 1.5f))
        panel.addView(plusBtn, LinearLayout.LayoutParams(0, dp(23), 0.75f).apply { setMargins(dp(1), 0, dp(1), 0) })
        panel.addView(autoBtn, LinearLayout.LayoutParams(0, dp(23), 1.45f).apply { setMargins(dp(1), 0, dp(1), 0) })
        panel.addView(modeBtn, LinearLayout.LayoutParams(0, dp(23), 1.1f).apply { setMargins(dp(1), 0, dp(1), 0) })
        panel.addView(resetBtn, LinearLayout.LayoutParams(0, dp(23), 0.95f).apply { setMargins(dp(1), 0, dp(1), 0) })
        card.addView(panel)

        // Browser toolbar.
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(1), dp(2), dp(1))
        }
        toolbar.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(30))
        toolbarRow = toolbar
        val toolSpecs = listOf<Pair<String, () -> Unit>>(
            "◀" to { browser?.goBack() },
            "▶" to { browser?.goForward() },
            "⟳" to { browser?.reload() },
            "⌂" to { browser?.goHome() },
            "+" to { browser?.newTab() },
            "DT" to { browser?.toggleDesktop() },
            "Full" to { toggleBrowserFullscreen() }
        )
        toolSpecs.forEach { (label, action) ->
            val btn = makeToolButton(label).apply {
                setOnClickListener { action() }
                if (label == "Full") contentDescription = "Fullscreen webview inside window"
            }
            if (label == "DT") desktopButton = btn
            toolbarButtons.add(btn)
            toolbar.addView(
                btn,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                    setMargins(dp(1), 0, dp(1), 0)
                }
            )
        }
        card.addView(toolbar)

        // Compact tab strip (shown automatically once there are 2+ tabs).
        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }
        scroll.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(26))
        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(1), dp(2), dp(1))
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
        val webBox = WebContainer(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        bArea.addView(webBox)

        // Native loading/error overlay so a blank WebView is never just an unexplained black rectangle.
        val status = FrameLayout(this).apply {
            visibility = View.GONE
        }
        val statusBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = roundedBg(Palette.SURFACE, 12f, Palette.STROKE, 1f)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        statusBoxView = statusBox
        val statusTitle = makeText("Loading…", 12f, Palette.OVERLAY_TEXT, bold = true).apply {
            gravity = Gravity.CENTER
        }
        val statusDetail = makeText("", 11f, Palette.MUTED).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(6))
            visibility = View.GONE
        }
        val statusRetry = makeText("Retry", 11f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            background = roundedBg(Palette.ACCENT, 8f)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            setOnClickListener { browser?.retryActive() }
        }
        statusBox.addView(statusTitle)
        statusBox.addView(statusDetail)
        statusBox.addView(statusRetry)
        status.addView(
            statusBox,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            ).apply { setMargins(dp(14), dp(14), dp(14), dp(14)) }
        )
        bArea.addView(
            status,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        browserStatusOverlay = status
        browserStatusTitle = statusTitle
        browserStatusDetail = statusDetail
        browserStatusRetry = statusRetry

        browserArea = bArea
        webContainer = webBox
        host.addView(bArea)

        val nArea = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            visibility = View.GONE
        }
        val tArea = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            visibility = View.GONE
        }
        notesArea = nArea
        translateArea = tArea
        host.addView(nArea)
        host.addView(tArea)
        card.addView(host)
        notes = NotesController(this, nArea)
        translate = TranslateController(this, tArea)

        // Resize handle (below fullscreen video layer and browser fullscreen controls).
        val resize = makeText("◢", 14f, Palette.MUTED, bold = true).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            setPadding(dp(3), dp(3), dp(3), dp(3))
            contentDescription = "Resize window"
        }
        resizeHandleView = resize
        root.addView(
            resize,
            FrameLayout.LayoutParams(dp(28), dp(28), Gravity.BOTTOM or Gravity.END)
        )
        attachResize(resize)

        // Browser "webview fullscreen" overlay controls (only 3 buttons stay on top).
        val bfBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = roundedBg(Palette.OVERLAY_BAR, 12f, Palette.STROKE, 1f)
            elevation = dpF(6f)
            visibility = View.GONE
            isClickable = true
        }
        val bfClose = makeText("✕", 13f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            background = roundedBg(0xFFE53935.toInt(), 8f)
            setPadding(dp(9), dp(6), dp(9), dp(6))
            contentDescription = "Close floating window"
            isClickable = true
            isFocusable = true
            setOnClickListener {
                setBrowserFullscreen(false)
                closeWindow()
            }
        }
        val bfMin = makeText("—", 13f, 0xFF1B1B1B.toInt(), bold = true).apply {
            gravity = Gravity.CENTER
            background = roundedBg(0xFFFFC107.toInt(), 8f)
            setPadding(dp(9), dp(6), dp(9), dp(6))
            contentDescription = "Minimize to bubble"
            isClickable = true
            isFocusable = true
            setOnClickListener { minimizeToBubble() }
        }
        val bfExit = makeText("Exit", 13f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            background = roundedBg(Palette.ACCENT, 8f)
            setPadding(dp(9), dp(6), dp(9), dp(6))
            contentDescription = "Exit fullscreen webview mode"
            isClickable = true
            isFocusable = true
            setOnClickListener { setBrowserFullscreen(false) }
        }
        bfBar.addView(bfClose, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(dp(2), 0, dp(2), 0) })
        bfBar.addView(bfMin, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(dp(2), 0, dp(2), 0) })
        bfBar.addView(bfExit, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(dp(2), 0, dp(2), 0) })
        root.addView(
            bfBar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply {
                topMargin = dp(8)
                rightMargin = dp(8)
            }
        )
        browserFullscreenBar = bfBar
        browserFullscreenClose = bfClose
        browserFullscreenMin = bfMin
        browserFullscreenExit = bfExit
        // Hold anywhere on the bar (including its buttons) to drag the whole group.
        attachMoveWithinWindow(bfBar, root, listOf(bfBar, bfClose, bfMin, bfExit))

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
        // Exit-fullscreen and window-minimize live in one movable group while video fullscreen
        // is active, so both controls stay together and can still be dragged as before.
        val fullscreenActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = roundedBg(Palette.OVERLAY_BAR, 12f, Palette.STROKE, 1f)
            elevation = dpF(6f)
            visibility = View.GONE
            isClickable = true
        }
        val exit = makeText("Exit fullscreen", 12f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            background = roundedBg(Palette.ACCENT, 8f)
            setPadding(dp(9), dp(6), dp(9), dp(6))
            visibility = View.GONE
            contentDescription = "Exit fullscreen video"
            isClickable = true
            isFocusable = true
            setOnClickListener { browser?.exitFullscreen() }
        }
        val videoMin = makeText("—", 13f, 0xFF1B1B1B.toInt(), bold = true).apply {
            gravity = Gravity.CENTER
            background = roundedBg(0xFFFFC107.toInt(), 8f)
            setPadding(dp(9), dp(6), dp(9), dp(6))
            contentDescription = "Minimize to bubble"
            isClickable = true
            isFocusable = true
            setOnClickListener { minimizeToBubble() }
        }
        fullscreenActions.addView(exit, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(dp(2), 0, dp(2), 0) })
        fullscreenActions.addView(videoMin, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(dp(2), 0, dp(2), 0) })
        full.addView(
            fullscreenActions,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply { setMargins(dp(8), dp(8), dp(8), dp(8)) }
        )
        fullscreenLayer = full
        fullscreenControls = fullscreenActions
        fullscreenExit = exit
        fullscreenMin = videoMin
        // Hold anywhere on the video controls group to move it within the fullscreen layer.
        attachMoveWithinWindow(
            fullscreenActions,
            full,
            listOf(fullscreenActions, exit, videoMin)
        )
        // In-app fullscreen debug badge (native, unscaled). Shows the latest DOM/control/video
        // diagnostics; tap copies the full log. Hidden when not in video fullscreen.
        val fsBadge = makeText("FS debug", 8.5f, Color.WHITE).apply {
            setBackgroundColor(0x99000000.toInt())
            setPadding(dp(5), dp(3), dp(5), dp(3))
            setMaxWidth(dp(190))
            setLineSpacing(0f, 1.1f)
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            setOnClickListener { copyFullscreenDebugLog() }
        }
        full.addView(
            fsBadge,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ).apply {
                topMargin = dp(38)
                leftMargin = dp(4)
            }
        )
        fullscreenDebugBadge = fsBadge

        // Window move/resize controls stay available above both fullscreen layers. Their
        // positions are pinned to the window corners (not draggable) and match normal mode.
        val fsDrag = makeText("⠿", 15f, Palette.MUTED, bold = true).apply {
            gravity = Gravity.CENTER
            contentDescription = "Move window"
            visibility = View.GONE
        }
        fullscreenDragHandle = fsDrag
        root.addView(
            fsDrag,
            FrameLayout.LayoutParams(dp(24), dp(34), Gravity.TOP or Gravity.START).apply {
                leftMargin = dp(2)
            }
        )
        attachDrag(fsDrag)

        val fsResize = makeText("◢", 14f, Palette.MUTED, bold = true).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            setPadding(dp(3), dp(3), dp(3), dp(3))
            contentDescription = "Resize window"
            visibility = View.GONE
        }
        fullscreenResizeHandle = fsResize
        root.addView(
            fsResize,
            FrameLayout.LayoutParams(dp(28), dp(28), Gravity.BOTTOM or Gravity.END)
        )
        attachResize(fsResize)

        val controller = BrowserController(
            service = this,
            webContainer = webBox,
            fullscreenContainer = full,
            fullscreenExit = exit,
            onTabsChanged = { refreshTabs() },
            onToast = { message -> showToast(message) },
            onStatusChanged = { tabId, loading, error ->
                handleBrowserStatus(tabId, loading, error)
            },
            onSiteChanged = { refreshTextZoomUi() },
            onNativeFullscreenChanged = { refreshModeAreas() }
        )
        browser = controller

        refreshModeButtons()
        refreshModeAreas()
        refreshTextZoomUi()
        applyCompactMode()
        return root
    }

    private fun makeTopButton(label: String, description: String): TextView {
        return makeText(label, 12.5f, Palette.MUTED, bold = true).apply {
            gravity = Gravity.CENTER
            background = roundedBg(Palette.OVERLAY_CHIP, 8f)
            setPadding(0, 0, 0, 0)
            contentDescription = description
            isClickable = true
            isFocusable = true
        }
    }

    private fun makePanelButton(label: String): TextView {
        return makeText(label, 10f, Palette.OVERLAY_TEXT, bold = true).apply {
            gravity = Gravity.CENTER
            background = roundedBg(Palette.OVERLAY_CHIP, 6f)
            setPadding(0, 0, 0, 0)
            isClickable = true
            isFocusable = true
            maxLines = 1
        }
    }

    private fun makeToolButton(label: String): TextView {
        return makeText(label, 11f, Palette.OVERLAY_TEXT, bold = true).apply {
            gravity = Gravity.CENTER
            background = roundedBg(Palette.OVERLAY_CHIP, 6f)
            setPadding(0, 0, 0, 0)
            isClickable = true
            isFocusable = true
            maxLines = 1
        }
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
                background = roundedBg(if (active) Palette.ACCENT else Palette.OVERLAY_CHIP, 6f)
                setPadding(OverlayScale.px(this@FloatingService, 6), 0, OverlayScale.px(this@FloatingService, 1), 0)
                isClickable = true
                setOnClickListener { controller.selectTab(tab.id) }
            }
            val rawTitle = tab.title.ifBlank { SettingsStore.displayHost(tab.url) }
            val title = if (rawTitle.length > 12) rawTitle.take(11) + "…" else rawTitle
            val titleView = makeText(
                title,
                OverlayScale.sp(10f),
                if (active) Color.WHITE else Palette.MUTED,
                bold = active
            ).apply {
                maxLines = 1
                setPadding(0, 0, OverlayScale.px(this@FloatingService, 3), 0)
            }
            chip.addView(titleView)
            val close = makeText(
                "×",
                OverlayScale.sp(12f),
                if (active) Color.WHITE else Palette.MUTED,
                bold = true
            ).apply {
                gravity = Gravity.CENTER
                setPadding(
                    OverlayScale.px(this@FloatingService, 3),
                    0,
                    OverlayScale.px(this@FloatingService, 3),
                    0
                )
                contentDescription = "Close tab"
                setOnClickListener { controller.closeTab(tab.id) }
            }
            chip.addView(close)
            strip.addView(
                chip,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    OverlayScale.px(this, 21)
                ).apply {
                    val m = OverlayScale.px(this@FloatingService, 1)
                    setMargins(m, 0, m, 0)
                }
            )
        }
        val add = makeText("+", OverlayScale.sp(13f), Palette.MUTED, bold = true).apply {
            gravity = Gravity.CENTER
            background = roundedBg(Palette.OVERLAY_CHIP, 6f)
            contentDescription = "New tab"
            setOnClickListener { controller.newTab() }
        }
        strip.addView(
            add,
            LinearLayout.LayoutParams(
                OverlayScale.px(this, 24),
                OverlayScale.px(this, 21)
            ).apply {
                val m = OverlayScale.px(this@FloatingService, 2)
                setMargins(m, 0, m, 0)
            }
        )
        val desktop = desktopButton
        if (desktop != null) {
            val isDesktop = controller.desktopActive
            desktop.background = roundedBg(if (isDesktop) Palette.ACCENT else Palette.OVERLAY_CHIP, 6f)
            desktop.setTextColor(if (isDesktop) Color.WHITE else Palette.OVERLAY_TEXT)
        }
        updateTabStripVisibility()
    }

    private fun refreshModeButtons() {
        for ((m, view) in modeButtons) {
            val selected = m == mode
            view.background = roundedBg(if (selected) Palette.ACCENT else Palette.OVERLAY_CHIP, 8f)
            view.setTextColor(if (selected) Color.WHITE else Palette.MUTED)
        }
    }

    private fun updateFullscreenDebugBadge(log: String) {
        val badge = fullscreenDebugBadge ?: return
        val compact = FullscreenDiag.compact(log)
        badge.text = if (compact.isBlank()) "FS debug: no log" else compact
    }

    private fun copyFullscreenDebugLog() {
        val log = FullscreenDiag.read(this)
        if (log.isBlank()) {
            showToast("Kono fullscreen log nei")
            return
        }
        try {
            val clipboard = getSystemService(ClipboardManager::class.java)
            clipboard.setPrimaryClip(ClipData.newPlainText("Floating fullscreen log", log))
            showToast("Fullscreen log copy hoyeche (${log.length} chars)")
        } catch (_: Throwable) {
            showToast("Fullscreen log copy kora jayni")
        }
    }

    private fun refreshModeAreas() {
        val browserMode = mode == Mode.BROWSER
        val immersive = browserMode && browserFullscreenMode
        val showFullscreenWindowControls = browserMode && (browserFullscreenMode || browser?.isFullscreen == true)
        browserArea?.visibility = if (browserMode) View.VISIBLE else View.GONE
        notesArea?.visibility = if (mode == Mode.NOTES) View.VISIBLE else View.GONE
        translateArea?.visibility = if (mode == Mode.TRANSLATE) View.VISIBLE else View.GONE
        topBarRow?.visibility = if (immersive) View.GONE else View.VISIBLE
        resizeHandleView?.visibility = if (immersive) View.GONE else View.VISIBLE
        val videoFullscreen = browserMode && browser?.isFullscreen == true
        fullscreenControls?.visibility = if (videoFullscreen) View.VISIBLE else View.GONE
        fullscreenDebugBadge?.visibility = if (videoFullscreen) View.VISIBLE else View.GONE
        if (videoFullscreen) {
            val badge = fullscreenDebugBadge
            if (badge != null && badge.text.isNullOrBlank()) {
                updateFullscreenDebugBadge(FullscreenDiag.read(this))
            }
        }
        fullscreenDragHandle?.visibility = if (showFullscreenWindowControls) View.VISIBLE else View.GONE
        fullscreenResizeHandle?.visibility = if (showFullscreenWindowControls) View.VISIBLE else View.GONE
        toolbarRow?.visibility = if (browserMode && !browserFullscreenMode) View.VISIBLE else View.GONE
        browserFullscreenBar?.visibility = if (immersive) View.VISIBLE else View.GONE
        updateTabStripVisibility()
        refreshTextPanelVisibility()
    }

    private fun toggleBrowserFullscreen() {
        if (mode != Mode.BROWSER) return
        setBrowserFullscreen(!browserFullscreenMode)
    }

    private fun setBrowserFullscreen(enabled: Boolean) {
        if (browserFullscreenMode == enabled) return
        if (enabled) hideIme()
        browserFullscreenMode = enabled
        refreshModeAreas()
        // Toolbar/tab strip hide changes the content height, so the YouTube width cap must follow.
        browser?.postContentWidthRefresh()
    }

    private fun styleMinimizeButton(button: TextView) {
        button.setTextColor(0xFF1B1B1B.toInt())
        button.background = roundedBg(0xFFFFC107.toInt(), 8f)
    }

    private fun styleCloseButton(button: TextView) {
        button.setTextColor(Color.WHITE)
        button.background = roundedBg(0xFFE53935.toInt(), 8f)
    }

    private fun setMode(newMode: Mode) {
        if (mode == newMode) return
        val oldMode = mode
        if (oldMode == Mode.BROWSER && newMode != Mode.BROWSER) {
            browser?.exitFullscreen()
            browserFullscreenMode = false
        }
        if (oldMode == Mode.NOTES) notes?.onHidden()
        if (oldMode == Mode.TRANSLATE) translate?.onHidden()
        hideIme()
        mode = newMode
        refreshModeButtons()
        refreshModeAreas()
        refreshTextZoomUi()
        if (newMode == Mode.NOTES) notes?.onShown()
        if (newMode == Mode.TRANSLATE) translate?.onShown()
        updatePlaybackState()
    }

    private fun updatePlaybackState() {
        val browserShouldPlay = !minimized && screenOn && mode == Mode.BROWSER
        DiagLog.event("playback-state", "shouldPlay=$browserShouldPlay minimized=$minimized screenOn=$screenOn mode=$mode")
        browser?.let { if (browserShouldPlay) it.resumePlayback() else it.pausePlayback() }
        translate?.setActive(!minimized && screenOn && mode == Mode.TRANSLATE)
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
