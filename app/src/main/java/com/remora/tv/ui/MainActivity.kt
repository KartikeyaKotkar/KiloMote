package com.remora.tv.ui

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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.remora.tv.R
import com.remora.tv.data.AppShortcuts
import com.remora.tv.data.TvStore
import com.remora.tv.net.HoldTracker
import com.remora.tv.net.KeyFailGate
import com.remora.tv.net.WebOsClient
import com.remora.tv.ui.RemoraTheme.dp
import com.remora.tv.ui.RemoraTheme.dpf
import com.remora.tv.ui.RemoraTheme.enableExpressivePress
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
    ) { r -> Thread(r, "remora-key").apply { isDaemon = true } }.apply { allowCoreThreadTimeOut(true) }

    private var stopWatching: (() -> Unit)? = null
    private var stopWatchingFg: (() -> Unit)? = null
    private var stopWatchingVol: (() -> Unit)? = null
    @Volatile private var tvOn = false
    @Volatile private var screenOff = false
    @Volatile private var currentVol = 20
    @Volatile private var currentBrt = 50
    private var padMode = false
    private var numpadOpen = false
    private var bottomMode = 0 // 0 = tools, 1 = media, 2 = colors

    private lateinit var statusDot: View
    private lateinit var tvTitleText: TextView
    private lateinit var volText: TextView
    private lateinit var volFill: ClipDrawable
    private lateinit var brtText: TextView
    private lateinit var brtFill: ClipDrawable
    private lateinit var dpadCircle: View
    private lateinit var padCircle: View
    private lateinit var numpadPanel: View
    private lateinit var bottomToolsRow: View
    private lateinit var bottomMediaRow: View
    private lateinit var bottomColorRow: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (client.tvIp.isBlank() && TvStore.list(prefs).isEmpty()) {
            startActivity(Intent(this, SetupActivity::class.java))
            finish()
            return
        }
        padMode = prefs.getBoolean("touchpad_instead_of_dpad", false)
        buildUi()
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
        buildUi()
        refreshConnection()
    }

    override fun onPause() {
        super.onPause()
        holds.clear()
        stopWatching?.invoke()
        stopWatching = null
        stopWatchingFg?.invoke()
        stopWatchingFg = null
        stopWatchingVol?.invoke()
        stopWatchingVol = null
    }

    private fun buildUi() {
        val p = RemoraTheme.palette(this)
        RemoraTheme.applySystemBars(this, p)

        val mainCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(p.bg)
            setPadding(dp(this@MainActivity, 16), dp(this@MainActivity, 10), dp(this@MainActivity, 16), dp(this@MainActivity, 12))
        }

        // ── 1. Top Header: TV Pill + Settings ────────────────────────────────
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this@MainActivity, 44))
        }
        val tvChip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = RemoraTheme.rippleSurface(p.surface, dpf(this@MainActivity, 20f), p.border)
            setPadding(dp(this@MainActivity, 12), 0, dp(this@MainActivity, 14), 0)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(this@MainActivity, 38))
            enableExpressivePress()
            setOnClickListener { RemoraTheme.haptic(it); showTvSwitcher() }
        }
        statusDot = View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(p.inkMuted) }
            layoutParams = LinearLayout.LayoutParams(dp(this@MainActivity, 8), dp(this@MainActivity, 8)).apply {
                marginEnd = dp(this@MainActivity, 8)
            }
        }
        tvChip.addView(statusDot)
        tvTitleText = TextView(this).apply {
            text = "${TvStore.activeName(prefs)} ▾"
            textSize = 14f; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); setTextColor(p.ink)
            maxLines = 1
        }
        tvChip.addView(tvTitleText)
        val gearBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_settings); imageTintList = ColorStateList.valueOf(p.ink)
            val pad = dp(this@MainActivity, 9)
            setPadding(pad, pad, pad, pad)
            background = RemoraTheme.rippleSurface(p.surface, dpf(this@MainActivity, 19f), p.border)
            layoutParams = LinearLayout.LayoutParams(dp(this@MainActivity, 38), dp(this@MainActivity, 38))
            enableExpressivePress()
            setOnClickListener { RemoraTheme.haptic(it); startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
        }
        topBar.addView(tvChip)
        topBar.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        topBar.addView(gearBtn)
        mainCol.addView(topBar)

        // ── 2. Hero Action Strip (normal compact height) ─────────────────────
        val heroStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this@MainActivity, 50)).apply {
                topMargin = dp(this@MainActivity, 10)
                bottomMargin = dp(this@MainActivity, 8)
            }
        }
        addGaps(
            heroStrip, dp(this, 8),
            iconLabelPill(R.drawable.ic_power, "Power", p.danger, Color.WHITE, p, 1.1f) { onPowerTap() },
            iconLabelPill(R.drawable.ic_screen_off, "Screen", p.surface, p.ink, p, 1f) {
                Thread { if (screenOff) client.turnOnScreen() else client.turnOffScreen(); screenOff = !screenOff }.start()
            },
            iconLabelPill(R.drawable.ic_input, "Input", p.surface, p.ink, p, 1f) { showInputPicker() },
            iconLabelPill(R.drawable.ic_mute, "Mute", p.surface, p.ink, p, 1f) { sendKey("MUTE") }
        )
        mainCol.addView(heroStrip)

        // ── 3. App Launcher Strip ────────────────────────────────────────────
        val shortcuts = AppShortcuts.get(prefs).take(8)
        shortcuts.chunked(4).forEach { rowApps ->
            val appRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this@MainActivity, 38)).apply {
                    bottomMargin = dp(this@MainActivity, 8)
                }
            }
            rowApps.forEachIndexed { idx, sc ->
                val (bg, fg) = appBrandColors(sc.id, sc.label, p)
                val btn = textPill(sc.label, bg, fg, p, 1f, 12.5f) { Thread { client.launchApp(sc.id) }.start() }.apply {
                    if (idx > 0) (layoutParams as LinearLayout.LayoutParams).marginStart = dp(this@MainActivity, 8)
                }
                appRow.addView(btn)
            }
            mainCol.addView(appRow)
        }

        mainCol.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(1, 0, 1f) })

        // ── 4. Center Cluster: Vol + Google-Style D-Pad / Touchpad + Brt/Ch ──
        val centerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this@MainActivity, 232))
        }
        val volPill = buildVerticalPill("VOL", p.accent, p, true) { lvl ->
            currentVol = lvl
            Thread { if (client.volumeNeedsKeys) client.settleVolume(lvl) else client.setVolume(lvl) }.start()
        }
        val centerStage = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(this@MainActivity, 224), 1f).apply {
                marginStart = dp(this@MainActivity, 10); marginEnd = dp(this@MainActivity, 10)
            }
        }
        dpadCircle = buildGoogleStyleDpad(p).apply {
            layoutParams = FrameLayout.LayoutParams(dp(this@MainActivity, 224), dp(this@MainActivity, 224), Gravity.CENTER)
        }
        padCircle = buildCircularTouchpad(p).apply {
            layoutParams = FrameLayout.LayoutParams(dp(this@MainActivity, 224), dp(this@MainActivity, 224), Gravity.CENTER)
        }
        numpadPanel = buildCompactNumpad(p).apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(this@MainActivity, 224), Gravity.CENTER)
        }
        centerStage.addView(dpadCircle); centerStage.addView(padCircle); centerStage.addView(numpadPanel)
        syncCenterStage()

        val useCh = prefs.getBoolean("use_channel_bar", false)
        val rightPill = if (useCh) buildChannelPill(p) else buildVerticalPill("BRT", 0xFFE8A33D.toInt(), p, false) { lvl ->
            currentBrt = lvl
            Thread { client.setBrightness(lvl) }.start()
        }
        centerRow.addView(volPill); centerRow.addView(centerStage); centerRow.addView(rightPill)
        mainCol.addView(centerRow)

        mainCol.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(1, 0, 1f) })

        // ── 5. Navigation Dock: Back, Home, Pad, Type ────────────────────────
        val navDock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this@MainActivity, 50)).apply {
                bottomMargin = dp(this@MainActivity, 8)
            }
        }
        addGaps(
            navDock, dp(this, 8),
            iconLabelPill(R.drawable.ic_back, "Back", p.surfaceHigh, p.ink, p, 1f) { sendKey("BACK") },
            iconLabelPill(R.drawable.ic_home, "Home", p.surfaceHigh, p.ink, p, 1f) { sendKey("HOME") },
            iconLabelPill(R.drawable.ic_touchpad, "Pad", p.surfaceHigh, p.accent, p, 1f) {
                padMode = !padMode; numpadOpen = false; syncCenterStage()
            },
            iconLabelPill(R.drawable.ic_keyboard, "Type", p.surfaceHigh, p.ink, p, 1f) { showKeyboardDialog() }
        )
        mainCol.addView(navDock)

        // ── 6. Tools / Media / Colors Strip ──────────────────────────────────
        val toolsStage = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this@MainActivity, 40))
        }
        bottomToolsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addGaps(
                this, dp(this@MainActivity, 5),
                textPill("123", p.surface, p.ink, p, 0.9f, 11.5f) { numpadOpen = !numpadOpen; syncCenterStage() },
                textPill("Menu", p.surface, p.ink, p, 1f, 11.5f) { sendKey("MENU") },
                textPill("Media", p.surface, p.ink, p, 1f, 11.5f) { toggleBottomMode(1) },
                textPill("Colors", p.surface, p.ink, p, 1f, 11.5f) { toggleBottomMode(2) },
                textPill("Picture", p.surface, p.ink, p, 1f, 11.5f) { showPicturePicker() },
                textPill("Sound", p.surface, p.ink, p, 1f, 11.5f) { showSoundPicker() },
                textPill("Audio", p.surface, p.ink, p, 1f, 11.5f) { showAudioOutputPicker() },
                textPill("Msg", p.surface, p.ink, p, 0.9f, 11.5f) { showTvMessageDialog() }
            )
        }
        bottomMediaRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; visibility = View.GONE
            addGaps(
                this, dp(this@MainActivity, 6),
                textPill("⏪", p.surfaceHigh, p.ink, p, 1f, 13f) { sendKey("REWIND") },
                textPill("▶ Play", p.accent, p.onAccent, p, 1.3f, 12.5f) { sendKey("PLAY") },
                textPill("⏸", p.surfaceHigh, p.ink, p, 1f, 13f) { sendKey("PAUSE") },
                textPill("⏩", p.surfaceHigh, p.ink, p, 1f, 13f) { sendKey("FASTFORWARD") },
                textPill("✕", p.surface, p.inkMuted, p, 0.7f, 12f) { toggleBottomMode(0) }
            )
        }
        bottomColorRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; visibility = View.GONE
            addGaps(
                this, dp(this@MainActivity, 6),
                textPill("RED", 0xFFD32F2F.toInt(), Color.WHITE, p, 1f, 12f) { sendKey("RED") },
                textPill("GRN", 0xFF388E3C.toInt(), Color.WHITE, p, 1f, 12f) { sendKey("GREEN") },
                textPill("YLW", 0xFFFBC02D.toInt(), Color.BLACK, p, 1f, 12f) { sendKey("YELLOW") },
                textPill("BLU", 0xFF1976D2.toInt(), Color.WHITE, p, 1f, 12f) { sendKey("BLUE") },
                textPill("✕", p.surface, p.inkMuted, p, 0.7f, 12f) { toggleBottomMode(0) }
            )
        }
        toolsStage.addView(bottomToolsRow); toolsStage.addView(bottomMediaRow); toolsStage.addView(bottomColorRow)
        mainCol.addView(toolsStage)

        setContentView(mainCol)
    }

    private fun syncCenterStage() {
        dpadCircle.visibility = if (!padMode && !numpadOpen) View.VISIBLE else View.GONE
        padCircle.visibility = if (padMode && !numpadOpen) View.VISIBLE else View.GONE
        numpadPanel.visibility = if (numpadOpen) View.VISIBLE else View.GONE
    }

    private fun toggleBottomMode(target: Int) {
        bottomMode = if (bottomMode == target) 0 else target
        bottomToolsRow.visibility = if (bottomMode == 0) View.VISIBLE else View.GONE
        bottomMediaRow.visibility = if (bottomMode == 1) View.VISIBLE else View.GONE
        bottomColorRow.visibility = if (bottomMode == 2) View.VISIBLE else View.GONE
    }

    private fun buildGoogleStyleDpad(p: Palette): View {
        val ring = FrameLayout(this).apply {
            background = RemoraTheme.circleSurface(p.surface, p.border)
        }
        fun chevron(rot: Float, key: String, grav: Int, wDp: Int, hDp: Int): ImageView = ImageView(this).apply {
            setImageResource(R.drawable.ic_back)
            imageTintList = ColorStateList.valueOf(p.inkMuted)
            rotation = rot
            val pad = dp(this@MainActivity, 16)
            setPadding(pad, pad, pad, pad)
            layoutParams = FrameLayout.LayoutParams(dp(this@MainActivity, wDp), dp(this@MainActivity, hDp), grav)
            setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { RemoraTheme.haptic(v); holds.begin(key); sendKey(key); scheduleRepeat(key) }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> holds.end(key)
                }
                true
            }
        }
        ring.addView(chevron(90f, "UP", Gravity.TOP or Gravity.CENTER_HORIZONTAL, 96, 62))
        ring.addView(chevron(270f, "DOWN", Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 96, 62))
        ring.addView(chevron(0f, "LEFT", Gravity.START or Gravity.CENTER_VERTICAL, 62, 96))
        ring.addView(chevron(180f, "RIGHT", Gravity.END or Gravity.CENTER_VERTICAL, 62, 96))

        val okCenter = View(this).apply {
            background = RemoraTheme.circleSurface(p.surfaceHigh, p.border)
            layoutParams = FrameLayout.LayoutParams(dp(this@MainActivity, 88), dp(this@MainActivity, 88), Gravity.CENTER)
            enableExpressivePress(0.92f)
            setOnClickListener { RemoraTheme.haptic(it); sendKey("ENTER") }
        }
        ring.addView(okCenter)
        return ring
    }

    private fun buildCircularTouchpad(p: Palette): View {
        var lx = 0f; var ly = 0f; var mv = false
        return TextView(this).apply {
            text = "Touchpad\nSwipe · Tap to click"
            textSize = 12.5f; gravity = Gravity.CENTER; setTextColor(p.inkMuted)
            background = RemoraTheme.circleSurface(p.surface, p.border, dp(this@MainActivity, 1), p.accent)
            setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { lx = ev.x; ly = ev.y; mv = false }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (ev.x - lx).toInt(); val dy = (ev.y - ly).toInt()
                        if (abs(dx) > 2 || abs(dy) > 2) { mv = true; lx = ev.x; ly = ev.y; Thread { client.pointerMove(dx, dy) }.start() }
                    }
                    MotionEvent.ACTION_UP -> if (!mv) { RemoraTheme.haptic(v); Thread { client.pointerClick() }.start() }
                }
                true
            }
        }
    }

    private fun buildCompactNumpad(p: Palette): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            background = RemoraTheme.rippleSurface(p.surface, dpf(this@MainActivity, 24f), p.border)
            setPadding(dp(this@MainActivity, 10), dp(this@MainActivity, 10), dp(this@MainActivity, 10), dp(this@MainActivity, 10))
        }
        fun k(label: String, key: String = label) = textPill(label, p.surfaceHigh, p.ink, p, 1f, 13f) { sendKey(key) }
        fun r(vararg v: View) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                    bottomMargin = dp(this@MainActivity, 5)
                }
            }
            addGaps(row, dp(this, 5), *v)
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
        val trackBg = GradientDrawable().apply { cornerRadius = dpf(this@MainActivity, 26f); setColor(p.surface) }
        val fillShape = GradientDrawable().apply {
            cornerRadius = dpf(this@MainActivity, 26f)
            setColor(Color.argb(72, Color.red(fillColor), Color.green(fillColor), Color.blue(fillColor)))
        }
        val clip = ClipDrawable(fillShape, Gravity.BOTTOM, ClipDrawable.VERTICAL).apply {
            level = (if (isVol) currentVol else currentBrt) * 100
        }
        if (isVol) volFill = clip else brtFill = clip

        val pill = FrameLayout(this).apply {
            background = LayerDrawable(arrayOf<Drawable>(trackBg, clip))
            layoutParams = LinearLayout.LayoutParams(dp(this@MainActivity, 52), dp(this@MainActivity, 224))
        }
        val lbl = TextView(this).apply {
            text = "$tag\n${if (isVol) currentVol else currentBrt}"
            textSize = 10.5f; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER; setTextColor(p.ink)
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        }
        if (isVol) volText = lbl else brtText = lbl

        pill.addView(TextView(this).apply {
            text = "+"; textSize = 16f; gravity = Gravity.CENTER; setTextColor(p.inkMuted)
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(this@MainActivity, 48), Gravity.TOP)
        })
        pill.addView(lbl)
        pill.addView(TextView(this).apply {
            text = "−"; textSize = 16f; gravity = Gravity.CENTER; setTextColor(p.inkMuted)
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(this@MainActivity, 48), Gravity.BOTTOM)
        })

        var downY = 0f; var dragging = false
        pill.setOnTouchListener { v, ev ->
            val h = v.height.coerceAtLeast(1)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downY = ev.y; dragging = false; true }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(ev.y - downY) > dp(this, 10)) {
                        dragging = true
                        val pct = ((1f - (ev.y / h)) * 100).toInt().coerceIn(0, 100)
                        clip.level = pct * 100
                        lbl.text = "$tag\n$pct"
                        if (isVol) currentVol = pct else currentBrt = pct
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    RemoraTheme.haptic(v)
                    if (dragging) onCommit(if (isVol) currentVol else currentBrt)
                    else if (ev.y < h / 2f) {
                        if (isVol) stepVolume(+1) else onCommit((currentBrt + 5).coerceAtMost(100))
                    } else {
                        if (isVol) stepVolume(-1) else onCommit((currentBrt - 5).coerceAtLeast(0))
                    }
                    true
                }
                else -> false
            }
        }
        return pill
    }

    private fun buildChannelPill(p: Palette): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = RemoraTheme.rippleSurface(p.surface, dpf(this@MainActivity, 26f), p.border)
        layoutParams = LinearLayout.LayoutParams(dp(this@MainActivity, 52), dp(this@MainActivity, 224))
        addView(TextView(this@MainActivity).apply {
            text = "CH\n▲"; textSize = 12f; gravity = Gravity.CENTER; setTextColor(p.ink)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            setOnClickListener { RemoraTheme.haptic(it); sendKey("CHANNELUP") }
        })
        addView(TextView(this@MainActivity).apply {
            text = "▼\nCH"; textSize = 12f; gravity = Gravity.CENTER; setTextColor(p.ink)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            setOnClickListener { RemoraTheme.haptic(it); sendKey("CHANNELDOWN") }
        })
    }

    private fun appBrandColors(id: String, label: String, p: Palette): Pair<Int, Int> = when {
        id.contains("youtube", true) || label.equals("YouTube", true) -> 0xFFC4161C.toInt() to Color.WHITE
        id.contains("netflix", true) || label.equals("Netflix", true) -> 0xFF9E0B10.toInt() to Color.WHITE
        id.contains("amazon", true) || label.contains("Prime", true) -> 0xFF006B9E.toInt() to Color.WHITE
        id.contains("disney", true) || label.contains("Disney", true) -> 0xFF0B1E6D.toInt() to Color.WHITE
        else -> p.surfaceHigh to p.ink
    }

    private fun iconLabelPill(iconRes: Int, label: String, bg: Int, fg: Int, p: Palette, weight: Float, onTap: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            background = RemoraTheme.rippleSurface(bg, dpf(this@MainActivity, 20f), p.border)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, weight)
            enableExpressivePress()
            setOnClickListener { RemoraTheme.haptic(it); onTap() }
            addView(ImageView(this@MainActivity).apply {
                setImageResource(iconRes); imageTintList = ColorStateList.valueOf(fg)
                layoutParams = LinearLayout.LayoutParams(dp(this@MainActivity, 18), dp(this@MainActivity, 18))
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
            background = RemoraTheme.rippleSurface(bg, dpf(this@MainActivity, 18f), p.border)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, weight)
            enableExpressivePress()
            setOnClickListener { RemoraTheme.haptic(it); onTap() }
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
        val p = RemoraTheme.palette(this)
        Thread {
            val presence = client.probePresence(2000)
            val state = if (presence is WebOsClient.Presence.On) client.getTvState() else null
            uiHandler.post {
                if (isFinishing) return@post
                updatePresenceUi(presence, p)
                state?.volume?.let { v ->
                    currentVol = v
                    if (::volText.isInitialized) { volText.text = "VOL\n$v"; volFill.level = v * 100 }
                }
                state?.brightness?.let { b ->
                    currentBrt = b
                    if (::brtText.isInitialized) { brtText.text = "BRT\n$b"; brtFill.level = b * 100 }
                }
            }
            stopWatching = client.watchPower { live -> uiHandler.post { if (!isFinishing) updatePresenceUi(live, p) } }
            stopWatchingFg = client.watchForegroundApp { appId ->
                uiHandler.post {
                    if (!isFinishing && ::tvTitleText.isInitialized) {
                        val base = TvStore.activeName(prefs)
                        tvTitleText.text = if (appId != null) "$base · ${friendlyAppName(appId)} ▾" else "$base ▾"
                    }
                }
            }
            stopWatchingVol = client.watchVolume { st ->
                uiHandler.post {
                    if (!isFinishing) updateVolumeUi(st.volume)
                }
            }
        }.start()
    }

    private fun stepVolume(delta: Int) {
        updateVolumeUi((currentVol + delta).coerceIn(0, 100))
        sendKey(if (delta > 0) "VOLUMEUP" else "VOLUMEDOWN")
    }

    private fun updateVolumeUi(v: Int) {
        currentVol = v
        if (::volText.isInitialized) {
            volText.text = "VOL\n$v"
            volFill.level = v * 100
        }
    }

    private fun friendlyAppName(appId: String): String = when {
        appId.contains("youtube", true) -> "YouTube"
        appId.contains("netflix", true) -> "Netflix"
        appId.contains("amazon", true) -> "Prime"
        appId.contains("disney", true) -> "Disney+"
        appId.contains("livetv", true) -> "Live TV"
        appId.contains("hdmi", true) -> appId.substringAfterLast('.').uppercase()
        else -> appId.substringAfterLast('.').replaceFirstChar { it.uppercase() }
    }

    private fun updatePresenceUi(presence: WebOsClient.Presence, p: Palette) {
        val dot = statusDot.background as? GradientDrawable ?: return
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

    private fun showPicturePicker() {
        val modes = arrayOf("vivid", "standard", "eco", "cinema", "sports", "game", "filmmaker")
        AlertDialog.Builder(this).setTitle("Picture Mode").setItems(modes) { _, i ->
            Thread { client.setPictureMode(modes[i]) }.start()
        }.show()
    }

    private fun showSoundPicker() {
        val modes = arrayOf("aiSoundPlus", "standard", "cinema", "clearVoice", "sports", "music", "game")
        AlertDialog.Builder(this).setTitle("Sound Mode").setItems(modes) { _, i ->
            Thread { client.setSoundMode(modes[i]) }.start()
        }.show()
    }

    private fun showAudioOutputPicker() {
        val outputs = arrayOf(
            "tv_speaker" to "TV Speaker",
            "external_arc" to "HDMI ARC",
            "external_optical" to "Optical",
            "bt_soundbar" to "Bluetooth",
            "headphone" to "Headphones"
        )
        AlertDialog.Builder(this).setTitle("Audio Output").setItems(outputs.map { it.second }.toTypedArray()) { _, i ->
            Thread { client.changeSoundOutput(outputs[i].first) }.start()
        }.show()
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
