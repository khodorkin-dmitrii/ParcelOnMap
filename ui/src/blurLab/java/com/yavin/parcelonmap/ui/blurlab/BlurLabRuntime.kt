package com.yavin.parcelonmap.ui.blurlab

import android.os.Build
import android.os.SystemClock
import android.os.Trace
import androidx.core.os.trace
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.isActive
import java.util.concurrent.atomic.AtomicInteger

internal class LabClock {
    var seconds by mutableDoubleStateOf(0.0)
    var playing by mutableStateOf(false)
    var generation by mutableIntStateOf(0)
    fun restart() { seconds = 0.0; generation++; playing = false }
}

@Composable
internal fun rememberLabClock(active: Boolean): LabClock {
    val clock = remember { LabClock() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    if (active) LaunchedEffect(clock, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow { clock.playing }.collect { playing ->
                // Pause ends the loop at the next frame; resume starts a new time anchor.
                if (playing) {
                    var previous = withFrameNanos { it }
                    while (isActive && clock.playing) {
                        val now = withFrameNanos { it }
                        clock.seconds += (now - previous) / 1_000_000_000.0
                        previous = now
                    }
                }
            }
        }
    }
    return clock
}

/** CPU command scopes only; these are never labelled as GPU duration. */
internal inline fun <T> labTrace(enabled: Boolean, name: String, block: () -> T): T {
    return if (enabled) trace("BlurLab.$name", block) else block()
}

internal object LabAsyncTrace {
    private val ids = AtomicInteger()
    fun begin(enabled: Boolean, name: String): Int {
        val id = ids.incrementAndGet()
        if (enabled && Build.VERSION.SDK_INT >= 29) Trace.beginAsyncSection("BlurLab.$name", id)
        return id
    }
    fun end(enabled: Boolean, name: String, id: Int) {
        if (enabled && Build.VERSION.SDK_INT >= 29) Trace.endAsyncSection("BlurLab.$name", id)
    }
}

internal fun labNow(): Long = SystemClock.elapsedRealtimeNanos()

/** Plain counters: draw/capture updates do not trigger UI recomposition. */
internal class LabDiagnostics {
    var measurement: LabSnapshotSamples? = null
    var requested = 0L
    var received = 0L
    var failures = 0L
    var requestNs = 0L
    var callbackNs = 0L
    var publishedNs = 0L
    var frameRequestNs = 0L
    var frameCallbackNs = 0L
    var drawnNs = 0L
    var sourceWidth = 0
    var sourceHeight = 0
    var frameWidth = 0
    var frameHeight = 0
    var layerWidth = 0
    var layerHeight = 0
    var panelWidth = 0
    var panelHeight = 0
    var processingNs = 0L
    var cpuRequestNs = 0L
    var firstCallbackNs = 0L
    fun description(): String {
        val rate = if (received > 1 && callbackNs > firstCallbackNs) (received - 1) * 1e9 / (callbackNs - firstCallbackNs) else 0.0
        val age = if (drawnNs >= frameRequestNs && frameRequestNs != 0L) (drawnNs - frameRequestNs) / 1e6 else 0.0
        return "Requests $requested · callbacks $received · failures $failures\n" +
            "Session callbacks %.1f Hz (includes pauses)\n".format(rate) +
            "Bitmap input %d×%d · snapshot frame %d×%d\n".format(sourceWidth, sourceHeight, frameWidth, frameHeight) +
            "Effect surface (local px) %d×%d\n".format(layerWidth, layerHeight) +
            "CPU request %.2f ms · processing %.2f ms\n".format(cpuRequestNs / 1e6, processingNs / 1e6) +
            "Draw − frame request %.1f ms (not source pixel age)".format(age)
    }
}
