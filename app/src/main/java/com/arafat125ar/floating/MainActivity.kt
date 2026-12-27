package com.arafat125ar.floating

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    companion object {
        private const val REQ_NOTIFICATIONS = 2001
    }

    private lateinit var statusTitle: TextView
    private lateinit var statusDetail: TextView
    private lateinit var toggleButton: TextView
    private lateinit var overlayStatus: TextView
    private lateinit var notifyStatus: TextView
    private lateinit var overlayButton: TextView
    private lateinit var notifyButton: TextView
    private lateinit var homeInput: EditText
    private lateinit var bookmarkList: LinearLayout
    private lateinit var bookmarkTitle: EditText
    private lateinit var bookmarkUrl: EditText
    private lateinit var crashInfo: TextView
    private var receiverRegistered = false

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == FloatingController.ACTION_STATE_CHANGED) {
                updateWindowStateUi()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLogger.install(applicationContext)

        val root = FrameLayout(this).apply { setBackgroundColor(Palette.BG) }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        root.addView(
            scroll,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(28))
        }
        scroll.addView(
            content,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )
        setContentView(root)
        // Must run after setContentView(): before the DecorView exists, PhoneWindow.getInsetsController() NPEs.
        configureSystemBars()

        root.setOnApplyWindowInsetsListener { _, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or
                        WindowInsets.Type.displayCutout() or
                        WindowInsets.Type.ime()
                )
                root.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                root.setPadding(
                    insets.systemWindowInsetLeft,
                    insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight,
                    insets.systemWindowInsetBottom
                )
            }
            insets
        }

        buildContent(content)
        updateWindowStateUi()
        refreshPermissionUi()
        refreshCrashInfo()
        renderBookmarks()
    }

    private fun configureSystemBars() {
        try {
            window.statusBarColor = Palette.BG
            window.navigationBarColor = Palette.BG
            if (Build.VERSION.SDK_INT >= 30) {
                window.decorView.windowInsetsController?.setSystemBarsAppearance(
                    0,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                )
            } else {
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility = 0
            }
        } catch (t: Throwable) {
            CrashLogger.log(this, "MainActivity.configureSystemBars", t)
        }
    }

    private fun buildContent(content: LinearLayout) {
        // Header.
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(6))
        }
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(
            makeText("Floating", 28f, Palette.TEXT, bold = true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        val stage = makeText("STAGE 1", 10f, Palette.MINT, bold = true).apply {
            gravity = Gravity.CENTER
            background = roundedBg(Palette.SURFACE_2, 8f, Palette.STROKE, 1f)
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        titleRow.addView(stage)
        header.addView(titleRow)
        addSpaced(
            header,
            makeText("Floating browser for Android • own overlay window", 13f, Palette.MUTED),
            4
        )
        content.addView(header)

        // On/off card.
        val statusCard = card()
        content.addView(statusCard)
        cardTitle(statusCard, "Floating window")
        statusTitle = makeText("OFF", 24f, Palette.MUTED, bold = true)
        statusCard.addView(statusTitle)
        statusDetail = makeText("", 13f, Palette.MUTED)
        addSpaced(statusCard, statusDetail, 6)
        toggleButton = primaryButton("Turn ON floating window")
        toggleButton.setOnClickListener { onToggleClicked() }
        addSpaced(statusCard, toggleButton, 14)

        // Setup & permissions card.
        val permCard = card()
        content.addView(permCard)
        cardTitle(permCard, "Setup & permissions")
        overlayStatus = makeText("", 13f, Palette.TEXT, bold = true)
        permCard.addView(overlayStatus)
        overlayButton = secondaryButton("Allow overlay")
        overlayButton.setOnClickListener { openOverlaySettings() }
        addSpaced(permCard, overlayButton, 8)
        notifyStatus = makeText("", 13f, Palette.TEXT, bold = true)
        addSpaced(permCard, notifyStatus, 14)
        notifyButton = secondaryButton("Allow notifications")
        notifyButton.setOnClickListener { onNotifyButton() }
        addSpaced(permCard, notifyButton, 8)

        val guidance = makeText(
            "HyperOS battery: App info > Battery saver > No restrictions, ebong Autostart on rakhun.\n" +
                "Restricted settings: sideloaded APK e notification/overlay block thakle App info > 3-dot menu > Allow restricted settings.",
            12f,
            Palette.MUTED
        ).apply {
            setLineSpacing(0f, 1.15f)
        }
        addSpaced(permCard, guidance, 14)

        val guidanceButtons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val appInfoBtn = secondaryButton("App info").apply {
            setOnClickListener { openAppDetails() }
        }
        val batteryBtn = secondaryButton("Battery settings").apply {
            setOnClickListener { openBatterySettings() }
        }
        guidanceButtons.addView(
            appInfoBtn,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, dp(4), 0)
            }
        )
        guidanceButtons.addView(
            batteryBtn,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(dp(4), 0, 0, 0)
            }
        )
        addSpaced(permCard, guidanceButtons, 10)

        // Browser & bookmarks card.
        val browserCard = card()
        content.addView(browserCard)
        cardTitle(browserCard, "Browser & bookmarks")
        browserCard.addView(
            makeText("Start page / bookmark homepage", 12f, Palette.MUTED, bold = true)
        )
        homeInput = makeInput("Optional URL (khali = bookmark homepage)", SettingsStore.homepage(this))
        addSpaced(browserCard, homeInput, 6)
        val saveHomeBtn = primaryButton("Save homepage").apply {
            setOnClickListener { saveHomepage() }
        }
        addSpaced(browserCard, saveHomeBtn, 8)

        addSpaced(
            browserCard,
            makeText("Bookmarks", 14f, Palette.TEXT, bold = true),
            18
        )
        bookmarkList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        addSpaced(browserCard, bookmarkList, 2)

        addSpaced(
            browserCard,
            makeText("Add bookmark", 12f, Palette.MUTED, bold = true),
            14
        )
        bookmarkTitle = makeInput("Title (optional)", "")
        addSpaced(browserCard, bookmarkTitle, 6)
        bookmarkUrl = makeInput("https://example.com", "")
        addSpaced(browserCard, bookmarkUrl, 6)
        val addBookmarkBtn = secondaryButton("Add bookmark").apply {
            setOnClickListener { addBookmark() }
        }
        addSpaced(browserCard, addBookmarkBtn, 8)

        // RAM & cache card.
        val memCard = card()
        content.addView(memCard)
        cardTitle(memCard, "RAM & cache")
        memCard.addView(
            makeText(
                "Floating window ON thakle shob tab er WebView load thake — tab switch korle destroy/reload hoy na. " +
                    "Beshi tab khula rakhle beshi RAM lagbe, tai darkar na hole tab bondho korun. " +
                    "Text size toolbar er Aa theke control korun; Auto ON thakle window width onujayi ±12% er bhitore controlled vabe scale hoy. " +
                    "Cache 80 MB er beshi hole auto-clear hoy, kintu cookie/login thake. Renderer crash hole tab auto-reload hoy.",
                12f,
                Palette.MUTED
            ).apply { setLineSpacing(0f, 1.15f) }
        )
        val clearCacheBtn = secondaryButton("Clear cache (login thakbe)").apply {
            setOnClickListener {
                FloatingController.requestClearCache(this@MainActivity)
                toast("Cache clear request pathano hoyeche")
            }
        }
        addSpaced(memCard, clearCacheBtn, 12)

        // Crash log card.
        val crashCard = card()
        content.addView(crashCard)
        cardTitle(crashCard, "Crash log")
        crashInfo = makeText("", 12f, Palette.MUTED)
        crashCard.addView(crashInfo)
        val crashButtons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val crashCopy = secondaryButton("Copy crash log").apply {
            setOnClickListener { copyCrashLog() }
        }
        val crashClear = secondaryButton("Clear log").apply {
            setOnClickListener {
                CrashLogger.clear(this@MainActivity)
                refreshCrashInfo()
                toast("Crash log clear hoyeche")
            }
        }
        crashButtons.addView(
            crashCopy,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, dp(4), 0)
            }
        )
        crashButtons.addView(
            crashClear,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(dp(4), 0, 0, 0)
            }
        )
        addSpaced(crashCard, crashButtons, 10)

        // Footer.
        val versionText = try {
            val info = packageManager.getPackageInfo(packageName, 0)
            "${info.versionName} (${info.versionCode})"
        } catch (_: Exception) {
            "?"
        }
        addSpaced(
            content,
            makeText("Floating $versionText • Built by GitHub Actions", 11f, Palette.MUTED).apply {
                gravity = Gravity.CENTER
            },
            18
        )
    }

    private fun makeInput(hintText: String, initial: String): EditText {
        return EditText(this).apply {
            hint = hintText
            setText(initial)
            setTextColor(Palette.TEXT)
            setHintTextColor(Palette.MUTED)
            textSize = 14f
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            background = roundedBg(Palette.SURFACE_2, 10f, Palette.STROKE, 1f)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
    }

    private fun addSpaced(
        parent: LinearLayout,
        view: View,
        topDp: Int,
        width: Int = LinearLayout.LayoutParams.MATCH_PARENT,
        height: Int = LinearLayout.LayoutParams.WRAP_CONTENT
    ) {
        parent.addView(
            view,
            LinearLayout.LayoutParams(width, height).apply { topMargin = dp(topDp) }
        )
    }

    private fun smallButton(label: String): TextView {
        return makeText(label, 11f, Palette.TEXT, bold = true).apply {
            gravity = Gravity.CENTER
            background = roundedBg(Palette.SURFACE, 8f, Palette.STROKE, 1f)
            setPadding(dp(9), dp(6), dp(9), dp(6))
            isClickable = true
            isFocusable = true
        }
    }

    // ---------------------------------------------------------------------------------------------
    // State UI
    // ---------------------------------------------------------------------------------------------

    private fun updateWindowStateUi() {
        val on = FloatingController.isOn(this)
        statusTitle.text = if (on) "ON" else "OFF"
        statusTitle.setTextColor(if (on) Palette.OK else Palette.MUTED)
        statusDetail.text = if (on) {
            "Floating window cholche. Quick Settings tile, app ar notification sync e ache."
        } else {
            "Off. Floating service completely stop ache, kono notification nei."
        }
        toggleButton.text = if (on) "Turn OFF floating window" else "Turn ON floating window"
        toggleButton.background = roundedBg(if (on) Palette.DANGER else Palette.ACCENT, 12f)
    }

    private fun onToggleClicked() {
        if (FloatingController.isOn(this)) {
            FloatingController.stop(this)
            updateWindowStateUi()
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            toast("Age overlay permission din")
            openOverlaySettings()
            return
        }
        if (!hasNotificationPermission()) {
            toast("Notification permission chara o window cholbe, kintu notification dekha jabe na")
        }
        val started = FloatingController.start(this)
        updateWindowStateUi()
        if (!started) toast("Floating window start kora jayni — crash log check korun")
    }

    private fun refreshPermissionUi() {
        val overlayOk = Settings.canDrawOverlays(this)
        overlayStatus.text = "Overlay permission: " + if (overlayOk) "Allowed" else "Missing"
        overlayStatus.setTextColor(if (overlayOk) Palette.OK else Palette.WARN)
        overlayButton.text = if (overlayOk) "Overlay settings" else "Allow overlay"

        val notifyOk = hasNotificationPermission()
        notifyStatus.text = "Notification permission: " + if (notifyOk) "Allowed" else "Missing"
        notifyStatus.setTextColor(if (notifyOk) Palette.OK else Palette.WARN)
        notifyButton.text = if (notifyOk) {
            "Notification settings"
        } else if (Build.VERSION.SDK_INT >= 33 && !SettingsStore.wasNotificationAsked(this)) {
            "Allow notifications"
        } else {
            "Open notification settings"
        }
    }

    private fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    }

    private fun onNotifyButton() {
        if (hasNotificationPermission()) {
            openNotificationSettings()
            return
        }
        if (Build.VERSION.SDK_INT >= 33 && !SettingsStore.wasNotificationAsked(this)) {
            SettingsStore.setNotificationAsked(this)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
        } else {
            openNotificationSettings()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_NOTIFICATIONS) {
            refreshPermissionUi()
            if (!hasNotificationPermission()) {
                toast("Notification permission denied — settings theke on korte parben")
            }
        }
    }

    private fun openOverlaySettings() {
        try {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (_: Throwable) {
            openAppDetails()
        }
    }

    private fun openNotificationSettings() {
        try {
            startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            )
        } catch (_: Throwable) {
            openAppDetails()
        }
    }

    private fun openAppDetails() {
        try {
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (_: Throwable) {
            toast("App info open kora jayni")
        }
    }

    private fun openBatterySettings() {
        try {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        } catch (_: Throwable) {
            openAppDetails()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Homepage + bookmarks
    // ---------------------------------------------------------------------------------------------

    private fun saveHomepage() {
        val raw = homeInput.text.toString().trim()
        if (raw.isEmpty()) {
            SettingsStore.setHomepage(this, "")
            homeInput.setText("")
            toast("Bookmark homepage set hoyeche")
            return
        }
        val url = SettingsStore.normalizeUrl(raw)
        if (url == null) {
            toast("Valid http/https URL din")
            return
        }
        SettingsStore.setHomepage(this, url)
        homeInput.setText(url)
        toast("Homepage save hoyeche")
    }

    private fun addBookmark() {
        val url = SettingsStore.normalizeUrl(bookmarkUrl.text.toString())
        if (url == null) {
            toast("Valid bookmark URL din")
            return
        }
        val title = bookmarkTitle.text.toString().trim().ifBlank {
            SettingsStore.displayHost(url)
        }
        SettingsStore.addBookmark(this, Bookmark(title, url))
        bookmarkTitle.setText("")
        bookmarkUrl.setText("")
        renderBookmarks()
        toast("Bookmark add hoyeche")
    }

    private fun renderBookmarks() {
        bookmarkList.removeAllViews()
        val bookmarks = SettingsStore.bookmarks(this)
        if (bookmarks.isEmpty()) {
            addSpaced(
                bookmarkList,
                makeText("Kono bookmark nei — niche theke add korun.", 12f, Palette.MUTED),
                6
            )
            return
        }
        for (bm in bookmarks) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundedBg(Palette.SURFACE_2, 10f, Palette.STROKE, 1f)
                setPadding(dp(10), dp(8), dp(6), dp(8))
            }
            val textCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            textCol.addView(
                makeText(bm.title.ifBlank { SettingsStore.displayHost(bm.url) }, 13f, Palette.TEXT, bold = true)
            )
            textCol.addView(makeText(SettingsStore.displayHost(bm.url), 11f, Palette.MUTED))
            row.addView(
                textCol,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(0, 0, dp(6), 0)
                }
            )
            val homeButton = smallButton("Home").apply {
                setOnClickListener {
                    SettingsStore.setHomepage(this@MainActivity, bm.url)
                    homeInput.setText(bm.url)
                    toast("Homepage set: ${bm.title}")
                }
            }
            val deleteButton = smallButton("Delete").apply {
                setOnClickListener {
                    SettingsStore.removeBookmark(this@MainActivity, bm)
                    renderBookmarks()
                    toast("Bookmark delete hoyeche")
                }
            }
            row.addView(
                homeButton,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
            row.addView(
                deleteButton,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(dp(4), 0, 0, 0) }
            )
            addSpaced(bookmarkList, row, 6)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Crash log
    // ---------------------------------------------------------------------------------------------

    private fun refreshCrashInfo() {
        val log = CrashLogger.read(this)
        if (log.isBlank()) {
            crashInfo.text = "Kono crash log save hoyni."
            crashInfo.setTextColor(Palette.MUTED)
        } else {
            crashInfo.text = "Saved crash log: ${log.length} characters"
            crashInfo.setTextColor(Palette.WARN)
        }
    }

    private fun copyCrashLog() {
        val log = CrashLogger.read(this)
        val text = if (log.isBlank()) "No crash log saved." else log
        try {
            val clipboard = getSystemService(ClipboardManager::class.java)
            clipboard.setPrimaryClip(ClipData.newPlainText("Floating crash log", text))
            toast(if (log.isBlank()) "Kono crash log nei — empty message copy hoyeche" else "Crash log copy hoyeche")
        } catch (_: Throwable) {
            toast("Crash log copy kora jayni")
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    // ---------------------------------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------------------------------

    override fun onStart() {
        super.onStart()
        if (!receiverRegistered) {
            val filter = IntentFilter(FloatingController.ACTION_STATE_CHANGED)
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(stateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(stateReceiver, filter)
            }
            receiverRegistered = true
        }
    }

    override fun onResume() {
        super.onResume()
        updateWindowStateUi()
        refreshPermissionUi()
        refreshCrashInfo()
    }

    override fun onStop() {
        super.onStop()
        if (receiverRegistered) {
            try {
                unregisterReceiver(stateReceiver)
            } catch (_: Throwable) {
                // Ignore.
            }
            receiverRegistered = false
        }
    }
}
