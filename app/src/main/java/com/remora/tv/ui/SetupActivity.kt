package com.remora.tv.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.remora.tv.data.TvStore
import com.remora.tv.net.TvDiscovery
import com.remora.tv.net.WebOsClient

class SetupActivity : ComponentActivity() {

    private val client by lazy { WebOsClient(this) }
    private val prefs by lazy { getSharedPreferences("webos", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val addingExtra = intent.getBooleanExtra("add_tv", false)
        if (addingExtra) TvStore.beginAdd(prefs)

        setContent {
            RemoraTheme {
                SetupScreen(addingExtra)
            }
        }
    }

    @Composable
    private fun SetupScreen(addingExtra: Boolean) {
        var scanning by remember { mutableStateOf(true) }
        var status by remember { mutableStateOf("Scanning local network…") }
        var found by remember { mutableStateOf<List<TvDiscovery.Found>>(emptyList()) }
        var showIpDialog by remember { mutableStateOf(false) }
        var namePromptUdn by remember { mutableStateOf<String?>(null) }

        BackHandler(enabled = addingExtra) {
            TvStore.cancelAdd(prefs)
            finish()
        }

        fun rescan() {
            scanning = true
            status = "Scanning Wi-Fi & hotspot for LG webOS TVs…"
            found = emptyList()
            Thread {
                val res = TvDiscovery.discoverDetailed(this)
                runOnUiThread {
                    scanning = false
                    found = res
                    status = if (res.isEmpty()) "No TVs found automatically. Make sure TV is on, or enter IP." else "Tap a TV to pair:"
                }
            }.start()
        }

        fun pairTv(ip: String, udn: String?) {
            scanning = true
            status = "Connecting to $ip… Accept the prompt on your TV."
            Thread {
                val resolvedUdn = udn ?: TvDiscovery.fingerprint(this, ip)
                client.saveTvIp(ip)
                prefs.edit().remove("client_key").apply()
                val res = client.pair(30_000)
                runOnUiThread {
                    scanning = false
                    when (res) {
                        is WebOsClient.Result.Success -> namePromptUdn = resolvedUdn ?: ""
                        is WebOsClient.Result.NeedsPairing -> status = "Pairing timed out. Tap TV again and accept on screen."
                        is WebOsClient.Result.Error -> {
                            status = "Failed: ${res.message}"
                            Toast.makeText(this, res.message, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }.start()
        }

        LaunchedEffect(Unit) { rescan() }

        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .padding(20.dp)
            ) {
                Text(
                    text = if (addingExtra) "Add another TV" else "Find your LG TV",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(6.dp))
                Text(status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(14.dp))
                if (scanning) {
                    CircularProgressIndicator(modifier = Modifier.size(32.dp))
                    Spacer(Modifier.height(12.dp))
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(found) { tv ->
                        val existing = TvStore.match(prefs, tv.ip, tv.udn)
                        ElevatedCard(
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier.fillMaxWidth().clickable {
                                if (existing != null) {
                                    TvStore.switchTo(prefs, existing.id)
                                    finishToMain()
                                } else {
                                    pairTv(tv.ip, tv.udn)
                                }
                            }
                        ) {
                            Column(Modifier.padding(18.dp)) {
                                Text(existing?.name ?: "LG webOS TV", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    if (existing != null) "${tv.ip} · Saved (tap to switch)" else tv.ip,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(onClick = { rescan() }, modifier = Modifier.weight(1f).height(50.dp)) {
                        Text("Rescan")
                    }
                    Button(onClick = { showIpDialog = true }, modifier = Modifier.weight(1f).height(50.dp)) {
                        Text("Enter IP")
                    }
                }
            }
        }

        if (showIpDialog) {
            var ip by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { showIpDialog = false },
                title = { Text("TV IP Address") },
                text = {
                    OutlinedTextField(value = ip, onValueChange = { ip = it }, placeholder = { Text("192.168.1.50") }, singleLine = true)
                },
                confirmButton = {
                    TextButton(onClick = {
                        showIpDialog = false
                        val trimmed = ip.trim()
                        if (trimmed.isNotEmpty()) pairTv(trimmed, null)
                    }) { Text("Connect") }
                },
                dismissButton = {
                    TextButton(onClick = { showIpDialog = false }) { Text("Cancel") }
                }
            )
        }

        namePromptUdn?.let { udn ->
            var name by remember { mutableStateOf(TvStore.nextDefaultName(prefs)) }
            AlertDialog(
                onDismissRequest = {},
                title = { Text("Name this TV") },
                text = {
                    OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true)
                },
                confirmButton = {
                    TextButton(onClick = {
                        TvStore.addFromLive(prefs, name, udn)
                        namePromptUdn = null
                        finishToMain()
                    }) { Text("Save") }
                }
            )
        }
    }

    private fun finishToMain() {
        startActivity(Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
        })
        finish()
    }
}
