package com.yavin.parcelonmap.benchmark

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.ContextCompat
import com.yavin.parcelonmap.ui.blurlab.BlurLabScreen
import com.yavin.parcelonmap.ui.blurlab.LabBenchmarkSession
import com.yavin.parcelonmap.ui.theme.AppThemeMode
import com.yavin.parcelonmap.ui.theme.ParcelOnMapTheme
import java.io.File

/** Benchmark-only entry point: same Lab renderer, no production navigation or stored settings writes. */
class BlurBenchmarkActivity : ComponentActivity() {
    private lateinit var session: LabBenchmarkSession
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (val command = intent.getStringExtra("command")) {
                "capture" -> setResultExtras(session.capture())
                "export" -> {
                    val file = File(getExternalFilesDir(null), "blur-benchmark/session.json")
                    file.parentFile?.mkdirs(); file.writeText(session.export())
                }
                "reset", "arm" -> session.command(command)
            }
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); enableEdgeToEdge()
        session = LabBenchmarkSession(requireNotNull(intent.getStringExtra("scenario")))
        ContextCompat.registerReceiver(this, receiver, IntentFilter("com.yavin.parcelonmap.BLUR_BENCHMARK"), ContextCompat.RECEIVER_EXPORTED)
        setContent {
            ParcelOnMapTheme(themeMode = AppThemeMode.Dark, dynamicColor = false) {
                BlurLabScreen(session.preset.screen, session.preset.id, true, { finish() }, session)
            }
        }
    }
    override fun onDestroy() { unregisterReceiver(receiver); super.onDestroy() }
}
