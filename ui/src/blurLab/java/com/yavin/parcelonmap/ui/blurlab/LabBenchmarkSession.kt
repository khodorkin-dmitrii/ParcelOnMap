package com.yavin.parcelonmap.ui.blurlab

import android.os.Trace
import android.os.Build
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.json.JSONArray
import org.json.JSONObject

/** Automation adapter for the existing renderer. No filesystem or JSON work during motion. */
class LabBenchmarkSession(val scenario: String) {
    val preset = BlurLabPresets.all.first { it.id == scenario.removeSuffix("_OFFSCREEN") }
    val config = preset.config.copy(
        panels = PanelLayout.Both, panelHeightDp = 180f, cornerDp = 24f, overlayAlpha = 0.68f,
        samplingMarginDp = 72f, diagnostics = false, tracing = false,
        downsample = if (scenario == "B7") 4 else 1,
        snapshotDownsample = if (preset.screen == LabScreen.Map && scenario != "C3") 4 else 1,
        appearance = if (scenario == "C3") PanelAppearance.Translucent else preset.config.appearance,
        snapshotHz = 4, adaptive = false, idleOnly = false, productionSnapshotCap = false,
        motion = if (preset.screen == LabScreen.List) MotionMode.Vertical else MotionMode.Horizontal,
        speed = MotionSpeed.Normal, complexity = ListComplexity.Normal,
        offscreenControl = scenario.endsWith("_OFFSCREEN")
    )
    internal val samples = LabSnapshotSamples()
    var resetGeneration by mutableIntStateOf(0)
        private set
    private var clock: LabClock? = null
    private var diagnostics: LabDiagnostics? = null
    private var readMetadata: (() -> JSONObject)? = null
    private var armed = false
    private var sourceReady = false
    private var sourceIssue: String? = null
    private var activeTrace: String? = null
    internal fun bind(clock: LabClock, diagnostics: LabDiagnostics, ready: Boolean, issue: String?, metadata: () -> JSONObject) {
        this.clock = clock; this.diagnostics = diagnostics; readMetadata = metadata
        sourceReady = ready; sourceIssue = issue
    }
    fun command(command: String) {
        when (command) {
            "reset" -> { check(clock?.playing == false); resetGeneration++ }
            "arm" -> { check(clock?.playing == false); armed = true }
            else -> error("Unknown benchmark command: $command")
        }
    }
    internal fun onToggle(playing: Boolean) {
        if (playing) {
            val name = if (armed) "BlurLab.measurement" else "BlurLab.warmup"
            if (armed) { samples.begin(); armed = false }
            activeTrace = name
            if (Build.VERSION.SDK_INT >= 29) Trace.beginAsyncSection(name, 1)
        } else {
            samples.end()
            activeTrace?.let { if (Build.VERSION.SDK_INT >= 29) Trace.endAsyncSection(it, 1) }; activeTrace = null
        }
    }
    internal fun metadata(c: BlurLabConfig, size: IntSize, origin: Offset?, hardware: Boolean,
        density: Float, ready: Boolean, issue: String?): JSONObject = JSONObject().apply {
        put("scenarioId", scenario); put("ready", ready); put("issue", issue ?: JSONObject.NULL)
        put("hardwareAcceleration", hardware); put("viewport", JSONArray(listOf(size.width, size.height)))
        put("origin", JSONArray(listOf(origin?.x, origin?.y))); put("density", density)
        put("panels", JSONArray(listOf(diagnostics?.panelWidth, diagnostics?.panelHeight)))
        put("panelCount", 2); put("source", c.source.name); put("acquisition", c.acquisition.name)
        put("algorithm", c.algorithm.name); put("uniformDp", c.uniformDp); put("startDp", c.startDp)
        put("appearance", c.appearance.name)
        put("endDp", c.endDp); put("samplingMarginDp", c.samplingMarginDp); put("downsampling", c.downsample)
        put("snapshotDownsampling", c.snapshotDownsample); put("overlayAlpha", c.overlayAlpha)
        put("cornerDp", c.cornerDp); put("panelHeightDp", c.panelHeightDp); put("motion", c.motion.name)
        put("speed", c.speed.name); put("complexity", c.complexity.name); put("snapshotHz", c.snapshotHz)
        put("adaptive", c.adaptive); put("snapshotStage", c.snapshotStage.name); put("offscreenControl", c.offscreenControl)
        put("config", c.toString()); put("requestedPreset", preset.config.toString())
        diagnostics?.let {
            put("effectSurface", JSONArray(listOf(it.layerWidth, it.layerHeight)))
            put("bitmapInput", JSONArray(listOf(it.sourceWidth, it.sourceHeight)))
            put("bitmapProcessed", JSONArray(listOf(it.frameWidth, it.frameHeight)))
        }
    }
    fun export(): String = JSONObject().apply {
        put("schemaVersion", 1); put("effectiveConfig", readMetadata?.invoke())
        put("snapshot", samples.json()); put("motionSeconds", clock?.seconds)
    }.toString()
    /** One bounded IPC copy after motion stops; JSON and disk I/O happen in the test process later. */
    fun capture(): Bundle = samples.bundle().apply {
        putBoolean("ready", sourceReady); putString("issue", sourceIssue)
        putDouble("motionSeconds", clock?.seconds ?: 0.0)
        diagnostics?.let {
            putIntArray("effectSurface", intArrayOf(it.layerWidth, it.layerHeight))
            putIntArray("bitmapInput", intArrayOf(it.sourceWidth, it.sourceHeight))
            putIntArray("bitmapProcessed", intArrayOf(it.frameWidth, it.frameHeight))
        }
    }
}

