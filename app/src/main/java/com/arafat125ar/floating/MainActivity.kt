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
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.view.DragEvent
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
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
    private lateinit var siteTuningList: LinearLayout
    private lateinit var bookmarkTitle: EditText
    private lateinit var bookmarkUrl: EditText
    private lateinit var crashInfo: TextView
    private lateinit var sourceSpinner: Spinner
    private lateinit var targetSpinner: Spinner
    private lateinit var zoomStepInput: EditText
    private var suppressLanguageEvents = false
    private var appliedDark = true
    private var receiverRegistered = false

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == FloatingController.ACTION_STATE_CHANGED) {
                updateWindowStateUi()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        appliedDark = SettingsStore.effectiveDark(this)
        setTheme(if (appliedDark) R.style.AppThemeDark else R.style.AppThemeLight)
        Palette.applyTheme(appliedDark)
        super.onCreate(savedInstanceState)
        CrashLogger.install(applicationContext)
        SettingsStore.migrateDefaultBookmarks(this)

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
            val lightBars = !Palette.isDark
            if (Build.VERSION.SDK_INT >= 30) {
                val appearance = if (lightBars) {
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                } else {
                    0
                }
                window.decorView.windowInsetsController?.setSystemBarsAppearance(
                    appearance,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                )
            } else {
                @Suppress("DEPRECATION")
                val flags = if (lightBars) {
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                        (if (Build.VERSION.SDK_INT >= 27) View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0)
                } else {
                    0
                }
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility = flags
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
        val stage = makeText("STAGE 2", 10f, Palette.MINT, bold = true).apply {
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
        addSpaced(
            permCard,
            makeText(
                "Android System nijei \"Floating is displaying over other apps\" notification dekhay (overlay permission er jonno). " +
                    "App theke ota bondho kora jay na — Android System > Notifications theke \"Display over other apps\" channel off korle sudhu Floating er notification thakbe.",
                12f,
                Palette.MUTED
            ).apply { setLineSpacing(0f, 1.15f) },
            12
        )
        val sysNotifyBtn = secondaryButton("Android System notifications").apply {
            setOnClickListener { openAndroidSystemNotificationSettings() }
        }
        addSpaced(permCard, sysNotifyBtn, 6)

        // Appearance card.
        val appearanceCard = card()
        content.addView(appearanceCard)
        cardTitle(appearanceCard, "Appearance")
        appearanceCard.addView(
            makeText(
                "App theme (dark / light / system). Browsing page o best-effort sync hobe.",
                12f,
                Palette.MUTED
            )
        )
        val themeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val currentTheme = SettingsStore.theme(this)
        val themeOptions = listOf(
            SettingsStore.THEME_SYSTEM to "System",
            SettingsStore.THEME_DARK to "Dark",
            SettingsStore.THEME_LIGHT to "Light"
        )
        for ((index, option) in themeOptions.withIndex()) {
            val value = option.first
            val label = option.second
            val selected = currentTheme == value
            val btn = if (selected) primaryButton(label) else secondaryButton(label)
            btn.setOnClickListener {
                if (SettingsStore.theme(this@MainActivity) != value) {
                    SettingsStore.setTheme(this@MainActivity, value)
                    val dark = SettingsStore.effectiveDark(this@MainActivity)
                    appliedDark = dark
                    Palette.applyTheme(dark)
                    FloatingController.refreshRunning(this@MainActivity)
                    toast("Theme: $label")
                    recreate()
                }
            }
            themeRow.addView(
                btn,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(
                        if (index == 0) 0 else dp(4),
                        0,
                        if (index == 2) 0 else dp(4),
                        0
                    )
                }
            )
        }
        addSpaced(appearanceCard, themeRow, 10)
        addSpaced(
            appearanceCard,
            makeText(
                "Text size step (Aa panel er A− / A+ step, default 5%)",
                12f,
                Palette.MUTED,
                bold = true
            ),
            16
        )
        val stepRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        zoomStepInput = EditText(this).apply {
            hint = "5"
            setText(SettingsStore.textZoomStep(this@MainActivity).toString())
            setTextColor(Palette.TEXT)
            setHintTextColor(Palette.MUTED)
            textSize = 14f
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_NUMBER
            background = roundedBg(Palette.SURFACE_2, 10f, Palette.STROKE, 1f)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        stepRow.addView(
            zoomStepInput,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        val saveStepBtn = secondaryButton("Save step").apply {
            setOnClickListener { saveTextZoomStep() }
        }
        stepRow.addView(
            saveStepBtn,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(8), 0, 0, 0) }
        )
        addSpaced(appearanceCard, stepRow, 8)
        appearanceCard.addView(
            makeText(
                "Step 1–50% er moddhe jekono value hote pare. Text size onek niche (base 30% porjonto) " +
                    "ba onek upore (base 300% porjonto) neya jabe. Auto ON thakle window width onujayi zoom scale hoy (Auto OFF e fixed zoom); button-ta tap korlei ON/OFF sathe sathe apply hoy. " +
                    "Aa panel er mode button 4-ta mode cycle kore: T+W = webpage er text + onno element (button/image/layout) ek sathe, T = webpage er shudhu text, W = webpage er shudhu onno element (text same), UI = shudhu floating window / Notes er text. " +
                    "Web mode gulote (T+W/T/W) floating window er top bar, toolbar ba onno UI scale hoy na. UI mode e text, padding, margin ar button box ek sathe ek e factor e scale hoy, tai puro floating window ar Notes ekta unit hisebe controllable thake. Aa label e T = web text, W = web element, UI = UI scale alada dekhay. Mode switch korle kono value change hoy na. " +
                    "Prottek site er T/W value alada save hoy — oi site e abar ashle shesh value-ta-i apply hoy. UI mode shob site e common.",
                11f,
                Palette.MUTED
            ).apply { setLineSpacing(0f, 1.15f) }
        )
        addSpaced(
            appearanceCard,
            makeText(
                "Per-site T/W zoom reset: prottek site er saved T/W zoom override clear korbe, " +
                    "abar global default T/W use hobe. UI zoom global — eta clear hoy na, " +
                    "ar Per-site tuning er Floor/Hold change hoy na.",
                11f,
                Palette.MUTED
            ).apply { setLineSpacing(0f, 1.15f) },
            14
        )
        val clearZoomOverrides = secondaryButton("Clear all site T/W zoom overrides").apply {
            setOnClickListener {
                SettingsStore.clearAllSiteZoomOverrides(this@MainActivity)
                FloatingController.refreshRunning(this@MainActivity)
                toast("Shob site er T/W zoom override clear — global default T/W active")
            }
        }
        addSpaced(appearanceCard, clearZoomOverrides, 8)

        // Minimize-bubble appearance card.
        val bubbleCard = card()
        content.addView(bubbleCard)
        cardTitle(bubbleCard, "Minimize bubble")
        val bubbleCurrent = SettingsStore.bubbleAppearance(this)
        bubbleCard.addView(
            makeText(
                "Window minimize korle je gol \"F\" bubble dekhay, tar size, opacity ar label " +
                    "eikhane set korun. Save korle sathe sathe apply hobe. " +
                    "Size ${SettingsStore.BUBBLE_SIZE_MIN}–${SettingsStore.BUBBLE_SIZE_MAX} dp, " +
                    "opacity ${SettingsStore.BUBBLE_OPACITY_MIN}–${SettingsStore.BUBBLE_OPACITY_MAX}%.",
                12f,
                Palette.MUTED
            ).apply { setLineSpacing(0f, 1.15f) }
        )

        val bubblePreviewBox = FrameLayout(this).apply {
            background = roundedBg(Palette.SURFACE_2, 14f, Palette.STROKE, 1f)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        val bubblePreview = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            background = bubbleBackground()
            elevation = dpF(5f)
        }
        bubblePreviewBox.addView(
            bubblePreview,
            FrameLayout.LayoutParams(
                dp(bubbleCurrent.sizeDp),
                dp(bubbleCurrent.sizeDp),
                Gravity.CENTER
            )
        )
        addSpaced(
            bubbleCard,
            bubblePreviewBox,
            10,
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(122)
        )

        val bubbleSizeInput = makeNumberInput(bubbleCurrent.sizeDp).apply {
            filters = arrayOf(InputFilter.LengthFilter(2))
        }
        val bubbleSizeSeek = SeekBar(this).apply {
            max = SettingsStore.BUBBLE_SIZE_MAX - SettingsStore.BUBBLE_SIZE_MIN
            progress = bubbleCurrent.sizeDp - SettingsStore.BUBBLE_SIZE_MIN
            contentDescription = "Bubble size"
        }
        val bubbleOpacityInput = makeNumberInput(bubbleCurrent.opacityPct).apply {
            filters = arrayOf(InputFilter.LengthFilter(3))
        }
        val bubbleOpacitySeek = SeekBar(this).apply {
            max = SettingsStore.BUBBLE_OPACITY_MAX - SettingsStore.BUBBLE_OPACITY_MIN
            progress = bubbleCurrent.opacityPct - SettingsStore.BUBBLE_OPACITY_MIN
            contentDescription = "Bubble opacity"
        }
        val bubbleLabelInput = EditText(this).apply {
            setText(bubbleCurrent.label)
            setTextColor(Palette.TEXT)
            hint = SettingsStore.BUBBLE_LABEL_DEFAULT
            setHintTextColor(Palette.MUTED)
            textSize = 14f
            setSingleLine(true)
            filters = arrayOf(InputFilter.LengthFilter(SettingsStore.BUBBLE_LABEL_MAX_CHARS))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            background = roundedBg(Palette.SURFACE_2, 10f, Palette.STROKE, 1f)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }

        fun bubbleSizeValue(): Int =
            (bubbleSizeInput.text.toString().toIntOrNull() ?: bubbleCurrent.sizeDp)
                .coerceIn(SettingsStore.BUBBLE_SIZE_MIN, SettingsStore.BUBBLE_SIZE_MAX)

        fun bubbleOpacityValue(): Int =
            (bubbleOpacityInput.text.toString().toIntOrNull() ?: bubbleCurrent.opacityPct)
                .coerceIn(SettingsStore.BUBBLE_OPACITY_MIN, SettingsStore.BUBBLE_OPACITY_MAX)

        fun bubbleLabelValue(): String =
            bubbleLabelInput.text.toString().trim()
                .ifEmpty { SettingsStore.BUBBLE_LABEL_DEFAULT }
                .take(SettingsStore.BUBBLE_LABEL_MAX_CHARS)

        fun refreshBubblePreview() {
            val sizeDp = bubbleSizeValue()
            val label = bubbleLabelValue()
            val layout = bubblePreview.layoutParams as FrameLayout.LayoutParams
            layout.width = dp(sizeDp)
            layout.height = dp(sizeDp)
            bubblePreview.layoutParams = layout
            bubblePreview.text = label
            bubblePreview.textSize = bubbleTextSizeSp(sizeDp, label)
            bubblePreview.alpha = bubbleOpacityValue() / 100f
            bubblePreview.background = bubbleBackground()
        }

        fun syncBubbleControls(sizeDp: Int, opacityPct: Int, label: String) {
            bubbleSizeInput.setText(sizeDp.toString())
            bubbleSizeSeek.progress = sizeDp - SettingsStore.BUBBLE_SIZE_MIN
            bubbleOpacityInput.setText(opacityPct.toString())
            bubbleOpacitySeek.progress = opacityPct - SettingsStore.BUBBLE_OPACITY_MIN
            bubbleLabelInput.setText(label)
            refreshBubblePreview()
        }

        bubbleSizeSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                bubbleSizeInput.setText((SettingsStore.BUBBLE_SIZE_MIN + progress).toString())
                refreshBubblePreview()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                refreshBubblePreview()
            }
        })
        bubbleOpacitySeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                bubbleOpacityInput.setText((SettingsStore.BUBBLE_OPACITY_MIN + progress).toString())
                refreshBubblePreview()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                refreshBubblePreview()
            }
        })

        val bubbleSizeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        bubbleSizeRow.addView(
            makeText("Size", 12f, Palette.MUTED, bold = true),
            LinearLayout.LayoutParams(dp(58), LinearLayout.LayoutParams.WRAP_CONTENT)
        )
        bubbleSizeRow.addView(
            bubbleSizeInput,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        bubbleSizeRow.addView(
            makeText("dp", 12f, Palette.MUTED, bold = true),
            LinearLayout.LayoutParams(dp(28), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = dp(8)
            }
        )
        bubbleSizeInput.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                val value = bubbleSizeValue()
                bubbleSizeInput.setText(value.toString())
                bubbleSizeSeek.progress = value - SettingsStore.BUBBLE_SIZE_MIN
                refreshBubblePreview()
            }
        }
        addSpaced(bubbleCard, bubbleSizeRow, 12)
        addSpaced(bubbleCard, bubbleSizeSeek, 0)

        val bubbleOpacityRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        bubbleOpacityRow.addView(
            makeText("Opacity", 12f, Palette.MUTED, bold = true),
            LinearLayout.LayoutParams(dp(70), LinearLayout.LayoutParams.WRAP_CONTENT)
        )
        bubbleOpacityRow.addView(
            bubbleOpacityInput,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        bubbleOpacityRow.addView(
            makeText("%", 12f, Palette.MUTED, bold = true),
            LinearLayout.LayoutParams(dp(28), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = dp(8)
            }
        )
        bubbleOpacityInput.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                val value = bubbleOpacityValue()
                bubbleOpacityInput.setText(value.toString())
                bubbleOpacitySeek.progress = value - SettingsStore.BUBBLE_OPACITY_MIN
                refreshBubblePreview()
            }
        }
        addSpaced(bubbleCard, bubbleOpacityRow, 10)
        addSpaced(bubbleCard, bubbleOpacitySeek, 0)

        val bubbleLabelRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        bubbleLabelRow.addView(
            makeText("Label", 12f, Palette.MUTED, bold = true),
            LinearLayout.LayoutParams(dp(58), LinearLayout.LayoutParams.WRAP_CONTENT)
        )
        bubbleLabelRow.addView(
            bubbleLabelInput,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        addSpaced(bubbleCard, bubbleLabelRow, 10)
        bubbleLabelInput.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) refreshBubblePreview()
        }
        bubbleLabelInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                refreshBubblePreview()
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })

        val bubbleButtons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val saveBubble = primaryButton("Save bubble").apply {
            setOnClickListener {
                val size = bubbleSizeValue()
                val opacity = bubbleOpacityValue()
                val label = bubbleLabelValue()
                val saved = SettingsStore.BubbleAppearance(size, opacity, label).normalized()
                SettingsStore.setBubbleAppearance(this@MainActivity, saved)
                syncBubbleControls(saved.sizeDp, saved.opacityPct, saved.label)
                FloatingController.refreshRunning(this@MainActivity)
                toast("Bubble: ${saved.sizeDp} dp, ${saved.opacityPct}%, label ${saved.label}")
            }
        }
        val resetBubble = secondaryButton("Reset bubble").apply {
            setOnClickListener {
                SettingsStore.resetBubbleAppearance(this@MainActivity)
                val fresh = SettingsStore.bubbleAppearance(this@MainActivity)
                syncBubbleControls(fresh.sizeDp, fresh.opacityPct, fresh.label)
                FloatingController.refreshRunning(this@MainActivity)
                toast("Bubble default e reset — ${fresh.sizeDp} dp, ${fresh.opacityPct}%")
            }
        }
        bubbleButtons.addView(
            saveBubble,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, dp(4), 0)
            }
        )
        bubbleButtons.addView(
            resetBubble,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(dp(4), 0, 0, 0)
            }
        )
        addSpaced(bubbleCard, bubbleButtons, 12)
        bubbleCard.addView(
            makeText(
                "Preview upore; Save na kora porjonto asol bubble bad jabe na. " +
                    "Label 2 character porjonto (khali hole F).",
                11f,
                Palette.MUTED
            ).apply { setLineSpacing(0f, 1.15f) }
        )
        refreshBubblePreview()

        // YouTube.com default video settings card.
        val ytCard = card()
        content.addView(ytCard)
        cardTitle(ytCard, "YouTube.com default video settings")
        ytCard.addView(
            makeText(
                "Ei default gulo prottekbar YouTube.com visit korle apply hobe (onno site e na). " +
                    "Speed, quality/resolution, captions ar autoplay ekhane set korun. " +
                    "Ekta tab er video player theke speed change korle oi tab er jonno shei speed mone thake " +
                    "ebong app default speed ke shudhu oi tab e override kore — app settings er default change hoy na. " +
                    "Video settings theke kono speed set na thakle app default speed apply hobe. " +
                    "Window minimize kore abar kholleo speed thik thakbe.",
                12f,
                Palette.MUTED
            ).apply { setLineSpacing(0f, 1.15f) }
        )
        val ytCurrent = SettingsStore.youtubeDefaults(this)

        val ytSpeedLabels = SettingsStore.YT_SPEED_OPTIONS.map { formatYoutubeSpeed(it) }
        val ytSpeedSpinner = makeLanguageSpinner(ytSpeedLabels)
        val ytSpeedIndex = SettingsStore.YT_SPEED_OPTIONS.indexOfFirst {
            kotlin.math.abs(it - ytCurrent.speed) < 0.001f
        }.coerceAtLeast(0)
        ytSpeedSpinner.setSelection(ytSpeedIndex, false)
        ytSpeedSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position !in SettingsStore.YT_SPEED_OPTIONS.indices) return
                val speed = SettingsStore.YT_SPEED_OPTIONS[position]
                val cur = SettingsStore.youtubeDefaults(this@MainActivity)
                if (kotlin.math.abs(cur.speed - speed) < 0.001f) return
                SettingsStore.setYoutubeDefaults(this@MainActivity, cur.copy(speed = speed))
                FloatingController.refreshRunning(this@MainActivity)
                toast("YouTube default speed: ${formatYoutubeSpeed(speed)}")
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        addLanguageRow(ytCard, "Speed", ytSpeedSpinner, 12)

        val ytQualityLabels = SettingsStore.YT_QUALITY_OPTIONS.map { it.second }
        val ytQualitySpinner = makeLanguageSpinner(ytQualityLabels)
        val ytQualityIndex = SettingsStore.YT_QUALITY_OPTIONS.indexOfFirst {
            it.first == ytCurrent.quality
        }.coerceAtLeast(0)
        ytQualitySpinner.setSelection(ytQualityIndex, false)
        ytQualitySpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position !in SettingsStore.YT_QUALITY_OPTIONS.indices) return
                val option = SettingsStore.YT_QUALITY_OPTIONS[position]
                val cur = SettingsStore.youtubeDefaults(this@MainActivity)
                if (cur.quality == option.first) return
                SettingsStore.setYoutubeDefaults(this@MainActivity, cur.copy(quality = option.first))
                FloatingController.refreshRunning(this@MainActivity)
                toast("YouTube default quality: ${option.second}")
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        addLanguageRow(ytCard, "Quality", ytQualitySpinner, 8)

        val ytCaptionLabels = SettingsStore.YT_TOGGLE_OPTIONS.map { it.second }
        val ytCaptionSpinner = makeLanguageSpinner(ytCaptionLabels)
        val ytCaptionIndex = SettingsStore.YT_TOGGLE_OPTIONS.indexOfFirst {
            it.first == ytCurrent.captions
        }.coerceAtLeast(0)
        ytCaptionSpinner.setSelection(ytCaptionIndex, false)
        ytCaptionSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position !in SettingsStore.YT_TOGGLE_OPTIONS.indices) return
                val option = SettingsStore.YT_TOGGLE_OPTIONS[position]
                val cur = SettingsStore.youtubeDefaults(this@MainActivity)
                if (cur.captions == option.first) return
                SettingsStore.setYoutubeDefaults(this@MainActivity, cur.copy(captions = option.first))
                FloatingController.refreshRunning(this@MainActivity)
                toast("YouTube default captions: ${option.second}")
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        addLanguageRow(ytCard, "Captions", ytCaptionSpinner, 8)

        val ytAutoplaySpinner = makeLanguageSpinner(ytCaptionLabels)
        val ytAutoplayIndex = SettingsStore.YT_TOGGLE_OPTIONS.indexOfFirst {
            it.first == ytCurrent.autoplay
        }.coerceAtLeast(0)
        ytAutoplaySpinner.setSelection(ytAutoplayIndex, false)
        ytAutoplaySpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position !in SettingsStore.YT_TOGGLE_OPTIONS.indices) return
                val option = SettingsStore.YT_TOGGLE_OPTIONS[position]
                val cur = SettingsStore.youtubeDefaults(this@MainActivity)
                if (cur.autoplay == option.first) return
                SettingsStore.setYoutubeDefaults(this@MainActivity, cur.copy(autoplay = option.first))
                FloatingController.refreshRunning(this@MainActivity)
                toast("YouTube default autoplay: ${option.second}")
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        addLanguageRow(ytCard, "Autoplay", ytAutoplaySpinner, 8)

        addSpaced(
            ytCard,
            makeText(
                "Default (site) mane YouTube nijei decide korbe. Quality option current video te na thakle " +
                    "YouTube er available best quality use hobe. Caption/autoplay YouTube nijei mone rakhe, " +
                    "tai shudhu speed-i per-tab track kora hoy.",
                11f,
                Palette.MUTED
            ).apply { setLineSpacing(0f, 1.15f) },
            10
        )
        val resetYtBtn = secondaryButton("Reset YouTube defaults (1x, Auto, Site)").apply {
            setOnClickListener {
                SettingsStore.resetYoutubeDefaults(this@MainActivity)
                FloatingController.refreshRunning(this@MainActivity)
                toast("YouTube defaults reset hoyeche")
                recreate()
            }
        }
        addSpaced(ytCard, resetYtBtn, 10)

        // Per-site tuning card (synchronised with the bookmark list).
        val siteCard = card()
        content.addView(siteCard)
        cardTitle(siteCard, "Per-site tuning")
        siteCard.addView(
            makeText(
                "Browser & bookmarks section er bookmark kora site gulo ekhane automatically ashe. " +
                    "Bookmark kora na thakleo shob site default 420 / 450 viewport floor e chole; " +
                    "bookmarked site er jonno ei card theke ON/OFF, Floor ar Hold control kora jay. " +
                    "Floor = je height theke scale shuru, Hold = scale chere deyar height. Default 420 / 450. " +
                    "YouTube fullscreen-safe fixed 420 / 450 rakha hoyeche.",
                12f,
                Palette.MUTED
            ).apply { setLineSpacing(0f, 1.15f) }
        )
        siteTuningList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        addSpaced(siteCard, siteTuningList, 2)
        addSpaced(
            siteCard,
            makeText(
                "Per-site tuning reset: shob bookmark site er saved ON/OFF, Floor ar Hold clear kore " +
                    "abar default ON, 420 / 450 e ferabe. T/W zoom override clear hoy na — " +
                    "tar jonno Appearance section er button.",
                11f,
                Palette.MUTED
            ).apply { setLineSpacing(0f, 1.15f) },
            16
        )
        val clearTuning = secondaryButton("Clear all per-site tuning").apply {
            setOnClickListener {
                SettingsStore.clearAllSiteViewports(this@MainActivity)
                FloatingController.refreshRunning(this@MainActivity)
                toast("Shob per-site tuning reset — default ON, 420 / 450")
                renderSiteTuning()
            }
        }
        addSpaced(siteCard, clearTuning, 8)

        // Translate languages card.
        val langCard = card()
        content.addView(langCard)
        cardTitle(langCard, "Translate languages")
        langCard.addView(
            makeText("Source ar target language — Translate tab e use hobe.", 12f, Palette.MUTED)
        )
        sourceSpinner = makeLanguageSpinner(Languages.source.map { it.name })
        targetSpinner = makeLanguageSpinner(Languages.target.map { it.name })
        val sourceCodes = Languages.source.map { it.code }
        val targetCodes = Languages.target.map { it.code }
        sourceSpinner.setSelection(
            sourceCodes.indexOf(SettingsStore.sourceLang(this)).coerceAtLeast(0),
            false
        )
        targetSpinner.setSelection(
            targetCodes.indexOf(SettingsStore.targetLang(this)).coerceAtLeast(0),
            false
        )
        sourceSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (suppressLanguageEvents) return
                val source = sourceCodes[position]
                var target = SettingsStore.targetLang(this@MainActivity)
                if (source != Languages.AUTO && source == target) {
                    target = Languages.fallbackTargetDifferentFrom(source)
                    val targetIndex = targetCodes.indexOf(target)
                    if (targetIndex >= 0) {
                        suppressLanguageEvents = true
                        targetSpinner.setSelection(targetIndex, false)
                        suppressLanguageEvents = false
                    }
                }
                SettingsStore.setLanguages(this@MainActivity, source, target)
                FloatingController.refreshRunning(this@MainActivity)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        targetSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (suppressLanguageEvents) return
                val target = targetCodes[position]
                var source = SettingsStore.sourceLang(this@MainActivity)
                if (source != Languages.AUTO && source == target) {
                    source = Languages.AUTO
                    val sourceIndex = sourceCodes.indexOf(source)
                    if (sourceIndex >= 0) {
                        suppressLanguageEvents = true
                        sourceSpinner.setSelection(sourceIndex, false)
                        suppressLanguageEvents = false
                    }
                }
                SettingsStore.setLanguages(this@MainActivity, source, target)
                FloatingController.refreshRunning(this@MainActivity)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        addLanguageRow(langCard, "Source", sourceSpinner, 12)
        addLanguageRow(langCard, "Target", targetSpinner, 8)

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
        addSpaced(
            browserCard,
            makeText(
                "Order change korte row er handle (⋮⋮) dhore upor/nise koro — upore je thakbe Floating Home e age dekhabe.",
                11f,
                Palette.MUTED
            ).apply { setLineSpacing(0f, 1.15f) },
            2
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
                    "Aa panel theke web page ar floating UI er text size alada control korun; A− / A+ step default 5% kintu App Settings theke change kora jay. T+W / T / W mode shudhu webpage ke affect kore (floating window UI same thake), ar UI mode floating window + Notes er text, padding, margin ar button box ek sathe scale kore. Mode switch e kono zoom value change hoy na. Auto ON/OFF window width onujayi web zoom recalculate kore. YouTube page e viewport landscape hole video pause hoy; tai YouTube e WebView er width height er 0.95x er beshi rakha hoy na ar horizontally center thake (wide window e pashe khali jayga thake, page crop/reload hoy na). Onno site puro width e cholbe. " +
                    "Browser toolbar er Full button diye tab/bar lukiye WebView ke puro floating window e fullscreen kora jay; tokhon upore sudhu close (laal), minimize (holud) ar Exit button thake. " +
                    "Mode switch e Browser / Notes / Translate icon-only (space bachate). Text er upor long-press korle select / Copy / Cut / Paste menu floating window er bhitore ashe. Notes list e tap korle preview khule, Edit button e tap korle editor; preview theke puro note Copy kora jay. " +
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

    private fun makeNumberInput(initial: Int): EditText {
        return EditText(this).apply {
            setText(initial.toString())
            setTextColor(Palette.TEXT)
            hint = "420"
            setHintTextColor(Palette.MUTED)
            textSize = 14f
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_NUMBER
            background = roundedBg(Palette.SURFACE_2, 10f, Palette.STROKE, 1f)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
    }

    private fun makeLanguageSpinner(labels: List<String>): Spinner {
        val spinner = Spinner(this)
        val adapter = object : ArrayAdapter<String>(
            this@MainActivity,
            android.R.layout.simple_spinner_item,
            labels
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val tv = (convertView as? TextView) ?: this@MainActivity.makeText("", 14f, Palette.TEXT)
                tv.text = labels[position]
                tv.setTextColor(Palette.TEXT)
                tv.textSize = 14f
                tv.setPadding(this@MainActivity.dp(12), this@MainActivity.dp(10), this@MainActivity.dp(12), this@MainActivity.dp(10))
                tv.maxLines = 1
                tv.ellipsize = TextUtils.TruncateAt.END
                return tv
            }

            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                val tv = (convertView as? TextView) ?: this@MainActivity.makeText("", 14f, Palette.TEXT)
                tv.text = labels[position]
                tv.setTextColor(Palette.TEXT)
                tv.textSize = 14f
                tv.setPadding(this@MainActivity.dp(14), this@MainActivity.dp(11), this@MainActivity.dp(14), this@MainActivity.dp(11))
                tv.setBackgroundColor(Palette.SURFACE)
                return tv
            }
        }
        spinner.adapter = adapter
        spinner.background = roundedBg(Palette.SURFACE_2, 10f, Palette.STROKE, 1f)
        spinner.setPopupBackgroundDrawable(roundedBg(Palette.SURFACE, 10f, Palette.STROKE, 1f))
        return spinner
    }

    private fun formatYoutubeSpeed(speed: Float): String {
        val rounded = Math.round(speed * 100f) / 100f
        return if (kotlin.math.abs(rounded - rounded.toInt()) < 0.001f) {
            "${rounded.toInt()}x"
        } else {
            "${rounded}x"
        }
    }

    private fun addLanguageRow(parent: LinearLayout, label: String, spinner: Spinner, topDp: Int) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(
            makeText(label, 12f, Palette.MUTED, bold = true),
            LinearLayout.LayoutParams(dp(64), LinearLayout.LayoutParams.WRAP_CONTENT)
        )
        row.addView(
            spinner,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        addSpaced(parent, row, topDp)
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

    private fun openAndroidSystemNotificationSettings() {
        try {
            startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, "android")
            )
        } catch (_: Throwable) {
            toast("Android System notification settings khola jayni — Settings > Apps > Android System theke try korun")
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

    private fun saveTextZoomStep() {
        val raw = zoomStepInput.text?.toString()?.trim().orEmpty()
        val parsed = raw.toIntOrNull()
        if (parsed == null) {
            toast("Step number din (1–50)")
            return
        }
        val saved = SettingsStore.setTextZoomStep(this, parsed)
        zoomStepInput.setText(saved.toString())
        toast("Text size step: $saved%")
    }

    private fun saveHomepage() {
        val raw = homeInput.text.toString().trim()
        if (raw.isEmpty()) {
            SettingsStore.setHomepage(this, "")
            homeInput.setText("")
            FloatingController.refreshRunning(this)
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
        FloatingController.refreshRunning(this)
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
        FloatingController.refreshRunning(this)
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
        } else {
            for ((index, bm) in bookmarks.withIndex()) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = roundedBg(Palette.SURFACE_2, 10f, Palette.STROKE, 1f)
                    setPadding(dp(6), dp(8), dp(6), dp(8))
                }
                row.setOnLongClickListener {
                    startBookmarkDrag(row, index)
                    true
                }
                row.setOnDragListener { view, event ->
                    when (event.action) {
                        DragEvent.ACTION_DRAG_STARTED -> true
                        DragEvent.ACTION_DRAG_ENTERED -> {
                            view.alpha = 0.6f
                            true
                        }
                        DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> {
                            view.alpha = 1f
                            true
                        }
                        DragEvent.ACTION_DROP -> {
                            view.alpha = 1f
                            val from = event.clipData?.getItemAt(0)?.text?.toString()?.toIntOrNull()
                                ?: (event.localState as? Int)
                            if (from != null) {
                                val dropAfter = event.y > view.height / 2f
                                bookmarkList.post {
                                    moveBookmark(from, index, dropAfter)
                                }
                            }
                            true
                        }
                        else -> true
                    }
                }
                val dragHandle = makeText("⋮⋮", 20f, Palette.MUTED, bold = true).apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(9), dp(8), dp(10), dp(8))
                    contentDescription = "Drag to reorder bookmark"
                    setOnTouchListener { handle, event ->
                        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                            startBookmarkDrag(handle, index)
                            true
                        } else {
                            false
                        }
                    }
                }
                row.addView(
                    dragHandle,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                )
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
                        FloatingController.refreshRunning(this@MainActivity)
                        toast("Homepage set: ${bm.title}")
                    }
                }
                val deleteButton = smallButton("Delete").apply {
                    setOnClickListener {
                        SettingsStore.removeBookmark(this@MainActivity, bm)
                        renderBookmarks()
                        FloatingController.refreshRunning(this@MainActivity)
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
        renderSiteTuning()
    }

    private fun startBookmarkDrag(handle: View, fromIndex: Int) {
        try {
            val shadow = View.DragShadowBuilder(handle)
            val clip = ClipData.newPlainText("bookmark-index", fromIndex.toString())
            handle.startDragAndDrop(clip, shadow, fromIndex, 0)
        } catch (t: Throwable) {
            CrashLogger.log(this, "MainActivity.startBookmarkDrag", t)
        }
    }

    private fun moveBookmark(fromIndex: Int, targetIndex: Int, dropAfter: Boolean) {
        val list = SettingsStore.bookmarks(this).toMutableList()
        if (fromIndex !in list.indices || targetIndex !in list.indices || fromIndex == targetIndex) return
        val moved = list.removeAt(fromIndex)
        val insertAt = (when {
            fromIndex < targetIndex -> if (dropAfter) targetIndex else targetIndex - 1
            else -> if (dropAfter) targetIndex + 1 else targetIndex
        }).coerceIn(0, list.size)
        list.add(insertAt, moved)
        SettingsStore.setBookmarks(this, list)
        renderBookmarks()
        FloatingController.refreshRunning(this)
        toast("Bookmark order save hoyeche")
    }

    private fun renderSiteTuning() {
        if (!::siteTuningList.isInitialized) return
        siteTuningList.removeAllViews()
        val keys = SettingsStore.bookmarkedSiteKeys(this)
        if (keys.isEmpty()) {
            addSpaced(
                siteTuningList,
                makeText(
                    "Kono bookmark nei — Browser & bookmarks section e bookmark add korle site ta ekhane ashbe.",
                    12f,
                    Palette.MUTED
                ),
                10
            )
            return
        }
        for (key in keys) {
            val label = SettingsStore.siteDisplayName(key)
            if (key == "youtube.com") {
                addSpaced(siteTuningList, makeText(label, 14f, Palette.TEXT, bold = true), 16)
                addSpaced(
                    siteTuningList,
                    makeText(
                        "YouTube fixed 420 / 450 — fullscreen safe, alada tuning nei.",
                        12f,
                        Palette.MUTED
                    ),
                    4
                )
                continue
            }
            val config = SettingsStore.siteViewport(this, key)
                ?: SettingsStore.defaultSiteViewport(key)
                ?: continue
            addSpaced(siteTuningList, makeText(label, 14f, Palette.TEXT, bold = true), 16)
            val stateRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val stateText = makeText(
                if (config.enabled) "ON" else "OFF",
                13f,
                if (config.enabled) Palette.OK else Palette.MUTED,
                bold = true
            )
            stateRow.addView(
                stateText,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            val toggle = secondaryButton(if (config.enabled) "Turn OFF" else "Turn ON").apply {
                setOnClickListener {
                    SettingsStore.setSiteViewport(
                        this@MainActivity,
                        key,
                        config.copy(enabled = !config.enabled)
                    )
                    FloatingController.refreshRunning(this@MainActivity)
                    renderSiteTuning()
                }
            }
            stateRow.addView(toggle)
            addSpaced(siteTuningList, stateRow, 6)

            if (config.enabled) {
                val fieldsRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                val floorInput = makeNumberInput(config.minCssHeightPx)
                val holdInput = makeNumberInput(config.holdCssHeightPx)
                fieldsRow.addView(
                    makeText("Floor", 12f, Palette.MUTED, bold = true),
                    LinearLayout.LayoutParams(dp(42), LinearLayout.LayoutParams.WRAP_CONTENT)
                )
                fieldsRow.addView(
                    floorInput,
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                )
                fieldsRow.addView(
                    makeText("Hold", 12f, Palette.MUTED, bold = true),
                    LinearLayout.LayoutParams(dp(40), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        leftMargin = dp(8)
                    }
                )
                fieldsRow.addView(
                    holdInput,
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                )
                val save = secondaryButton("Save").apply {
                    setOnClickListener {
                        val floor = floorInput.text.toString().toIntOrNull() ?: config.minCssHeightPx
                        val hold = holdInput.text.toString().toIntOrNull() ?: config.holdCssHeightPx
                        val saved = config.copy(
                            minCssHeightPx = floor,
                            holdCssHeightPx = hold
                        ).normalized()
                        SettingsStore.setSiteViewport(this@MainActivity, key, saved)
                        FloatingController.refreshRunning(this@MainActivity)
                        toast("$label: floor ${saved.minCssHeightPx}, hold ${saved.holdCssHeightPx}")
                        renderSiteTuning()
                    }
                }
                fieldsRow.addView(
                    save,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { leftMargin = dp(8) }
                )
                addSpaced(siteTuningList, fieldsRow, 8)
            }

            val reset = makeText("Reset $label", 11f, Palette.MUTED, bold = true).apply {
                gravity = Gravity.CENTER
                background = roundedBg(Palette.SURFACE_2, 8f, Palette.STROKE, 1f)
                setPadding(dp(10), dp(7), dp(10), dp(7))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    SettingsStore.clearSiteViewport(this@MainActivity, key)
                    SettingsStore.clearSiteZoomOverride(this@MainActivity, key)
                    FloatingController.refreshRunning(this@MainActivity)
                    toast("$label reset — default 420 / 450")
                    renderSiteTuning()
                }
            }
            addSpaced(siteTuningList, reset, 8)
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
        val dark = SettingsStore.effectiveDark(this)
        if (dark != appliedDark) {
            appliedDark = dark
            Palette.applyTheme(dark)
            FloatingController.refreshRunning(this)
            recreate()
            return
        }
        updateWindowStateUi()
        refreshPermissionUi()
        refreshCrashInfo()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val dark = SettingsStore.effectiveDark(this)
        if (dark != appliedDark) {
            appliedDark = dark
            Palette.applyTheme(dark)
            FloatingController.refreshRunning(this)
            recreate()
        }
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
