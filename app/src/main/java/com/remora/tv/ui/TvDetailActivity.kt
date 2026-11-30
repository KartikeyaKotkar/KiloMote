package com.remora.tv.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.remora.tv.data.TvStore
import com.remora.tv.net.WebOsClient
import com.remora.tv.ui.RemoraTheme.dp
import com.remora.tv.ui.RemoraTheme.dpf
import com.remora.tv.ui.RemoraTheme.enableExpressivePress

class TvDetailActivity : Activity() {

    private val prefs by lazy { getSharedPreferences("webos", Context.MODE_PRIVATE) }
    private val client by lazy { WebOsClient(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tvId = intent.getStringExtra("tv_id") ?: TvStore.activeId(prefs)
        val tv = TvStore.list(prefs).firstOrNull { it.id == tvId } ?: run { finish(); return }

        val p = RemoraTheme.palette(this)
        RemoraTheme.applySystemBars(this, p)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(p.bg)
            setPadding(dp(this@TvDetailActivity, 20), dp(this@TvDetailActivity, 24), dp(this@TvDetailActivity, 20), dp(this@TvDetailActivity, 20))
        }

        root.addView(TextView(this).apply {
            text = tv.name
            textSize = 26f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(p.ink)
            setPadding(0, 0, 0, dp(this@TvDetailActivity, 16))
        })

        fun field(label: String, value: String): EditText {
            root.addView(TextView(this).apply {
                text = label; textSize = 12f; setTextColor(p.inkMuted)
                setPadding(0, dp(this@TvDetailActivity, 8), 0, dp(this@TvDetailActivity, 4))
            })
            return EditText(this).apply {
                setText(value); setTextColor(p.ink); setHintTextColor(p.inkMuted)
                background = RemoraTheme.rippleSurface(p.surface, dpf(this@TvDetailActivity, 14f), p.border)
                setPadding(dp(this@TvDetailActivity, 14), dp(this@TvDetailActivity, 12), dp(this@TvDetailActivity, 14), dp(this@TvDetailActivity, 12))
                root.addView(this)
            }
        }

        val nameInput = field("TV Name", tv.name)
        val ipInput = field("IP Address", tv.ip)
        val macInput = field("MAC Address(es) for Wake-on-LAN", tv.mac)

        root.addView(TextView(this).apply {
            text = "Save"
            textSize = 15f; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER; setTextColor(p.onAccent)
            background = RemoraTheme.rippleSurface(p.accent, dpf(this@TvDetailActivity, 26f), p.border)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this@TvDetailActivity, 52)).apply {
                topMargin = dp(this@TvDetailActivity, 20)
            }
            enableExpressivePress()
            setOnClickListener {
                TvStore.update(prefs, tv.id, nameInput.text.toString(), ipInput.text.toString().trim(), macInput.text.toString().trim())
                client.resetConnection()
                Toast.makeText(this@TvDetailActivity, "Saved", Toast.LENGTH_SHORT).show()
                finish()
            }
        })

        root.addView(TextView(this).apply {
            text = "Remove TV"
            textSize = 15f; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER; setTextColor(p.danger)
            background = RemoraTheme.rippleSurface(p.surface, dpf(this@TvDetailActivity, 26f), p.border)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this@TvDetailActivity, 48)).apply {
                topMargin = dp(this@TvDetailActivity, 10)
            }
            enableExpressivePress()
            setOnClickListener {
                AlertDialog.Builder(this@TvDetailActivity)
                    .setTitle("Remove ${tv.name}?")
                    .setPositiveButton("Remove") { _, _ ->
                        TvStore.remove(prefs, tv.id)
                        client.resetConnection()
                        finish()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        })

        setContentView(ScrollView(this).apply { setBackgroundColor(p.bg); addView(root) })
    }
}
