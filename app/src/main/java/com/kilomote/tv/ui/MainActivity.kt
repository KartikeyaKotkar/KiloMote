package com.kilomote.tv.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.kilomote.tv.R
import com.kilomote.tv.data.AppShortcuts
import com.kilomote.tv.data.TvStore
import com.kilomote.tv.net.HoldTracker
import com.kilomote.tv.net.KeyFailGate
import com.kilomote.tv.net.WebOsClient
import com.kilomote.tv.ui.KiloMoteTheme.dp
import com.kilomote.tv.ui.KiloMoteTheme.dpf
import com.kilomote.tv.ui.KiloMoteTheme.enableExpressivePress
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.abs

class MainActivity : Activity() {

    private val prefs by lazy { getSharedPreferences("webos", Context.MODE_PRIVATE) }
    private val client by lazy { WebOsClient(this) }
    private val uiHandler = Handler(Looper.getMainLooper())
    private val keyGate = KeyFailGate()
    private val holds = HoldTracker()
    private val keyExecutor = ThreadPoolExecutor(
        1, 1, 10L, TimeUnit.SECONDS, LinkedBlockingQueue()
    ) { r -> Thread(r, "kilomote-key").apply { isDaemon = true } }.apply { allowCoreThreadTimeOut(true) }
    private val pointerExecutor = ThreadPoolExecutor(
        1, 1, 10L, TimeUnit.SECONDS, LinkedBlockingQueue(16),
        ThreadPoolExecutor.DiscardOldestPolicy()
    )

    private var stopWatching: (() -> Unit)? = null
    private var stopWatchingFg: (() -> Unit)? = null
    private var stopWatchingVol: (() -> Unit)? = null
    @Volatile private var tvOn = false
    @Volatile private var screenOff = false
    private var currentVol: Int? = null
    private var currentBrt: Int? = null
    @Volatile private var sessionGeneration = 0
    private var padMode = false
    private var numpadOpen = false
    private var bottomMode = 0 // 0 = tools, 1 = media, 2 = colors

