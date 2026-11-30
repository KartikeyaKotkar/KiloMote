package com.remora.tv.ui

import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.remora.tv.data.TvStore
import com.remora.tv.net.WebOsClient

class TvDetailActivity : ComponentActivity() {

    private val prefs by lazy { getSharedPreferences("webos", Context.MODE_PRIVATE) }
    private val client by lazy { WebOsClient(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val tvId = intent.getStringExtra("tv_id") ?: TvStore.activeId(prefs)
        val tv = TvStore.list(prefs).firstOrNull { it.id == tvId } ?: run { finish(); return }

        setContent {
            RemoraTheme {
                var name by remember { mutableStateOf(tv.name) }
                var ip by remember { mutableStateOf(tv.ip) }
                var mac by remember { mutableStateOf(tv.mac) }
                var confirmRemove by remember { mutableStateOf(false) }

                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .systemBarsPadding()
                            .verticalScroll(rememberScrollState())
                            .padding(20.dp)
                    ) {
                        Text(tv.name, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(16.dp))
                        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("TV Name") }, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(value = ip, onValueChange = { ip = it }, label = { Text("IP Address") }, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(value = mac, onValueChange = { mac = it }, label = { Text("MAC Address(es)") }, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(22.dp))
                        Button(
                            onClick = {
                                TvStore.update(prefs, tv.id, name, ip.trim(), mac.trim())
                                client.resetConnection()
                                Toast.makeText(this@TvDetailActivity, "Saved", Toast.LENGTH_SHORT).show()
                                finish()
                            },
                            modifier = Modifier.fillMaxWidth().height(50.dp)
                        ) { Text("Save") }
                        Spacer(Modifier.height(10.dp))
                        FilledTonalButton(
                            onClick = { confirmRemove = true },
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) { Text("Remove TV", color = MaterialTheme.colorScheme.error) }
                    }
                }

                if (confirmRemove) {
                    AlertDialog(
                        onDismissRequest = { confirmRemove = false },
                        title = { Text("Remove ${tv.name}?") },
                        confirmButton = {
                            TextButton(onClick = {
                                TvStore.remove(prefs, tv.id)
                                client.resetConnection()
                                finish()
                            }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
                        },
                        dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } }
                    )
                }
            }
        }
    }
}