/** Bounded, preallocated samples. Requests outside the measurement window never enter it. */
internal class LabSnapshotSamples(private val capacity: Int = 4096) {
    private val request = LongArray(capacity)
    private val callback = LongArray(capacity)
    private val requestCpu = LongArray(capacity)
    private val scaleStart = LongArray(capacity)
    private val scaleEnd = LongArray(capacity)
    private val published = LongArray(capacity)
    private val drawn = LongArray(capacity)
    private val success = BooleanArray(capacity)
    private var count = 0
    private var overflow = 0
    private var started = 0L
    private var ended = 0L
    private var active = false
    fun begin() { count = 0; overflow = 0; started = labNow(); ended = 0; active = true }
    fun end() { if (active) { ended = labNow(); active = false } }
    fun request(now: Long): Int {
        if (!active) return -1
        if (count == capacity) { overflow++; return -1 }
        val i = count++; request[i] = now; requestCpu[i] = 0; callback[i] = 0; scaleStart[i] = 0; scaleEnd[i] = 0
        published[i] = 0; drawn[i] = 0; success[i] = false; return i
    }
    fun callback(i: Int, now: Long, ok: Boolean) {
        if (i in 0 until count && request[i] >= started) { callback[i] = now; success[i] = ok }
    }
    fun requestDuration(i: Int, ns: Long) { if (i in 0 until count) requestCpu[i] = ns }
    private fun index(requestNs: Long): Int {
        for (i in count - 1 downTo 0) if (request[i] == requestNs) return i
        return -1
    }
    fun processed(requestNs: Long, start: Long, end: Long) {
        val i = index(requestNs); if (i >= 0) { scaleStart[i] = start; scaleEnd[i] = end }
    }
    fun publish(requestNs: Long, now: Long) { val i = index(requestNs); if (i >= 0) published[i] = now }
    fun draw(requestNs: Long, now: Long) {
        val i = index(requestNs); if (i >= 0 && drawn[i] == 0L) drawn[i] = now
    }
    fun json() = JSONObject().apply {
        put("startedNs", started); put("endedNs", ended); put("overflow", overflow)
        put("samples", JSONArray().apply {
            repeat(count) { i -> put(JSONObject().apply {
                put("id", i); put("requestNs", request[i]); put("callbackNs", callback[i])
                put("requestCpuNs", requestCpu[i])
                put("success", success[i]); put("scaleStartNs", scaleStart[i]); put("scaleEndNs", scaleEnd[i])
                put("publishedNs", published[i]); put("firstDrawNs", drawn[i])
            }) }
        })
    }
    fun bundle() = Bundle().apply {
        putLong("startedNs", started); putLong("endedNs", ended); putInt("overflow", overflow)
        putLongArray("requestNs", request.copyOf(count)); putLongArray("callbackNs", callback.copyOf(count))
        putLongArray("requestCpuNs", requestCpu.copyOf(count)); putLongArray("scaleStartNs", scaleStart.copyOf(count))
        putLongArray("scaleEndNs", scaleEnd.copyOf(count)); putLongArray("publishedNs", published.copyOf(count))
        putLongArray("firstDrawNs", drawn.copyOf(count)); putBooleanArray("success", success.copyOf(count))
    }
}
