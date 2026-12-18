package com.yavin.parcelonmap.ui.parcel.map

import android.graphics.Bitmap
import android.os.SystemClock
import android.os.Trace
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntSize
import androidx.core.graphics.scale
import androidx.core.graphics.createBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.gms.maps.model.CameraPosition
import com.google.maps.android.compose.CameraPositionState
import com.google.maps.android.compose.MapEffect
import com.google.maps.android.compose.MapsComposeExperimentalApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.roundToInt

@OptIn(MapsComposeExperimentalApi::class)
@Composable
internal fun MapPanelBackdropEffect(
    backdrop: MapPanelBackdrop,
    mapLoaded: Boolean,
    camera: CameraPositionState,
    points: List<ParcelMapPointUiModel>,
    replay: ParcelRouteReplayState,
    selectedPointIndex: Int?
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scene by rememberUpdatedState(MapPanelScene(points, replay, selectedPointIndex))

    // Scene/camera changes feed the collector instead of cancelling an in-flight snapshot.
    MapEffect(backdrop, mapLoaded, lifecycle) { map ->
        if (!mapLoaded) return@MapEffect
        try {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                var captureBuffer: Bitmap? = null
                snapshotFlow { MapPanelCaptureRequest(camera.position, backdrop.mapBounds, scene) }
                    .conflate()
                    .collect { request ->
                        if (request.bounds.isEmpty) return@collect
                        val started = SystemClock.uptimeMillis()
                        val bitmap = try {
                            suspendCancellableCoroutine<Bitmap?> { continuation ->
                                Trace.beginSection("MapPanelBlur.request")
                                try {
                                    map.snapshot({ result ->
                                        if (continuation.isActive) continuation.resume(result)
                                    }, captureBuffer)
                                } finally {
                                    Trace.endSection()
                                }
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (unavailable: IllegalStateException) {
                            null
                        }
                        if (bitmap != null) {
                            captureBuffer = if (bitmap.isMutable) bitmap else {
                                createBitmap(bitmap.width, bitmap.height)
                            }
                            val frame = withContext(Dispatchers.Default) {
                                val scale = (512f / maxOf(bitmap.width, bitmap.height)).coerceAtMost(1f)
                                val scaled = bitmap.scale(
                                    (bitmap.width * scale).roundToInt().coerceAtLeast(1),
                                    (bitmap.height * scale).roundToInt().coerceAtLeast(1),
                                    true
                                )
                                // Never publish the mutable buffer that the SDK will overwrite next time.
                                val image = if (scaled === bitmap) {
                                    bitmap.copy(Bitmap.Config.ARGB_8888, false)
                                } else scaled
                                MapPanelFrame(image.asImageBitmap(), IntSize(bitmap.width, bitmap.height))
                            }
                            backdrop.frame = frame
                        }
                        // At most 4 fps. Slow captures automatically lower the rate, without a queue.
                        val elapsed = SystemClock.uptimeMillis() - started
                        val interval = (elapsed * 6).coerceIn(250L, 1_000L)
                        delay((interval - elapsed).coerceAtLeast(0L))
                    }
            }
        } finally {
            backdrop.frame = null
        }
    }
}

private data class MapPanelScene(
    val points: List<ParcelMapPointUiModel>,
    val replay: ParcelRouteReplayState,
    val selectedPointIndex: Int?
)

private data class MapPanelCaptureRequest(
    val camera: CameraPosition,
    val bounds: Rect,
    val scene: MapPanelScene
)
