package com.remora.tv.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.remora.tv.R
import com.remora.tv.data.AppShortcuts
import com.remora.tv.data.TvStore
import com.remora.tv.net.KeyFailGate
import com.remora.tv.net.WebOsClient
import kotlinx.coroutines.delay
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.abs

class MainActivity : ComponentActivity() {

    private val prefs by lazy { getSharedPreferences("webos", Context.MODE_PRIVATE) }
    private val client by lazy { WebOsClient(this) }
    private val keyGate = KeyFailGate()
    private val keyExecutor = ThreadPoolExecutor(
        1, 1, 10L, TimeUnit.SECONDS, LinkedBlockingQueue()
    ) { r -> Thread(r, "remora-key").apply { isDaemon = true } }.apply { allowCoreThreadTimeOut(true) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (client.tvIp.isBlank() && TvStore.list(prefs).isEmpty()) {
            startActivity(Intent(this, SetupActivity::class.java))
            finish()
            return
        }
        handleShareIntent(intent)
        setContent {
            RemoraTheme {
                RemoteScreen()
            }
        }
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

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> {
                window.decorView.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                sendKey("VOLUMEUP")
                true
            }
            KeyEvent.KEYCODE_VOLUME_DOWN -> {
                window.decorView.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                sendKey("VOLUMEDOWN")
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    override fun onResume() {
        super.onResume()
        if (prefs.getBoolean("keep_screen_on", false)) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun sendKey(key: String) {
        val queuedAt = System.currentTimeMillis()
        keyExecutor.execute {
            val res = keyGate.run(queuedAt, { it !is WebOsClient.Result.Success }) { client.pressKey(key) }
            if (res is WebOsClient.Result.NeedsPairing) {
                runOnUiThread { Toast.makeText(this, "Accept pairing on TV", Toast.LENGTH_SHORT).show() }
            }
        }
    }

    private enum class Sheet { NONE, TVS, INPUTS, PICTURE, SOUND, KEYBOARD, TV_MSG }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun RemoteScreen() {
        val view = LocalView.current
        fun haptic() = view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)

        var presence by remember { mutableStateOf<WebOsClient.Presence>(WebOsClient.Presence.Unknown) }
        var foregroundApp by remember { mutableStateOf<String?>(null) }
        var screenOff by remember { mutableStateOf(false) }
        var vol by remember { mutableIntStateOf(20) }
        var brt by remember { mutableIntStateOf(50) }
        var padMode by remember { mutableStateOf(prefs.getBoolean("touchpad_instead_of_dpad", false)) }
        var numpadOpen by remember { mutableStateOf(false) }
        var bottomMode by remember { mutableIntStateOf(0) } // 0=tools, 1=media, 2=colors
        var activeSheet by remember { mutableStateOf(Sheet.NONE) }
        var inputs by remember { mutableStateOf<List<WebOsClient.InputSource>>(emptyList()) }
        var refreshTrigger by remember { mutableIntStateOf(0) }

        val useChannelBar = prefs.getBoolean("use_channel_bar", false)
        val shortcuts = remember(refreshTrigger) { AppShortcuts.get(prefs).take(8) }
        val activeTvName = remember(refreshTrigger) { TvStore.activeName(prefs) }

        DisposableEffect(refreshTrigger) {
            var stopWatch: (() -> Unit)? = null
            var stopFg: (() -> Unit)? = null
            Thread {
                client.warmPointerSession()
                val p = client.probePresence(2000)
                val state = if (p is WebOsClient.Presence.On) client.getTvState() else null
                runOnUiThread {
                    presence = p
                    if (p is WebOsClient.Presence.On) screenOff = p.screenOff
                    state?.volume?.let { vol = it }
                    state?.brightness?.let { brt = it }
                }
                stopWatch = client.watchPower { live ->
                    runOnUiThread {
                        presence = live
                        if (live is WebOsClient.Presence.On) screenOff = live.screenOff
                    }
                }
                stopFg = client.watchForegroundApp { appId ->
                    runOnUiThread { foregroundApp = appId?.let(::friendlyAppName) }
                }
            }.start()
            onDispose {
                stopWatch?.invoke()
                stopFg?.invoke()
            }
        }

        val cs = MaterialTheme.colorScheme
        val dotColor = when (presence) {
            is WebOsClient.Presence.On -> Color(0xFF4CAF50)
            is WebOsClient.Presence.NeedsPairing -> Color(0xFFE8A33D)
            else -> cs.error
        }

        Surface(
            modifier = Modifier.fillMaxSize(),
            color = cs.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Top Header
                Row(
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val tvSrc = remember { MutableInteractionSource() }
                    Surface(
                        onClick = { haptic(); activeSheet = Sheet.TVS },
                        interactionSource = tvSrc,
                        shape = CircleShape,
                        color = cs.surfaceContainer,
                        modifier = Modifier.expressivePress(tvSrc)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (foregroundApp != null) "$activeTvName · $foregroundApp ▾" else "$activeTvName ▾",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    FilledTonalIconButton(
                        onClick = {
                            haptic()
                            startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
                        },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = cs.surfaceContainer,
                            contentColor = cs.onSurface
                        ),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(painterResource(R.drawable.ic_settings), contentDescription = "Settings", modifier = Modifier.size(20.dp))
                    }
                }

                // 2. Hero Strip (M3 Expressive connected pill group)
                val leftShape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp, topEnd = 8.dp, bottomEnd = 8.dp)
                val midShape = RoundedCornerShape(8.dp)
                val rightShape = RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp, topEnd = 24.dp, bottomEnd = 24.dp)
                Row(
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    HeroPill(R.drawable.ic_power, "Power", cs.error, cs.onError, leftShape, Modifier.weight(1.1f)) {
                        haptic()
                        Thread {
                            if (presence is WebOsClient.Presence.On) client.turnOff()
                            else client.sendWakeOnLan()
                        }.start()
                    }
                    HeroPill(R.drawable.ic_screen_off, "Screen", cs.surfaceContainer, cs.onSurface, midShape, Modifier.weight(1f)) {
                        haptic()
                        Thread {
                            if (screenOff) client.turnOnScreen() else client.turnOffScreen()
                            screenOff = !screenOff
                        }.start()
                    }
                    HeroPill(R.drawable.ic_input, "Input", cs.surfaceContainer, cs.onSurface, midShape, Modifier.weight(1f)) {
                        haptic()
                        Thread {
                            val list = client.getExternalInputList()
                            runOnUiThread {
                                if (list.isEmpty()) Toast.makeText(this@MainActivity, "TV not reachable", Toast.LENGTH_SHORT).show()
                                else { inputs = list; activeSheet = Sheet.INPUTS }
                            }
                        }.start()
                    }
                    HeroPill(R.drawable.ic_mute, "Mute", cs.surfaceContainer, cs.onSurface, rightShape, Modifier.weight(1f)) {
                        haptic(); sendKey("MUTE")
                    }
                }

                // 3. App Launcher Strip
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    shortcuts.chunked(4).forEach { rowApps ->
                        Row(
                            modifier = Modifier.fillMaxWidth().height(38.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowApps.forEach { sc ->
                                val (bg, fg) = appBrandColors(sc.id, sc.label, cs.surfaceContainerHigh, cs.onSurface)
                                TextPill(sc.label, bg, fg, Modifier.weight(1f)) {
                                    haptic(); Thread { client.launchApp(sc.id) }.start()
                                }
                            }
                        }
                    }
                }

                // 4. Center Cluster: VOL + Google-Style D-Pad / Touchpad / Numpad + BRT/CH
                Row(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    VerticalSliderPill("VOL", vol, cs.primary, cs.surfaceContainer, cs.onSurface, cs.onSurfaceVariant,
                        onStep = { up -> haptic(); sendKey(if (up) "VOLUMEUP" else "VOLUMEDOWN") },
                        onDragCommit = { lvl ->
                            vol = lvl
                            Thread { if (client.volumeNeedsKeys) client.settleVolume(lvl) else client.setVolume(lvl) }.start()
                        }
                    )

                    Box(modifier = Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        AnimatedContent(
                            targetState = if (numpadOpen) 2 else if (padMode) 1 else 0,
                            label = "centerMode"
                        ) { mode ->
                            when (mode) {
                                1 -> CircularTouchpad(
                                    onMove = { dx, dy -> Thread { client.pointerMove(dx, dy) }.start() },
                                    onClick = { haptic(); Thread { client.pointerClick() }.start() }
                                )
                                2 -> CompactNumpad { key -> haptic(); sendKey(key) }
                                else -> GoogleStyleDpad(
                                    onKey = { key -> haptic(); sendKey(key) }
                                )
                            }
                        }
                    }

                    if (useChannelBar) {
                        ChannelRockerPill(cs.surfaceContainer, cs.onSurface) { up ->
                            haptic(); sendKey(if (up) "CHANNELUP" else "CHANNELDOWN")
                        }
                    } else {
                        VerticalSliderPill("BRT", brt, Color(0xFFE8A33D), cs.surfaceContainer, cs.onSurface, cs.onSurfaceVariant,
                            onStep = { up ->
                                haptic()
                                val next = (brt + if (up) 5 else -5).coerceIn(0, 100)
                                brt = next
                                Thread { client.setBrightness(next) }.start()
                            },
                            onDragCommit = { lvl ->
                                brt = lvl
                                Thread { client.setBrightness(lvl) }.start()
                            }
                        )
                    }
                }

                // 5. Nav Dock (M3 Expressive connected pill group)
                Row(
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    HeroPill(R.drawable.ic_back, "Back", cs.surfaceContainerHigh, cs.onSurface, leftShape, Modifier.weight(1f)) {
                        haptic(); sendKey("BACK")
                    }
                    HeroPill(R.drawable.ic_home, "Home", cs.surfaceContainerHigh, cs.onSurface, midShape, Modifier.weight(1f)) {
                        haptic(); sendKey("HOME")
                    }
                    HeroPill(
                        R.drawable.ic_touchpad,
                        if (padMode) "D-Pad" else "Pad",
                        if (padMode) cs.primary else cs.surfaceContainerHigh,
                        if (padMode) cs.onPrimary else cs.primary,
                        midShape,
                        Modifier.weight(1f)
                    ) {
                        haptic(); padMode = !padMode; numpadOpen = false
                    }
                    HeroPill(R.drawable.ic_keyboard, "Type", cs.surfaceContainerHigh, cs.onSurface, rightShape, Modifier.weight(1f)) {
                        haptic(); activeSheet = Sheet.KEYBOARD
                    }
                }

                // 6. Tools / Media / Colors Strip
                AnimatedContent(targetState = bottomMode, label = "toolsMode") { mode ->
                    Row(
                        modifier = Modifier.fillMaxWidth().height(40.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        when (mode) {
                            1 -> {
                                TextPill("⏪", cs.surfaceContainerHigh, cs.onSurface, Modifier.weight(1f)) { haptic(); sendKey("REWIND") }
                                TextPill("▶ Play", cs.primary, cs.onPrimary, Modifier.weight(1.3f)) { haptic(); sendKey("PLAY") }
                                TextPill("⏸", cs.surfaceContainerHigh, cs.onSurface, Modifier.weight(1f)) { haptic(); sendKey("PAUSE") }
                                TextPill("⏩", cs.surfaceContainerHigh, cs.onSurface, Modifier.weight(1f)) { haptic(); sendKey("FASTFORWARD") }
                                TextPill("✕", cs.surfaceContainer, cs.onSurfaceVariant, Modifier.weight(0.7f)) { haptic(); bottomMode = 0 }
                            }
                            2 -> {
                                TextPill("RED", Color(0xFFD32F2F), Color.White, Modifier.weight(1f)) { haptic(); sendKey("RED") }
                                TextPill("GRN", Color(0xFF388E3C), Color.White, Modifier.weight(1f)) { haptic(); sendKey("GREEN") }
                                TextPill("YLW", Color(0xFFFBC02D), Color.Black, Modifier.weight(1f)) { haptic(); sendKey("YELLOW") }
                                TextPill("BLU", Color(0xFF1976D2), Color.White, Modifier.weight(1f)) { haptic(); sendKey("BLUE") }
                                TextPill("✕", cs.surfaceContainer, cs.onSurfaceVariant, Modifier.weight(0.7f)) { haptic(); bottomMode = 0 }
                            }
                            else -> {
                                TextPill(
                                    "123",
                                    if (numpadOpen) cs.primary else cs.surfaceContainer,
                                    if (numpadOpen) cs.onPrimary else cs.onSurface,
                                    Modifier.weight(1f)
                                ) { haptic(); numpadOpen = !numpadOpen }
                                TextPill("Media", cs.surfaceContainer, cs.onSurface, Modifier.weight(1f)) { haptic(); bottomMode = 1 }
                                TextPill("Colors", cs.surfaceContainer, cs.onSurface, Modifier.weight(1f)) { haptic(); bottomMode = 2 }
                                TextPill("Picture", cs.surfaceContainer, cs.onSurface, Modifier.weight(1f)) { haptic(); activeSheet = Sheet.PICTURE }
                                TextPill("Sound", cs.surfaceContainer, cs.onSurface, Modifier.weight(1f)) { haptic(); activeSheet = Sheet.SOUND }
                            }
                        }
                    }
                }
            }
        }

        // ── Material 3 ModalBottomSheets ─────────────────────────────────────
        if (activeSheet != Sheet.NONE) {
            ModalBottomSheet(
                onDismissRequest = { activeSheet = Sheet.NONE },
                containerColor = cs.surfaceContainer
            ) {
                when (activeSheet) {
                    Sheet.TVS -> {
                        val tvs = TvStore.list(prefs)
                        val activeId = TvStore.activeId(prefs)
                        SheetHeader("Select TV")
                        tvs.forEach { tv ->
                            ListItem(
                                headlineContent = { Text(tv.name, fontWeight = FontWeight.SemiBold) },
                                supportingContent = { Text(tv.ip) },
                                trailingContent = if (tv.id == activeId) {{ Text("Active", color = cs.primary, fontWeight = FontWeight.Bold) }} else null,
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                modifier = Modifier.clickable {
                                    TvStore.switchTo(prefs, tv.id)
                                    client.resetConnection()
                                    activeSheet = Sheet.NONE
                                    refreshTrigger++
                                }
                            )
                        }
                        ListItem(
                            headlineContent = { Text("+ Add another TV", color = cs.primary, fontWeight = FontWeight.Bold) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clickable {
                                activeSheet = Sheet.NONE
                                startActivity(Intent(this@MainActivity, SetupActivity::class.java).putExtra("add_tv", true))
                            }
                        )
                        Spacer(Modifier.height(16.dp))
                    }
                    Sheet.INPUTS -> {
                        SheetHeader("Switch Input")
                        inputs.forEach { src ->
                            ListItem(
                                headlineContent = { Text(src.label) },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                modifier = Modifier.clickable {
                                    Thread { client.setInput(src.id) }.start()
                                    activeSheet = Sheet.NONE
                                }
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                    Sheet.PICTURE -> {
                        SheetHeader("Picture Mode")
                        listOf("vivid", "standard", "eco", "cinema", "sports", "game", "filmmaker").forEach { m ->
                            ListItem(
                                headlineContent = { Text(m.replaceFirstChar { it.uppercase() }) },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                modifier = Modifier.clickable {
                                    Thread { client.setPictureMode(m) }.start()
                                    activeSheet = Sheet.NONE
                                }
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                    Sheet.SOUND -> {
                        SheetHeader("Audio Output")
                        listOf(
                            "tv_speaker" to "TV Speaker",
                            "external_arc" to "HDMI ARC",
                            "external_optical" to "Optical",
                            "bt_soundbar" to "Bluetooth",
                            "headphone" to "Headphones"
                        ).forEach { (id, label) ->
                            ListItem(
                                headlineContent = { Text(label) },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                modifier = Modifier.clickable {
                                    Thread { client.changeSoundOutput(id) }.start()
                                    activeSheet = Sheet.NONE
                                }
                            )
                        }
                        SheetHeader("Sound Mode")
                        listOf("aiSoundPlus", "standard", "cinema", "clearVoice", "sports", "music", "game").forEach { m ->
                            ListItem(
                                headlineContent = { Text(m) },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                modifier = Modifier.clickable {
                                    Thread { client.setSoundMode(m) }.start()
                                    activeSheet = Sheet.NONE
                                }
                            )
                        }
                        ListItem(
                            headlineContent = { Text("Send Message to TV…", color = cs.primary, fontWeight = FontWeight.Bold) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clickable { activeSheet = Sheet.TV_MSG }
                        )
                        Spacer(Modifier.height(16.dp))
                    }
                    Sheet.TV_MSG -> {
                        var msg by remember { mutableStateOf("") }
                        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                            Text("Send Message to TV", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(12.dp))
                            OutlinedTextField(
                                value = msg,
                                onValueChange = { msg = it },
                                placeholder = { Text("Dinner is ready!") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = { activeSheet = Sheet.NONE }) { Text("Cancel") }
                                TextButton(onClick = {
                                    val trimmed = msg.trim()
                                    if (trimmed.isNotEmpty()) {
                                        Thread { client.showToast(trimmed) }.start()
                                        activeSheet = Sheet.NONE
                                    }
                                }) { Text("Send") }
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                    Sheet.KEYBOARD -> {
                        var text by remember { mutableStateOf("") }
                        var prev by remember { mutableStateOf("") }
                        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                            Text("TV Keyboard", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(12.dp))
                            OutlinedTextField(
                                value = text,
                                onValueChange = { cur ->
                                    text = cur
                                    val diff = cur.length - prev.length
                                    if (cur.startsWith(prev) && diff > 0) Thread { client.insertText(cur.substring(prev.length)) }.start()
                                    else if (prev.startsWith(cur) && diff < 0) Thread { client.deleteCharacters(-diff) }.start()
                                    else Thread { client.insertText(cur, replace = true) }.start()
                                    prev = cur
                                },
                                placeholder = { Text("Type to send to TV…") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(onSend = { Thread { client.sendEnterKey() }.start() }),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = { activeSheet = Sheet.NONE }) { Text("Close") }
                                TextButton(onClick = { Thread { client.sendEnterKey() }.start() }) { Text("Send Enter") }
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                    Sheet.NONE -> {}
                }
            }
        }
    }

    @Composable
    private fun SheetHeader(title: String) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
        )
    }

    @Composable
    private fun HeroPill(
        iconRes: Int,
        label: String,
        bg: Color,
        fg: Color,
        shape: RoundedCornerShape = RoundedCornerShape(20.dp),
        modifier: Modifier,
        onClick: () -> Unit
    ) {
        val src = remember { MutableInteractionSource() }
        Surface(
            onClick = onClick,
            interactionSource = src,
            shape = shape,
            color = bg,
            modifier = modifier.fillMaxHeight().expressivePress(src)
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(painterResource(iconRes), contentDescription = label, tint = fg, modifier = Modifier.size(18.dp))
                Spacer(Modifier.height(2.dp))
                Text(label, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = fg, maxLines = 1)
            }
        }
    }

    @Composable
    private fun TextPill(label: String, bg: Color, fg: Color, modifier: Modifier, onClick: () -> Unit) {
        val src = remember { MutableInteractionSource() }
        Surface(
            onClick = onClick,
            interactionSource = src,
            shape = RoundedCornerShape(18.dp),
            color = bg,
            modifier = modifier.fillMaxHeight().expressivePress(src)
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    label,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }
    }

    @Composable
    private fun GoogleStyleDpad(onKey: (String) -> Unit) {
        val cs = MaterialTheme.colorScheme
        var heldKey by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(heldKey) {
            val k = heldKey ?: return@LaunchedEffect
            delay(380)
            while (heldKey == k) {
                onKey(k)
                delay(90)
            }
        }

        Box(
            modifier = Modifier
                .size(244.dp)
                .clip(CircleShape)
                .background(cs.surfaceContainer)
                .border(1.dp, cs.outlineVariant.copy(alpha = 0.25f), CircleShape)
        ) {
            @Composable
            fun Chevron(rot: Float, key: String, align: Alignment, w: Int, h: Int) {
                Box(
                    modifier = Modifier
                        .align(align)
                        .size(w.dp, h.dp)
                        .pointerInput(key) {
                            detectTapGestures(
                                onPress = {
                                    onKey(key)
                                    heldKey = key
                                    tryAwaitRelease()
                                    heldKey = null
                                }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painterResource(R.drawable.ic_back),
                        contentDescription = key,
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(24.dp).rotate(rot)
                    )
                }
            }

            Chevron(90f, "UP", Alignment.TopCenter, 100, 62)
            Chevron(270f, "DOWN", Alignment.BottomCenter, 100, 62)
            Chevron(0f, "LEFT", Alignment.CenterStart, 62, 100)
            Chevron(180f, "RIGHT", Alignment.CenterEnd, 62, 100)

            val okSrc = remember { MutableInteractionSource() }
            Surface(
                onClick = { onKey("ENTER") },
                interactionSource = okSrc,
                shape = CircleShape,
                color = cs.surfaceContainerHigh,
                modifier = Modifier.size(88.dp).align(Alignment.Center).expressivePress(okSrc, 0.90f)
            ) {}
        }
    }

    @Composable
    private fun CircularTouchpad(onMove: (Int, Int) -> Unit, onClick: () -> Unit) {
        val cs = MaterialTheme.colorScheme
        Box(
            modifier = Modifier
                .size(244.dp)
                .clip(CircleShape)
                .background(cs.surfaceContainer)
                .border(1.dp, cs.primary.copy(alpha = 0.6f), CircleShape)
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { onClick() })
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        val dx = dragAmount.x.toInt()
                        val dy = dragAmount.y.toInt()
                        if (abs(dx) > 1 || abs(dy) > 1) onMove(dx, dy)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Text(
                "Touchpad\nSwipe · Tap to click",
                color = cs.onSurfaceVariant,
                fontSize = 12.5.sp,
                textAlign = TextAlign.Center
            )
        }
    }

    @Composable
    private fun CompactNumpad(onKey: (String) -> Unit) {
        val cs = MaterialTheme.colorScheme
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = cs.surfaceContainer,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                listOf(
                    listOf("1" to "1", "2" to "2", "3" to "3"),
                    listOf("4" to "4", "5" to "5", "6" to "6"),
                    listOf("7" to "7", "8" to "8", "9" to "9"),
                    listOf("LIST" to "LIST", "0" to "0", "OK" to "ENTER"),
                    listOf("GUIDE" to "GUIDE", "INFO" to "INFO", "EXIT" to "EXIT")
                ).forEach { row ->
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        row.forEach { (label, key) ->
                            TextPill(label, cs.surfaceContainerHigh, cs.onSurface, Modifier.weight(1f)) { onKey(key) }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun VerticalSliderPill(
        tag: String,
        level: Int,
        fillColor: Color,
        trackColor: Color,
        ink: Color,
        inkMuted: Color,
        onStep: (Boolean) -> Unit,
        onDragCommit: (Int) -> Unit
    ) {
        var display by remember(level) { mutableIntStateOf(level) }
        val animatedFrac by animateFloatAsState(display / 100f, label = tag)

        Box(
            modifier = Modifier
                .width(56.dp)
                .height(244.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(trackColor)
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        onStep(offset.y < size.height / 2f)
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragEnd = { onDragCommit(display) },
                        onDrag = { change, _ ->
                            change.consume()
                            val pct = ((1f - (change.position.y / size.height.coerceAtLeast(1))) * 100)
                                .toInt().coerceIn(0, 100)
                            display = pct
                        }
                    )
                }
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(animatedFrac.coerceIn(0f, 1f))
                    .background(fillColor.copy(alpha = 0.28f))
            )
            Column(
                modifier = Modifier.fillMaxSize().padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text("+", fontSize = 16.sp, color = inkMuted)
                Text("$tag\n$display", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = ink, textAlign = TextAlign.Center, lineHeight = 13.sp)
                Text("−", fontSize = 16.sp, color = inkMuted)
            }
        }
    }

    @Composable
    private fun ChannelRockerPill(bg: Color, ink: Color, onStep: (Boolean) -> Unit) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = bg,
            modifier = Modifier.width(56.dp).height(244.dp)
        ) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth().clickable { onStep(true) }, contentAlignment = Alignment.Center) {
                    Text("CH\n▲", fontSize = 12.sp, color = ink, textAlign = TextAlign.Center)
                }
                Box(Modifier.weight(1f).fillMaxWidth().clickable { onStep(false) }, contentAlignment = Alignment.Center) {
                    Text("▼\nCH", fontSize = 12.sp, color = ink, textAlign = TextAlign.Center)
                }
            }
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

    private fun appBrandColors(id: String, label: String, defaultBg: Color, defaultFg: Color): Pair<Color, Color> = when {
        id.contains("youtube", true) || label.equals("YouTube", true) -> Color(0xFFC4161C) to Color.White
        id.contains("netflix", true) || label.equals("Netflix", true) -> Color(0xFF9E0B10) to Color.White
        id.contains("amazon", true) || label.contains("Prime", true) -> Color(0xFF006B9E) to Color.White
        id.contains("disney", true) || label.contains("Disney", true) -> Color(0xFF0B1E6D) to Color.White
        else -> defaultBg to defaultFg
    }
}
