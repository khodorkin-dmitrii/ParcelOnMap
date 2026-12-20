package com.yavin.parcelonmap.ui.blurlab

import android.graphics.Bitmap
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.sync.Mutex
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.math.sin
import kotlin.math.roundToInt

private val labStart = LatLng(51.5074, -0.1278)
private val labRoute = listOf(labStart, LatLng(51.51, -0.12), LatLng(51.515, -0.108), LatLng(51.518, -0.095))

@OptIn(MapsComposeExperimentalApi::class)
@Composable
internal fun MapLabBackground(
    config: BlurLabConfig, clock: LabClock, backdrop: LabBackdrop, diagnostics: LabDiagnostics,
    viewportSize: IntSize, onReady: (Boolean) -> Unit, modifier: Modifier
) {
    val camera = rememberCameraPositionState { position = CameraPosition.fromLatLngZoom(labStart, 14f) }
    var loaded by remember { mutableStateOf(false) }
    val gate = remember { Mutex() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val latest by rememberUpdatedState(config)
    val readyCallback by rememberUpdatedState(onReady)
    DisposableEffect(Unit) { onDispose { readyCallback(false) } }
    LaunchedEffect(clock.generation) { camera.move(CameraUpdateFactory.newLatLngZoom(labStart, 14f)) }
    if (config.motion != MotionMode.Idle) LaunchedEffect(camera, lifecycle, loaded, clock.generation, config.motion) {
        if (loaded) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow { clock.seconds }.collect { seconds ->
                val c = latest
                if (c.motion != MotionMode.Idle) {
                    val t = seconds * c.speed.multiplier
                    val target = when (c.motion) {
                        MotionMode.Horizontal -> LatLng(labStart.latitude, labStart.longitude + sin(t * 0.3) * 0.025)
                        MotionMode.Vertical -> LatLng(labStart.latitude + sin(t * 0.3) * 0.015, labStart.longitude)
                        MotionMode.RouteReplay -> {
                            val progress = (t / 6) % (labRoute.size - 1)
                            val i = progress.toInt(); val f = progress - i
                            LatLng(labRoute[i].latitude + (labRoute[i + 1].latitude - labRoute[i].latitude) * f,
                                labRoute[i].longitude + (labRoute[i + 1].longitude - labRoute[i].longitude) * f)
                        }
                        else -> labStart
                    }
                    val zoom = if (c.motion == MotionMode.Zoom) 14f + sin(t * 0.4).toFloat() else 14f
                    camera.move(CameraUpdateFactory.newLatLngZoom(target, zoom))
                }
            }
        }
    }
    GoogleMap(
        modifier = modifier.recordLabBackground(backdrop, null, config, invalidation = {}),
        cameraPositionState = camera,
        properties = remember { MapProperties(isMyLocationEnabled = false) },
        uiSettings = remember { MapUiSettings(zoomControlsEnabled = false, mapToolbarEnabled = false) },
        onMapLoaded = { loaded = true; readyCallback(true) }
    ) {
        Polyline(points = labRoute)
        if (config.acquisition == Acquisition.MapSnapshot && loaded) {
            MapEffect(config.acquisition, config.snapshotStage, config.downsample, config.productionSnapshotCap, config.idleOnly, config.adaptive, clock.generation, lifecycle, viewportSize) { map ->
                backdrop.prepared = false
                backdrop.frame = null
                try {
                    lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                        var buffer: Bitmap? = null
                        var lastSnapshotCamera: CameraPosition? = null
                        suspend fun capture() {
                            val c = latest
                            val started = labNow()
                            // Gate remains locked until callback, including when the caller is cancelled.
                            gate.lock()
                            val requestedCamera = camera.position
                            val asyncId = LabAsyncTrace.begin(c.tracing, "snapshotAwait")
                            val closed = AtomicBoolean(false)
                            fun closeTrace() { if (closed.compareAndSet(false, true)) LabAsyncTrace.end(c.tracing, "snapshotAwait", asyncId) }
                            val bitmap = try {
                                suspendCancellableCoroutine<Bitmap?> { continuation ->
                                    continuation.invokeOnCancellation { closeTrace() }
                                    diagnostics.requested++
                                    diagnostics.requestNs = labNow()
                                    val sampleId = diagnostics.measurement?.request(diagnostics.requestNs) ?: -1
                                    val requestStart = labNow()
                                    val reusable = buffer?.takeIf { it.width == backdrop.size.width.toInt() && it.height == backdrop.size.height.toInt() }
                                    try {
                                        labTrace(c.tracing, "snapshotRequest") {
                                            map.snapshot({ result ->
                                                closeTrace()
                                                gate.unlock()
                                                if (continuation.isActive) {
                                                    diagnostics.callbackNs = labNow()
                                                    diagnostics.measurement?.callback(sampleId, diagnostics.callbackNs, result != null)
                                                    if (diagnostics.firstCallbackNs == 0L) diagnostics.firstCallbackNs = diagnostics.callbackNs
                                                    diagnostics.received++
                                                    if (result == null) diagnostics.failures++
                                                    continuation.resume(result)
                                                }
                                            }, reusable)
                                        }
                                        diagnostics.cpuRequestNs = labNow() - requestStart
                                        diagnostics.measurement?.requestDuration(sampleId, diagnostics.cpuRequestNs)
                                    } catch (error: RuntimeException) {
                                        closeTrace(); gate.unlock(); diagnostics.failures++
                                        diagnostics.measurement?.callback(sampleId, labNow(), false)
                                        if (continuation.isActive) continuation.resume(null)
                                    }
                                }
                            } finally { closeTrace() }
                            if (bitmap != null) {
                                backdrop.issue = null
                                diagnostics.sourceWidth = bitmap.width; diagnostics.sourceHeight = bitmap.height
                                buffer = if (bitmap.isMutable) bitmap else createBitmap(bitmap.width, bitmap.height)
                                if (c.snapshotStage != SnapshotStage.Capture) {
                                    val processingStart = labNow()
                                    val frame = withContext(Dispatchers.Default) {
                                        labTrace(c.tracing, "bitmapScale") {
                                            val scale = (512f / maxOf(bitmap.width, bitmap.height)).coerceAtMost(1f)
                                            val factor = c.snapshotDownsample.takeIf { it > 0 } ?: c.downsample
                                            val width = if (c.productionSnapshotCap) (bitmap.width * scale).roundToInt().coerceAtLeast(1) else downsampledSize(bitmap.width, factor)
                                            val height = if (c.productionSnapshotCap) (bitmap.height * scale).roundToInt().coerceAtLeast(1) else downsampledSize(bitmap.height, factor)
                                            val scaled = bitmap.scale(width, height, true)
                                            if (scaled === bitmap) bitmap.copy(Bitmap.Config.ARGB_8888, false) else scaled
                                        }
                                    }
                                    diagnostics.processingNs = labNow() - processingStart
                                    diagnostics.measurement?.processed(diagnostics.requestNs, processingStart, labNow())
                                    diagnostics.frameWidth = frame.width; diagnostics.frameHeight = frame.height
                                    if (c.snapshotStage == SnapshotStage.Publish) labTrace(c.tracing, "framePublish") {
                                        diagnostics.frameRequestNs = diagnostics.requestNs
                                        diagnostics.frameCallbackNs = diagnostics.callbackNs
                                        diagnostics.publishedNs = labNow()
                                        diagnostics.measurement?.publish(diagnostics.requestNs, diagnostics.publishedNs)
                                        backdrop.frameSourceSize = androidx.compose.ui.unit.IntSize(bitmap.width, bitmap.height)
                                        backdrop.frame = frame.asImageBitmap()
                                    }
                                }
                                lastSnapshotCamera = requestedCamera
                                backdrop.prepared = true
                            } else backdrop.issue = "Snapshot unavailable. Restart to retry; no blur result is being claimed."
                            val elapsedMs = (labNow() - started) / 1_000_000
                            val fixed = if (c.snapshotHz == 0) 0L else 1_000L / c.snapshotHz
                            val interval = if (c.adaptive) (elapsedMs * 6).coerceIn(maxOf(250L, fixed), maxOf(1_000L, fixed)) else fixed
                            delay((interval - elapsedMs).coerceAtLeast(0))
                        }
                        // One preparation capture; paused scenarios do not keep polling Maps.
                        if (!backdrop.prepared) capture()
                        if (latest.idleOnly) {
                            snapshotFlow {
                                if (camera.isMoving || clock.playing && latest.motion != MotionMode.Idle) null else camera.position
                            }.distinctUntilChanged().collect { position ->
                                if (position != null && position != lastSnapshotCamera) capture()
                            }
                        } else snapshotFlow {
                            val playing = clock.playing
                            playing to if (!playing && !camera.isMoving) camera.position else null
                        }.collectLatest { (playing, settled) ->
                            if (playing) {
                                if (latest.adaptive) snapshotFlow { camera.position }.conflate().collect { capture() }
                                else while (isActive) capture()
                            } else if (settled != null && settled != lastSnapshotCamera) capture()
                        }
                    }
                } finally { backdrop.frame = null }
            }
        }
    }
}
