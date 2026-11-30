package com.remora.tv.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.remora.tv.data.AppShortcuts
import com.remora.tv.data.TvStore
import com.remora.tv.net.WebOsClient

class SettingsActivity : ComponentActivity() {

    private val prefs by lazy { getSharedPreferences("webos", Context.MODE_PRIVATE) }
    private val client by lazy { WebOsClient(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            var themeVersion by remember { mutableIntStateOf(0) }
            androidx.compose.runtime.key(themeVersion) {
                RemoraTheme {
                    SettingsScreen(onThemeChanged = { themeVersion++ })
                }
            }
        }
    }

    @Composable
    private fun SettingsScreen(onThemeChanged: () -> Unit) {
        val cs = MaterialTheme.colorScheme
        var useChannelBar by remember { mutableStateOf(prefs.getBoolean("use_channel_bar", false)) }
        var padInstead by remember { mutableStateOf(prefs.getBoolean("touchpad_instead_of_dpad", false)) }
        var keepScreenOn by remember { mutableStateOf(prefs.getBoolean("keep_screen_on", false)) }
        var isLight by remember { mutableStateOf(prefs.getBoolean(RemoraTheme.PREF_LIGHT, false)) }
        var isDynamic by remember { mutableStateOf(prefs.getBoolean(RemoraTheme.PREF_DYNAMIC, true)) }
        var shortcuts by remember { mutableStateOf(AppShortcuts.get(prefs)) }
        var loadedApps by remember { mutableStateOf<List<WebOsClient.AppInfo>?>(null) }

        val tvs = TvStore.list(prefs)
        val activeId = TvStore.activeId(prefs)

        Surface(modifier = Modifier.fillMaxSize(), color = cs.background) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 16.dp)
            ) {
                Text("Settings", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)

                SectionLabel("TVS")
                GroupCard {
                    tvs.forEach { tv ->
                        ListItem(
                            headlineContent = { Text(tv.name) },
                            supportingContent = { Text(tv.ip) },
                            trailingContent = {
                                Text(
                                    if (tv.id == activeId) "Active ›" else "›",
                                    color = if (tv.id == activeId) cs.primary else cs.onSurfaceVariant
                                )
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clickable {
                                startActivity(Intent(this@SettingsActivity, TvDetailActivity::class.java).putExtra("tv_id", tv.id))
                            }
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = cs.outlineVariant.copy(alpha = 0.3f))
                    }
                    ListItem(
                        headlineContent = { Text("Add a TV") },
                        supportingContent = { Text("Discover or enter IP manually") },
                        trailingContent = { Text("›", color = cs.onSurfaceVariant) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable {
                            startActivity(Intent(this@SettingsActivity, SetupActivity::class.java).putExtra("add_tv", true))
                        }
                    )
                }

                SectionLabel("REMOTE")
                GroupCard {
                    ToggleItem("Channel buttons instead of brightness", null, useChannelBar) {
                        useChannelBar = it
                        prefs.edit().putBoolean("use_channel_bar", it).apply()
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = cs.outlineVariant.copy(alpha = 0.3f))
                    ToggleItem("Touchpad instead of D-pad", "Pointer pad in the center", padInstead) {
                        padInstead = it
                        prefs.edit().putBoolean("touchpad_instead_of_dpad", it).apply()
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = cs.outlineVariant.copy(alpha = 0.3f))
                    ToggleItem("Keep screen on", null, keepScreenOn) {
                        keepScreenOn = it
                        prefs.edit().putBoolean("keep_screen_on", it).apply()
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = cs.outlineVariant.copy(alpha = 0.3f))
                    ListItem(
                        headlineContent = { Text("App Shortcuts (${shortcuts.size}/8)") },
                        supportingContent = { Text(shortcuts.joinToString(" · ") { it.label }.ifEmpty { "Tap to load from TV" }) },
                        trailingContent = { Text("›", color = cs.onSurfaceVariant) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable {
                            Toast.makeText(this@SettingsActivity, "Loading TV apps…", Toast.LENGTH_SHORT).show()
                            Thread {
                                val apps = client.listApps()
                                runOnUiThread {
                                    if (apps.isEmpty()) Toast.makeText(this@SettingsActivity, "Could not load apps from TV", Toast.LENGTH_SHORT).show()
                                    else loadedApps = apps
                                }
                            }.start()
                        }
                    )
                }

                SectionLabel("APPEARANCE")
                GroupCard {
                    ToggleItem("Light Theme", "Off = AMOLED Black · On = Light", isLight) {
                        isLight = it
                        prefs.edit().putBoolean(RemoraTheme.PREF_LIGHT, it).apply()
                        onThemeChanged()
                    }
                    if (Build.VERSION.SDK_INT >= 31) {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = cs.outlineVariant.copy(alpha = 0.3f))
                        ToggleItem("Dynamic M3 Color", "Match wallpaper accent", isDynamic) {
                            isDynamic = it
                            prefs.edit().putBoolean(RemoraTheme.PREF_DYNAMIC, it).apply()
                            onThemeChanged()
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }

        loadedApps?.let { apps ->
            var selectedIds by remember(apps) { mutableStateOf(shortcuts.map { it.id }.toSet()) }
            AlertDialog(
                onDismissRequest = { loadedApps = null },
                title = { Text("App Shortcuts (max 8)") },
                text = {
                    LazyColumn(modifier = Modifier.height(340.dp)) {
                        itemsIndexed(apps) { _, app ->
                            val checked = app.id in selectedIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedIds = if (checked) selectedIds - app.id
                                        else if (selectedIds.size < 8) selectedIds + app.id
                                        else {
                                            Toast.makeText(this@SettingsActivity, "Maximum 8 shortcuts", Toast.LENGTH_SHORT).show()
                                            selectedIds
                                        }
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = checked, onCheckedChange = null)
                                Text(app.title, modifier = Modifier.padding(start = 8.dp))
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val chosen = apps.filter { it.id in selectedIds }.map { AppShortcuts.Shortcut(it.id, it.title) }
                        AppShortcuts.set(prefs, chosen)
                        shortcuts = chosen
                        loadedApps = null
                    }) { Text("Save") }
                },
                dismissButton = {
                    TextButton(onClick = { loadedApps = null }) { Text("Cancel") }
                }
            )
        }
    }

    @Composable
    private fun SectionLabel(text: String) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 6.dp, top = 18.dp, bottom = 8.dp)
        )
    }

    @Composable
    private fun GroupCard(content: @Composable () -> Unit) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column { content() }
        }
    }

    @Composable
    private fun ToggleItem(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
        ListItem(
            headlineContent = { Text(title) },
            supportingContent = subtitle?.let { { Text(it) } },
            trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.clickable { onChange(!checked) }
        )
    }
}