    private lateinit var statusDot: View
    private lateinit var tvStatusText: TextView
    private var foregroundTitle: String? = null
    private var modeDialog: AlertDialog? = null
    private lateinit var volText: TextView
    private lateinit var volFill: ClipDrawable
    private lateinit var brtText: TextView
    private lateinit var brtFill: ClipDrawable
    private lateinit var dpadCircle: View
    private lateinit var padCircle: View
    private lateinit var numpadPanel: View
    private lateinit var padNavIcon: ImageView
    private lateinit var padNavLabel: TextView
    private lateinit var padNavPill: LinearLayout
    private lateinit var bottomTabs: List<TextView>
    private lateinit var bottomToolsGrid: View
    private lateinit var bottomMediaRow: View
    private lateinit var bottomColorRow: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (client.tvIp.isBlank() && TvStore.list(prefs).isEmpty()) {
            startActivity(Intent(this, SetupActivity::class.java))
            finish()
            return
        }
        handleShareIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND || intent.type != "text/plain") return
        val raw = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        val url = Regex("https?://\\S+").find(raw)?.value ?: return
        Toast.makeText(this, "Opening on TV…", Toast.LENGTH_SHORT).show()
        Thread { client.openUrl(url) }.start()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_VOLUME_UP -> {
            window.decorView.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            stepVolume(+1)
            true
        }
        KeyEvent.KEYCODE_VOLUME_DOWN -> {
            window.decorView.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            stepVolume(-1)
            true
        }
        else -> super.onKeyDown(keyCode, event)
    }

    override fun onResume() {
        super.onResume()
        if (prefs.getBoolean("keep_screen_on", false)) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        padMode = prefs.getBoolean("touchpad_instead_of_dpad", false)
        currentVol = null
        currentBrt = null
        buildUi()
        refreshConnection()
    }

    override fun onPause() {
        super.onPause()
        sessionGeneration++
        modeDialog?.dismiss()
        modeDialog = null
        holds.clear()
        stopWatching?.invoke(); stopWatching = null
        stopWatchingFg?.invoke(); stopWatchingFg = null
        stopWatchingVol?.invoke(); stopWatchingVol = null
    }

    private fun buildUi() {
        val p = KiloMoteTheme.palette(this)
        KiloMoteTheme.applySystemBars(this, p)

        val mainCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(p.bg)
            setPadding(dp(this@MainActivity, 16), dp(this@MainActivity, 10), dp(this@MainActivity, 16), dp(this@MainActivity, 14))
        }

        // ── 1. Top Header: TV Status Pill + Settings ─────────────────────────
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val tvChip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = KiloMoteTheme.rippleSurface(p.bg, dpf(context, 12f), p.border)
            setPadding(dp(context, 4), dp(context, 8), dp(context, 8), dp(context, 8))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            enableExpressivePress()
            setOnClickListener { KiloMoteTheme.haptic(it); showTvSwitcher() }
        }
        statusDot = View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(p.inkMuted) }
            layoutParams = LinearLayout.LayoutParams(dp(this@MainActivity, 8), dp(this@MainActivity, 8)).apply {
                marginEnd = dp(this@MainActivity, 8)
            }
        }
        val deviceText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        deviceText.addView(TextView(this).apply {
            text = "${TvStore.activeName(prefs)} ▾"
            textSize = 23f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = -0.025f
            setTextColor(p.ink)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        val statusLine = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        statusLine.addView(statusDot)
        foregroundTitle = null
        tvStatusText = TextView(this).apply {
            text = "Connecting…"
            textSize = 13f
            setTextColor(p.inkMuted)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        statusLine.addView(tvStatusText)
        deviceText.addView(statusLine)
        tvChip.addView(deviceText)
        fun headerKey(icon: Int, label: String, fill: Int, tint: Int, action: () -> Unit) =
            ImageButton(this).apply {
                contentDescription = label
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(tint)
                val inset = dp(context, 12)
                setPadding(inset, inset, inset, inset)
                background = KiloMoteTheme.circleSurface(fill, p.border)
                layoutParams = LinearLayout.LayoutParams(dp(context, 48), dp(context, 48))
                enableExpressivePress()
                setOnClickListener { KiloMoteTheme.haptic(it); action() }
            }
        addGaps(topBar, dp(this, 8),
            headerKey(R.drawable.ic_power, "Power", 0xFFB42831.toInt(), Color.WHITE) { onPowerTap() },
            tvChip,
            headerKey(R.drawable.ic_settings, "App settings", p.surface, p.ink) {
                startActivity(Intent(this, SettingsActivity::class.java))
            }
        )
        mainCol.addView(topBar)

        // ── 2. App Launcher Strip (top, compact) ─────────────────────────────
        val shortcuts = AppShortcuts.get(prefs)
        val shortcutCount = minOf(shortcuts.size, 8)
        for (rowStart in 0 until shortcutCount step 4) {
            val appRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(this@MainActivity, 8)
                }
            }
            for (index in rowStart until minOf(rowStart + 4, shortcutCount)) {
                val sc = shortcuts[index]
                val btn = textPill(sc.label, p.surfaceHigh, p.ink, p, 1f, 12.5f) { Thread { client.launchApp(sc.id) }.start() }.apply {
                    minimumHeight = dp(context, 48)
                    (layoutParams as LinearLayout.LayoutParams).height = LinearLayout.LayoutParams.WRAP_CONTENT
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    if (index > rowStart) (layoutParams as LinearLayout.LayoutParams).marginStart = dp(this@MainActivity, 6)
                }
                appRow.addView(btn)
            }
            mainCol.addView(appRow)
        }

        // Center controls share available width with the level tracks.
        val centerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 280), 1f).apply {
                topMargin = dp(this@MainActivity, 10)
                bottomMargin = dp(this@MainActivity, 10)
            }
        }
        val volPill = buildVerticalPill("VOL", p.accent, p, true) { lvl ->
            changeLevel(true, lvl)
        }
        val centerStage = object : FrameLayout(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val side = minOf(MeasureSpec.getSize(widthMeasureSpec), dp(context, 280), MeasureSpec.getSize(heightMeasureSpec))
                val exact = MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY)
                super.onMeasure(widthMeasureSpec, exact)
                for (i in 0 until childCount) getChildAt(i).measure(exact, exact)
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(context, 280), 1f).apply {
                marginStart = dp(context, 8)
                marginEnd = dp(context, 8)
            }
        }
        dpadCircle = buildGoogleStyleDpad(p)
        padCircle = buildCircularTouchpad(p)
        numpadPanel = buildCompactNumpad(p)
        listOf(dpadCircle, padCircle, numpadPanel).forEach {
            it.layoutParams = FrameLayout.LayoutParams(-1, -1, Gravity.CENTER)
        }
        centerStage.addView(dpadCircle); centerStage.addView(padCircle); centerStage.addView(numpadPanel)

        val useCh = prefs.getBoolean("use_channel_bar", false)
        val rightPill = if (useCh) buildChannelPill(p) else buildVerticalPill("BRT", 0xFFE8A33D.toInt(), p, false) { lvl ->
            changeLevel(false, lvl)
        }
        centerRow.addView(volPill); centerRow.addView(centerStage); centerRow.addView(rightPill)
        mainCol.addView(centerRow)

        // TV controls sit below the navigation keys.
        val heroStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(this@MainActivity, 8)
            }
        }
        addGaps(
            heroStrip, dp(this, 4),
            iconLabelPill(R.drawable.ic_menu, "TV settings", p.ink, 1f, keySurface(p.surface, p)) { sendKey("MENU") },
            iconLabelPill(R.drawable.ic_screen_off, "Screen", p.ink, 1f, keySurface(p.surface, p)) {
                Thread { if (screenOff) client.turnOnScreen() else client.turnOffScreen(); screenOff = !screenOff }.start()
            },
            iconLabelPill(R.drawable.ic_input, "Input", p.ink, 1f, keySurface(p.surface, p)) { showInputPicker() },
            iconLabelPill(R.drawable.ic_mute, "Mute", p.ink, 1f, keySurface(p.surface, p)) { sendKey("MUTE") }
        )

        // ── 5. Thumb-Zone Navigation Dock: Back, Home, Pad, Type ─────────────
        val navDock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(this@MainActivity, 8)
            }
        }
        padNavPill = iconLabelPill(R.drawable.ic_touchpad, "Pad", p.ink, 1f, keySurface(p.surfaceHigh, p)) {
            padMode = !padMode; numpadOpen = false; syncCenterStage(p)
        }
        padNavIcon = padNavPill.getChildAt(0) as ImageView
        padNavLabel = padNavPill.getChildAt(1) as TextView

        addGaps(
            navDock, dp(this, 4),
            iconLabelPill(R.drawable.ic_back, "Back", p.ink, 1f, keySurface(p.surfaceHigh, p)) { sendKey("BACK") },
            iconLabelPill(R.drawable.ic_home, "Home", p.ink, 1f, keySurface(p.surfaceHigh, p)) { sendKey("HOME") },
            padNavPill,
            iconLabelPill(R.drawable.ic_keyboard, "Type", p.ink, 1f, keySurface(p.surfaceHigh, p)) { showKeyboardDialog() }
        )
        mainCol.addView(navDock)
        mainCol.addView(heroStrip)
        syncCenterStage(p)

        // ── 6. Bigger Visible 4x2 Tools Grid / Media / Colors ────────────────
        val toolsStage = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this@MainActivity, 48)).apply { topMargin = dp(context, 6) }
        }
        fun toolRow(vararg items: Pair<String, () -> Unit>) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this@MainActivity, 48))
            items.forEachIndexed { idx, (label, action) ->
                val btn = TextView(this@MainActivity).apply {
                    text = label; textSize = 13f; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    gravity = Gravity.CENTER; setTextColor(p.ink)
                    background = keySurface(p.surface, p)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                        if (idx > 0) marginStart = dp(this@MainActivity, 4)
                    }
                    enableExpressivePress()
                    setOnClickListener { KiloMoteTheme.haptic(it); action() }
                }
                addView(btn)
            }
        }
        val selectors = toolRow(
            "123" to { numpadOpen = !numpadOpen; syncCenterStage(p) },
            "Tools" to { selectBottomMode(0, p) },
            "Media" to { selectBottomMode(1, p) },
            "Colors" to { selectBottomMode(2, p) }
        )
        bottomTabs = (1..3).map { selectors.getChildAt(it) as TextView }
        mainCol.addView(selectors)
        bottomToolsGrid = toolRow(
            "Picture" to { showModes(WebOsClient.Mode.PICTURE) },
            "Sound" to { showModes(WebOsClient.Mode.SOUND) },
            "Audio" to { openTvSettings("sound", "Choose Sound Out in the TV’s Sound settings") },
            "Msg TV" to { showTvMessageDialog() }
        )
        fun transportKey(icon: Int, label: String, command: String, primary: Boolean = false) =
            ImageButton(this).apply {
                contentDescription = label
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(if (primary) p.onAccent else p.ink)
                background = keySurface(if (primary) p.accent else p.surfaceHigh, p)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                enableExpressivePress()
                setOnClickListener { KiloMoteTheme.haptic(it); sendKey(command) }
            }
        bottomMediaRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(this@MainActivity, 48), Gravity.CENTER)
            addGaps(
                this, dp(this@MainActivity, 6),
                transportKey(android.R.drawable.ic_media_rew, "Rewind", "REWIND"),
                transportKey(android.R.drawable.ic_media_play, "Play", "PLAY", primary = true),
                transportKey(android.R.drawable.ic_media_pause, "Pause", "PAUSE"),
                transportKey(android.R.drawable.ic_media_ff, "Fast forward", "FASTFORWARD")
            )
        }
        bottomColorRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(this@MainActivity, 48), Gravity.CENTER)
            addGaps(
                this, dp(this@MainActivity, 6),
                textPill("●", 0xFFD32F2F.toInt(), Color.WHITE, p, 1f, 12.5f) { sendKey("RED") }.apply { contentDescription = "Red" },
                textPill("● ●", 0xFF206B45.toInt(), Color.WHITE, p, 1f, 12.5f) { sendKey("GREEN") }.apply { contentDescription = "Green" },
                textPill("∴", 0xFFFBC02D.toInt(), Color.BLACK, p, 1f, 23f) { sendKey("YELLOW") }.apply { contentDescription = "Yellow" },
                textPill("∷", 0xFF1976D2.toInt(), Color.WHITE, p, 1f, 23f) { sendKey("BLUE") }.apply { contentDescription = "Blue" }
            )
        }
        toolsStage.addView(bottomToolsGrid); toolsStage.addView(bottomMediaRow); toolsStage.addView(bottomColorRow)
        selectBottomMode(bottomMode, p)
        mainCol.addView(toolsStage)

        setContentView(ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            setBackgroundColor(p.bg)
            addView(mainCol)
        })
    }

    private fun keySurface(fill: Int, p: Palette) =
        KiloMoteTheme.rippleSurface(fill, dpf(this, 10f), p.border)

    private fun syncCenterStage(p: Palette) {
        dpadCircle.visibility = if (!padMode && !numpadOpen) View.VISIBLE else View.GONE
        padCircle.visibility = if (padMode && !numpadOpen) View.VISIBLE else View.GONE
        numpadPanel.visibility = if (numpadOpen) View.VISIBLE else View.GONE
        if (::padNavPill.isInitialized) {
            val active = padMode && !numpadOpen
            val bg = if (active) p.accent else p.surfaceHigh
            val fg = if (active) p.onAccent else p.ink
            padNavPill.background = keySurface(bg, p)
            padNavIcon.imageTintList = ColorStateList.valueOf(fg)
            padNavLabel.setTextColor(fg)
            padNavLabel.text = if (active) "D-Pad" else "Pad"
        }
    }

    private fun selectBottomMode(target: Int, p: Palette) {
        bottomMode = target
        bottomTabs.forEachIndexed { index, tab ->
            tab.isSelected = index == target
            tab.background = keySurface(if (tab.isSelected) p.accent else p.bg, p)
            tab.setTextColor(if (tab.isSelected) p.onAccent else p.inkMuted)
        }
        bottomToolsGrid.visibility = if (bottomMode == 0) View.VISIBLE else View.GONE
        bottomMediaRow.visibility = if (bottomMode == 1) View.VISIBLE else View.GONE
        bottomColorRow.visibility = if (bottomMode == 2) View.VISIBLE else View.GONE
    }

    private fun buildGoogleStyleDpad(p: Palette): View {
        val ring = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(p.surfaceHigh, p.surface)).apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(context, 1), p.border)
            }
        }
        fun chevron(rot: Float, key: String, grav: Int): ImageView = ImageView(this).apply {
            setImageResource(R.drawable.ic_back)
            imageTintList = ColorStateList.valueOf(p.inkMuted)
            rotation = rot
            contentDescription = key.lowercase().replaceFirstChar { it.uppercase() }
            setOnClickListener { sendKey(key) }
            val pad = dp(context, 12)
            setPadding(pad, pad, pad, pad)
            layoutParams = FrameLayout.LayoutParams(dp(context, 52), dp(context, 52), grav)
            setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { KiloMoteTheme.haptic(v); holds.begin(key); sendKey(key); scheduleRepeat(key) }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> holds.end(key)
                }
                true
            }
        }
        ring.addView(chevron(90f, "UP", Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        ring.addView(chevron(270f, "DOWN", Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        ring.addView(chevron(0f, "LEFT", Gravity.START or Gravity.CENTER_VERTICAL))
        ring.addView(chevron(180f, "RIGHT", Gravity.END or Gravity.CENTER_VERTICAL))

        ring.addView(View(this).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(p.surface)
                setStroke(dp(context, 1), p.border)
            }
        }, FrameLayout.LayoutParams(dp(this, 92), dp(this, 92), Gravity.CENTER))

        val okCenter = TextView(this).apply {
            text = "OK"
            textSize = 20f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setTextColor(p.onAccent)
            background = KiloMoteTheme.circleSurface(p.accent, p.border)
            layoutParams = FrameLayout.LayoutParams(dp(context, 72), dp(context, 72), Gravity.CENTER)
            enableExpressivePress(0.91f)
            setOnClickListener { KiloMoteTheme.haptic(it); sendKey("ENTER") }
        }
        ring.addView(okCenter)
        return ring
    }

    private fun buildCircularTouchpad(p: Palette): View {
        var lx = 0f; var ly = 0f; var mv = false
        return TextView(this).apply {
            text = "Touchpad\nSwipe · Tap to click"
            textSize = 13f; gravity = Gravity.CENTER; setTextColor(p.inkMuted)
            background = KiloMoteTheme.circleSurface(p.surface, p.border, dp(this@MainActivity, 1), p.accent)
            setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { v.parent.requestDisallowInterceptTouchEvent(true); lx = ev.x; ly = ev.y; mv = false }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (ev.x - lx).toInt(); val dy = (ev.y - ly).toInt()
                        if (abs(dx) > 3 || abs(dy) > 3) {
                            mv = true; lx = ev.x; ly = ev.y
                            pointerExecutor.execute { client.pointerMove(dx, dy) }
                        }
                    }
                    MotionEvent.ACTION_UP -> if (!mv) {
                        KiloMoteTheme.haptic(v)
                        pointerExecutor.execute { client.pointerClick() }
                    }
                }
                true
            }
        }
    }

    private fun buildCompactNumpad(p: Palette): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            background = KiloMoteTheme.rippleSurface(p.surface, dpf(this@MainActivity, 28f), p.border)
            setPadding(dp(this@MainActivity, 10), dp(this@MainActivity, 10), dp(this@MainActivity, 10), dp(this@MainActivity, 10))
        }
        fun k(label: String, key: String = label) = textPill(label, p.surfaceHigh, p.ink, p, 1f, 14f) { sendKey(key) }
        fun r(vararg v: View) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                    bottomMargin = dp(this@MainActivity, 6)
                }
            }
            addGaps(row, dp(this, 6), *v)
            box.addView(row)
        }
        r(k("1"), k("2"), k("3"))
        r(k("4"), k("5"), k("6"))
        r(k("7"), k("8"), k("9"))
        r(k("LIST"), k("0"), k("OK", "ENTER"))
        r(k("GUIDE"), k("INFO"), k("EXIT"))
        return box
    }

    private fun buildVerticalPill(tag: String, fillColor: Int, p: Palette, isVol: Boolean, onCommit: (Int) -> Unit): View {
        val trackBg = GradientDrawable().apply { cornerRadius = dpf(this@MainActivity, 28f); setColor(p.surface) }
        val fillShape = GradientDrawable().apply {
            cornerRadius = dpf(this@MainActivity, 28f)
            setColor(Color.argb(72, Color.red(fillColor), Color.green(fillColor), Color.blue(fillColor)))
        }
        val clip = ClipDrawable(fillShape, Gravity.BOTTOM, ClipDrawable.VERTICAL).apply {
            level = ((if (isVol) currentVol else currentBrt) ?: 0) * 100
        }
        if (isVol) volFill = clip else brtFill = clip

        val pill = FrameLayout(this).apply {
            background = LayerDrawable(arrayOf<Drawable>(trackBg, clip))
            layoutParams = LinearLayout.LayoutParams(dp(context, 48), dp(context, 252))
        }
        val lbl = TextView(this).apply {
            text = "$tag\n${(if (isVol) currentVol else currentBrt) ?: "—"}"
            textSize = 11f; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER; setTextColor(p.ink)
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        }
        if (isVol) volText = lbl else brtText = lbl

        pill.addView(TextView(this).apply {
            text = "+"; textSize = 18f; gravity = Gravity.CENTER; setTextColor(p.inkMuted)
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(this@MainActivity, 56), Gravity.TOP)
        })
        pill.addView(lbl)
        pill.addView(TextView(this).apply {
            text = "−"; textSize = 18f; gravity = Gravity.CENTER; setTextColor(p.inkMuted)
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(this@MainActivity, 56), Gravity.BOTTOM)
        })

        var downY = 0f; var dragging = false
        var dragLevel = 0
        pill.setOnTouchListener { v, ev ->
            val h = v.height.coerceAtLeast(1)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { v.parent.requestDisallowInterceptTouchEvent(true); downY = ev.y; dragging = false; true }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(ev.y - downY) > dp(this, 10)) {
                        dragging = true
                        val pct = ((1f - (ev.y / h)) * 100).toInt().coerceIn(0, 100)
                        clip.level = pct * 100
                        lbl.text = "$tag\n$pct"
                        dragLevel = pct
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    KiloMoteTheme.haptic(v)
                    val direction = if (ev.y < h / 2f) 1 else -1
                    if (!isVol && currentBrt == null) {
                        updateLevel(false, null)
                        openTvSettings("picture", "Adjust brightness in the TV’s Picture settings")
                    } else if (dragging) {
                        onCommit(dragLevel)
                    } else if (isVol) {
                        stepVolume(direction)
                    } else {
                        currentBrt?.let { onCommit((it + 5 * direction).coerceIn(0, 100)) }
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    updateLevel(isVol, if (isVol) currentVol else currentBrt)
                    true
                }
                else -> false
            }
        }
        return pill
    }

    private fun buildChannelPill(p: Palette): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = KiloMoteTheme.rippleSurface(p.surface, dpf(this@MainActivity, 28f), p.border)
        layoutParams = LinearLayout.LayoutParams(dp(context, 48), dp(context, 252))
        addView(TextView(this@MainActivity).apply {
            text = "CH\n▲"; textSize = 13f; gravity = Gravity.CENTER; setTextColor(p.ink)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            setOnClickListener { KiloMoteTheme.haptic(it); sendKey("CHANNELUP") }
        })
        addView(TextView(this@MainActivity).apply {
            text = "▼\nCH"; textSize = 13f; gravity = Gravity.CENTER; setTextColor(p.ink)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            setOnClickListener { KiloMoteTheme.haptic(it); sendKey("CHANNELDOWN") }
        })
    }

    private fun iconLabelPill(iconRes: Int, label: String, fg: Int, weight: Float, bgDrawable: Drawable, onTap: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            background = bgDrawable
            minimumHeight = dp(context, 56)
            setPadding(0, dp(context, 6), 0, dp(context, 6))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight)
            enableExpressivePress()
            setOnClickListener { KiloMoteTheme.haptic(it); onTap() }
            addView(ImageView(this@MainActivity).apply {
                setImageResource(iconRes); imageTintList = ColorStateList.valueOf(fg)
                layoutParams = LinearLayout.LayoutParams(dp(this@MainActivity, 19), dp(this@MainActivity, 19))
            })
            addView(TextView(this@MainActivity).apply {
                text = label; textSize = 10.5f; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(fg); gravity = Gravity.CENTER
            })
        }

    private fun textPill(label: String, bg: Int, fg: Int, p: Palette, weight: Float, sizeSp: Float, onTap: () -> Unit): TextView =
        TextView(this).apply {
            text = label; textSize = sizeSp; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER; setTextColor(fg)
            background = KiloMoteTheme.rippleSurface(bg, dpf(this@MainActivity, 18f), p.border)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, weight)
            enableExpressivePress()
            setOnClickListener { KiloMoteTheme.haptic(it); onTap() }
        }

    private fun addGaps(parent: LinearLayout, gapPx: Int, vararg views: View) {
        views.forEachIndexed { i, v ->
            if (i > 0) (v.layoutParams as? LinearLayout.LayoutParams)?.marginStart = gapPx
            parent.addView(v)
        }
    }

    private fun scheduleRepeat(key: String) {
        uiHandler.postDelayed({
            if (holds.isHeld(key)) {
                sendKey(key)
                uiHandler.postDelayed(object : Runnable {
                    override fun run() {
                        if (holds.isHeld(key)) { sendKey(key); uiHandler.postDelayed(this, 90L) }
                    }
                }, 90L)
            }
        }, 380L)
    }

    private fun sendKey(key: String) {
        val queuedAt = System.currentTimeMillis()
        keyExecutor.execute {
            val res = keyGate.run(queuedAt, { it !is WebOsClient.Result.Success }) { client.pressKey(key) }
            if (res is WebOsClient.Result.NeedsPairing) uiHandler.post { Toast.makeText(this, "Accept pairing on TV", Toast.LENGTH_SHORT).show() }
        }
    }

    private fun onPowerTap() {
        Thread { if (tvOn) client.turnOff() else client.sendWakeOnLan() }.start()
    }

    private fun refreshConnection() {
        val p = KiloMoteTheme.palette(this)
        val generation = sessionGeneration
        Thread {
            val presence = client.probePresence(2000)
            val online = presence is WebOsClient.Presence.On
            if (online) client.warmPointerSession()
            val state = if (online) client.getTvState() else null
            uiHandler.post {
                if (generation != sessionGeneration || isFinishing) return@post
                updatePresenceUi(presence, p)
                updateLevel(true, state?.volume)
                updateLevel(false, state?.brightness)
                stopWatching = client.watchPower { live -> uiHandler.post {
                    if (generation == sessionGeneration) updatePresenceUi(live, p)
                } }
                stopWatchingVol = client.watchVolume { live -> uiHandler.post {
                    if (generation == sessionGeneration) updateLevel(true, live.volume)
                } }
            }
            val titles = if (online) client.listApps().associate { it.id to it.title } else emptyMap()
            uiHandler.post {
                if (generation != sessionGeneration || isFinishing) return@post
                stopWatchingFg = client.watchForegroundApp { id -> uiHandler.post {
                    if (generation == sessionGeneration) {
                        foregroundTitle = titles[id] ?: id
                        if (tvOn) tvStatusText.text = foregroundTitle ?: "Connected"
                    }
                } }
            }
        }.start()
    }

    private fun stepVolume(delta: Int) {
        sendKey(if (delta > 0) "VOLUMEUP" else "VOLUMEDOWN")
    }

    private fun changeLevel(isVolume: Boolean, target: Int) {
        val generation = sessionGeneration
        keyExecutor.execute {
            if (generation != sessionGeneration) return@execute
            val result = if (isVolume) client.setVolume(target) else client.setBrightness(target)
            val actual = if (isVolume) client.getVolume()?.volume else client.getBrightness()
            uiHandler.post {
                if (generation != sessionGeneration || isFinishing) return@post
                updateLevel(isVolume, actual)
                val message = when (result) {
                    is WebOsClient.Result.Error -> result.message
                    WebOsClient.Result.NeedsPairing -> "Accept pairing on TV"
                    WebOsClient.Result.Success -> null
                }
                if (message != null) Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun updateLevel(isVolume: Boolean, value: Int?) {
        if (isVolume) {
            currentVol = value
            volText.text = "VOL\n${value ?: "—"}"
            volFill.level = (value ?: 0) * 100
        } else {
            currentBrt = value
            if (::brtText.isInitialized) {
                brtText.text = "BRT\n${value ?: "—"}"
                brtFill.level = (value ?: 0) * 100
            }
        }
    }

    private fun updatePresenceUi(presence: WebOsClient.Presence, p: Palette) {
        val dot = statusDot.background as? GradientDrawable ?: return
        if (presence !is WebOsClient.Presence.On) {
            updateLevel(true, null)
            updateLevel(false, null)
        }
        tvStatusText.text = when (presence) {
            is WebOsClient.Presence.On -> foregroundTitle ?: "Connected"
            WebOsClient.Presence.NeedsPairing -> "Pairing required"
            else -> "Offline"
        }
        when (presence) {
            is WebOsClient.Presence.On -> { tvOn = true; screenOff = presence.screenOff; dot.setColor(p.okGreen) }
            is WebOsClient.Presence.NeedsPairing -> { tvOn = false; dot.setColor(0xFFE8A33D.toInt()) }
            else -> { tvOn = false; dot.setColor(p.danger) }
        }
    }

    private fun showTvSwitcher() {
        val tvs = TvStore.list(prefs)
        val names = tvs.map { it.name }.toTypedArray() + "Add another TV…"
        AlertDialog.Builder(this).setTitle("TVs").setItems(names) { _, which ->
            if (which == tvs.size) startActivity(Intent(this, SetupActivity::class.java).putExtra("add_tv", true))
            else { TvStore.switchTo(prefs, tvs[which].id); client.resetConnection(); recreate() }
        }.show()
    }

    private fun showInputPicker() {
        Thread {
            val inputs = client.getExternalInputList()
            runOnUiThread {
                if (inputs.isEmpty()) Toast.makeText(this, "TV not reachable", Toast.LENGTH_SHORT).show()
                else AlertDialog.Builder(this).setTitle("Input").setItems(inputs.map { it.label }.toTypedArray()) { _, i ->
                    Thread { client.setInput(inputs[i].id) }.start()
                }.show()
            }
        }.start()
    }

    private fun showModes(mode: WebOsClient.Mode) {
        val generation = sessionGeneration
        fun available() = generation == sessionGeneration && !isFinishing
        fun sheet(builder: AlertDialog.Builder): AlertDialog = builder
            .setTitle(mode.title).setNegativeButton("Cancel", null).create().also {
                modeDialog = it
                it.window?.setGravity(Gravity.BOTTOM)
                it.show()
            }
        fun fallback(message: String) {
            sheet(AlertDialog.Builder(this).setMessage(message).setPositiveButton("TV settings") { _, _ ->
                openTvSettings(mode.category, "Choose your mode on the TV")
            })
        }
        val loading = sheet(AlertDialog.Builder(this).setMessage("Reading modes from the TV…"))
        Thread {
            val lookup = client.modeChoices(mode)
            val choices = lookup.getOrNull().orEmpty()
            val current = if (choices.isEmpty()) null else client.currentMode(mode)
            runOnUiThread {
                if (!available() || !loading.isShowing) return@runOnUiThread
                loading.dismiss()
                if (choices.isEmpty()) {
                    fallback(lookup.exceptionOrNull()?.message ?: "The TV didn’t provide any selectable modes.")
                } else {
                    sheet(AlertDialog.Builder(this).setSingleChoiceItems(
                        choices.map { it.second }.toTypedArray(), choices.indexOfFirst { it.first == current }
                    ) { dialog, index ->
                        dialog.dismiss()
                        val (id, label) = choices[index]
                        Thread {
                            val result = client.applyMode(mode, id)
                            val confirmed = result == WebOsClient.Result.Success && client.currentMode(mode) == id
                            runOnUiThread applied@{
                                if (!available()) return@applied
                                if (confirmed) Toast.makeText(this, label, Toast.LENGTH_SHORT).show()
                                else fallback(when (result) {
                                    WebOsClient.Result.NeedsPairing -> "Accept pairing on the TV."
                                    is WebOsClient.Result.Error -> result.message
                                    WebOsClient.Result.Success -> "The TV hasn’t confirmed the change."
                                })
                            }
                        }.start()
                    })
                }
            }
        }.start()
    }

    private fun openTvSettings(target: String, instructions: String) {
        Thread {
            val message = when (val result = client.openSettings(target)) {
                WebOsClient.Result.Success -> instructions
                WebOsClient.Result.NeedsPairing -> "Accept pairing on TV"
                is WebOsClient.Result.Error -> result.message
            }
            runOnUiThread {
                if (!isFinishing) Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            }
        }.start()
    }

    private fun showTvMessageDialog() {
        val input = EditText(this).apply { hint = "Dinner is ready!" }
        AlertDialog.Builder(this).setTitle("Send Message to TV").setView(input)
            .setPositiveButton("Send") { _, _ ->
                val msg = input.text.toString().trim()
                if (msg.isNotEmpty()) Thread { client.showToast(msg) }.start()
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun showKeyboardDialog() {
        var prev = ""
        val input = EditText(this).apply {
            hint = "Type to send to TV…"; imeOptions = EditorInfo.IME_ACTION_SEND; setSingleLine(true)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val cur = s?.toString() ?: ""; if (cur == prev) return
                    val diff = cur.length - prev.length
                    if (cur.startsWith(prev) && diff > 0) Thread { client.insertText(cur.substring(prev.length)) }.start()
                    else if (prev.startsWith(cur) && diff < 0) Thread { client.deleteCharacters(-diff) }.start()
                    else Thread { client.insertText(cur, replace = true) }.start()
                    prev = cur
                }
            })
            setOnEditorActionListener { _, id, _ ->
                if (id == EditorInfo.IME_ACTION_SEND) { Thread { client.sendEnterKey() }.start(); true } else false
            }
        }
        AlertDialog.Builder(this).setTitle("TV Keyboard").setView(input)
            .setPositiveButton("Enter") { _, _ -> Thread { client.sendEnterKey() }.start() }
            .setNegativeButton("Close", null).show()
    }
}
