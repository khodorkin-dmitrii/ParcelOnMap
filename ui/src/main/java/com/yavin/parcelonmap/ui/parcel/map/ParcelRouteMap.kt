package com.yavin.parcelonmap.ui.parcel.map

import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.graphics.createBitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.ButtCap
import com.google.android.gms.maps.model.CustomCap
import com.google.maps.android.SphericalUtil
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.MapUiSettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.math.hypot
import kotlin.math.ceil
import com.yavin.parcelonmap.ui.R

data class RouteMapEditing(
    val enabled: Boolean,
    val selectedPointIndex: Int?,
    val onAimChanged: (latitude: Double, longitude: Double, selectedIndex: Int?, moving: Boolean) -> Unit
)

@Composable
fun ParcelRouteMap(
    points: List<ParcelMapPointUiModel>,
    replayState: ParcelRouteReplayState,
    cameraState: ParcelMapCameraState?,
    onCameraPositionChanged: (
        latitude: Double,
        longitude: Double,
        zoom: Float,
        bearing: Float,
        tilt: Float
    ) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    editing: RouteMapEditing? = null,
    cameraMoveRequest: ParcelMapCameraMoveRequest? = null,
    onCameraMoveHandled: (Long) -> Unit = {}
) {
    if (points.isEmpty() && editing == null) {
        return
    }

    if (LocalInspectionMode.current) {
        Image(
            painter = painterResource(R.drawable.map_preview),
            contentDescription = null,
            modifier = modifier,
            contentScale = ContentScale.Crop
        )
        return
    }

    val coordinates = remember(points) {
        points.map { LatLng(it.latitude, it.longitude) }
    }
    val initialCameraPosition = remember(coordinates) {
        cameraState?.toCameraPosition() ?: calculateReplayCameraPosition(
            coordinates = coordinates,
            replayState = replayState
        )
    }
    val cameraPositionState = rememberCameraPositionState {
        position = initialCameraPosition
    }
    val googleMapOptionsFactory = remember(initialCameraPosition) {
        {
            GoogleMapOptions().camera(initialCameraPosition)
        }
    }
    val routePath = remember(coordinates, replayState) {
        buildRoutePath(
            coordinates = coordinates,
            replayState = replayState
        )
    }
    var isCameraReadyToObserve by remember(cameraPositionState) {
        mutableStateOf(cameraState == null)
    }
    val initialReplayState = remember(cameraPositionState) { replayState }
    val shouldResumeReplayCameraOnStart = replayState.isRestoredReplay(initialReplayState)
    val resumedReplaySegmentIndex = initialReplayState.currentSegmentIndex.takeIf {
        initialReplayState.phase == ParcelRouteReplayPhase.DrawingRoute
    }
    val currentEditing by rememberUpdatedState(editing)
    val selectionRadiusPx = with(LocalDensity.current) { 24.dp.toPx() }
    var mapLoaded by remember { mutableStateOf(false) }
    val currentOnCameraMoveHandled by rememberUpdatedState(onCameraMoveHandled)

    LaunchedEffect(cameraMoveRequest?.id, isCameraReadyToObserve, mapLoaded) {
        val request = cameraMoveRequest ?: return@LaunchedEffect
        if (!isCameraReadyToObserve || !mapLoaded) return@LaunchedEffect
        try {
            cameraPositionState.animate(
                CameraUpdateFactory.newCameraPosition(request.camera.toCameraPosition()),
                durationMs = 600
            )
        } finally {
            currentOnCameraMoveHandled(request.id)
        }
    }

    LaunchedEffect(cameraPositionState, coordinates, mapLoaded, selectionRadiusPx) {
        if (!mapLoaded || currentEditing == null) return@LaunchedEffect
        snapshotFlow { cameraPositionState.position to cameraPositionState.isMoving }
            .collect { (position, moving) ->
                val projection = cameraPositionState.projection ?: return@collect
                val center = projection.toScreenLocation(position.target)
                val nearest = coordinates.indices.minByOrNull { index ->
                    val pixel = projection.toScreenLocation(coordinates[index])
                    hypot((pixel.x - center.x).toDouble(), (pixel.y - center.y).toDouble())
                }?.takeIf { index ->
                    val pixel = projection.toScreenLocation(coordinates[index])
                    hypot((pixel.x - center.x).toDouble(), (pixel.y - center.y).toDouble()) <= selectionRadiusPx
                }
                currentEditing?.onAimChanged?.invoke(
                    position.target.latitude, position.target.longitude, nearest, moving
                )
            }
    }

    LaunchedEffect(cameraPositionState, cameraState) {
        if (cameraState != null && !isCameraReadyToObserve) {
            cameraPositionState.move(
                CameraUpdateFactory.newCameraPosition(cameraState.toCameraPosition())
            )
            isCameraReadyToObserve = true
        }
    }

    LaunchedEffect(cameraPositionState, isCameraReadyToObserve) {
        if (!isCameraReadyToObserve) {
            return@LaunchedEffect
        }

        snapshotFlow { cameraPositionState.position }
            .map { position ->
                ParcelMapCameraState(
                    latitude = position.target.latitude,
                    longitude = position.target.longitude,
                    zoom = position.zoom,
                    bearing = position.bearing,
                    tilt = position.tilt
                )
            }
            .distinctUntilChanged()
            .collect { camera ->
                onCameraPositionChanged(
                    camera.latitude,
                    camera.longitude,
                    camera.zoom,
                    camera.bearing,
                    camera.tilt
                )
            }
    }

    LaunchedEffect(cameraPositionState, isCameraReadyToObserve) {
        if (!isCameraReadyToObserve) {
            return@LaunchedEffect
        }

        snapshotFlow { cameraPositionState.isMoving }
            .collect { isMoving ->
                if (!isMoving) {
                    val position = cameraPositionState.position
                    onCameraPositionChanged(
                        position.target.latitude,
                        position.target.longitude,
                        position.zoom,
                        position.bearing,
                        position.tilt
                    )
                }
            }
    }

    LaunchedEffect(coordinates, replayState.phase) {
        if (replayState.phase != ParcelRouteReplayPhase.MovingToStart || coordinates.size < 2) {
            return@LaunchedEffect
        }

        if (shouldResumeReplayCameraOnStart) {
            return@LaunchedEffect
        }

        cameraPositionState.animate(
            update = CameraUpdateFactory.newLatLngZoom(
                calculateReplayCameraTarget(
                    coordinates = coordinates,
                    replayState = replayState
                ),
                calculateReplayCameraZoom(
                    coordinates = coordinates,
                    replayState = replayState
                )
            ),
            durationMs = InitialCameraMoveDurationMillis
        )
    }

    LaunchedEffect(coordinates, replayState.phase, replayState.currentSegmentIndex) {
        if (replayState.phase != ParcelRouteReplayPhase.DrawingRoute || coordinates.size < 2) {
            return@LaunchedEffect
        }

        val segmentIndex = replayState.currentSegmentIndex.coerceIn(0, coordinates.lastIndex - 1)
        val isResumedSegment = segmentIndex == resumedReplaySegmentIndex &&
            shouldResumeReplayCameraOnStart
        val progressMillis =
            (replayState.currentSegmentProgress * RouteSegmentAnimationDurationMillis.toFloat()).toLong()
        val cameraDelayMillis = if (isResumedSegment) {
            0L
        } else {
            (CameraSegmentStartDelayMillis - progressMillis).coerceAtLeast(0L)
        }
        val cameraDurationMillis = (RouteSegmentAnimationDurationMillis - progressMillis - cameraDelayMillis)
            .coerceAtLeast(0L)
            .toInt()

        delay(cameraDelayMillis)
        cameraPositionState.animate(
            update = CameraUpdateFactory.newLatLngZoom(
                coordinates[segmentIndex + 1],
                calculateRouteCameraZoom(
                    start = coordinates[segmentIndex],
                    end = coordinates[segmentIndex + 1]
                )
            ),
            durationMs = cameraDurationMillis
        )
    }

    GoogleMap(
        modifier = modifier,
        cameraPositionState = cameraPositionState,
        googleMapOptionsFactory = googleMapOptionsFactory,
        contentPadding = contentPadding,
        onMapLoaded = { mapLoaded = true },
        uiSettings = if (editing == null) MapUiSettings() else MapUiSettings(
            scrollGesturesEnabled = editing.enabled,
            zoomGesturesEnabled = editing.enabled,
            rotationGesturesEnabled = editing.enabled,
            tiltGesturesEnabled = editing.enabled,
            zoomControlsEnabled = false,
            mapToolbarEnabled = false
        )
    ) {
        points.forEachIndexed { index, point ->
            val isSelected = editing?.selectedPointIndex == index
            val editorIcon = if (editing != null) {
                numberedMarkerIcon(index + 1, isSelected, point.markerLabel)
            } else null
            val markerState = remember(coordinates[index]) { MarkerState(position = coordinates[index]) }
            Marker(
                state = markerState,
                title = point.title,
                snippet = point.timeLabel,
                icon = editorIcon?.descriptor,
                anchor = editorIcon?.anchor ?: Offset(0.5f, 1f),
                onClick = { editing != null }
            )
        }

        val replayHeadCap = if (editing != null && replayState.isRunning) replayHeadCap() else null
        if (routePath.size > 1) {
            Polyline(
                points = routePath,
                geodesic = true,
                width = RouteLineWidthPx,
                endCap = replayHeadCap ?: ButtCap()
            )
        }

        // Before drawing starts there is no line to carry its end cap yet.
        if (replayHeadCap != null && routePath.size == 1) {
            val movingMarkerState = remember { MarkerState(position = routePath.last()) }
                .apply { position = routePath.last() }
            Marker(
                state = movingMarkerState,
                title = null,
                icon = replayHeadCap.bitmapDescriptor,
                anchor = Offset(0.5f, 0.5f),
                flat = true,
                onClick = { true }
            )
        }
    }
}

@Composable
private fun replayHeadCap(): CustomCap {
    val density = LocalDensity.current.density
    return remember(density) {
        val diameter = (16 * density).toInt().coerceAtLeast(1)
        val bitmap = createBitmap(diameter, diameter)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val center = diameter / 2f
        paint.color = android.graphics.Color.WHITE
        canvas.drawCircle(center, center, center, paint)
        paint.color = 0xFF34A853.toInt()
        canvas.drawCircle(center, center, (center - 2 * density).coerceAtLeast(0f), paint)
        // Match the stroke width so the cap keeps the bitmap's native size.
        CustomCap(BitmapDescriptorFactory.fromBitmap(bitmap), RouteLineWidthPx)
    }
}

@Composable
private fun numberedMarkerIcon(number: Int, selected: Boolean, label: String): NumberedMarkerIcon {
    val density = LocalDensity.current.density
    val labelTextSize = with(LocalDensity.current) { 12.sp.toPx() }
    return remember(number, selected, label, density, labelTextSize) {
        val diameter = (28 * density).toInt().coerceAtLeast(1)
        val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(32, 32, 32)
            textSize = labelTextSize
            textAlign = Paint.Align.CENTER
        }
        val visibleLabel = TextUtils.ellipsize(
            label.trim(), labelPaint, 180 * density, TextUtils.TruncateAt.END
        ).toString()
        val hasLabel = visibleLabel.isNotEmpty()
        val labelPadding = 4 * density
        val labelWidth = if (hasLabel) {
            ceil(labelPaint.measureText(visibleLabel) + 12 * density).toInt()
        } else 0
        val labelHeight = if (hasLabel) {
            ceil(labelPaint.descent() - labelPaint.ascent() + 2 * labelPadding).toInt()
        } else 0
        val labelTop = diameter + 4 * density
        val width = maxOf(diameter, labelWidth)
        val height = if (hasLabel) ceil(labelTop + labelHeight).toInt() else diameter
        val bitmap = createBitmap(width, height)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val centerX = width / 2f
        val centerY = diameter / 2f
        paint.color = android.graphics.Color.WHITE
        canvas.drawCircle(centerX, centerY, centerY, paint)
        paint.color = if (selected) 0xFF1565C0.toInt() else 0xFFB3261E.toInt()
        canvas.drawCircle(centerX, centerY, centerY - 2 * density, paint)
        paint.color = android.graphics.Color.WHITE
        paint.textSize = 12 * density
        paint.textAlign = Paint.Align.CENTER
        paint.isFakeBoldText = true
        canvas.drawText(number.toString(), centerX, centerY - (paint.ascent() + paint.descent()) / 2, paint)
        if (hasLabel) {
            val labelLeft = (width - labelWidth) / 2f
            canvas.drawRoundRect(
                labelLeft, labelTop, labelLeft + labelWidth, labelTop + labelHeight,
                4 * density, 4 * density, paint
            )
            canvas.drawText(
                visibleLabel, centerX, labelTop + labelPadding - labelPaint.ascent(), labelPaint
            )
        }
        NumberedMarkerIcon(
            descriptor = BitmapDescriptorFactory.fromBitmap(bitmap),
            anchor = Offset(0.5f, centerY / height)
        )
    }
}

private data class NumberedMarkerIcon(
    val descriptor: BitmapDescriptor,
    val anchor: Offset
)

private const val SinglePointCameraZoom = 7f
private const val RouteLineWidthPx = 10f
private const val MinRouteCameraZoom = 2f
private const val MaxRouteCameraZoom = 17f
private const val RouteSegmentAnimationDurationMillis = 3000L
private const val InitialCameraMoveDurationMillis = 1000
private const val CameraSegmentStartDelayMillis = 200L

private fun ParcelMapCameraState.toCameraPosition(): CameraPosition {
    return CameraPosition(
        LatLng(latitude, longitude),
        zoom,
        tilt,
        bearing
    )
}

private fun calculateReplayCameraPosition(
    coordinates: List<LatLng>,
    replayState: ParcelRouteReplayState
): CameraPosition {
    return CameraPosition.fromLatLngZoom(
        calculateReplayCameraTarget(
            coordinates = coordinates,
            replayState = replayState
        ),
        calculateReplayCameraZoom(
            coordinates = coordinates,
            replayState = replayState
        )
    )
}

private fun buildRoutePath(
    coordinates: List<LatLng>,
    replayState: ParcelRouteReplayState
): List<LatLng> {
    if (replayState.showFullRoute || coordinates.size < 2) {
        return coordinates
    }

    if (replayState.phase == ParcelRouteReplayPhase.MovingToStart) {
        return listOf(coordinates.first())
    }

    if (replayState.phase != ParcelRouteReplayPhase.DrawingRoute) {
        return coordinates
    }

    return buildList {
        add(coordinates.first())

        val currentSegmentIndex = replayState.currentSegmentIndex
            .coerceIn(0, coordinates.lastIndex - 1)

        repeat(currentSegmentIndex) { index ->
            add(coordinates[index + 1])
        }

        add(
            interpolateLatLng(
                start = coordinates[currentSegmentIndex],
                end = coordinates[currentSegmentIndex + 1],
                progress = replayState.currentSegmentProgress
            )
        )
    }
}

private fun calculateReplayCameraTarget(
    coordinates: List<LatLng>,
    replayState: ParcelRouteReplayState
): LatLng {
    if (!replayState.isRunning || coordinates.size == 1) {
        return coordinates.last()
    }

    if (replayState.phase == ParcelRouteReplayPhase.MovingToStart) {
        return coordinates.first()
    }

    val currentSegmentIndex = replayState.currentSegmentIndex
        .coerceIn(0, coordinates.lastIndex - 1)

    return coordinates[currentSegmentIndex + 1]
}

private fun calculateReplayCameraZoom(
    coordinates: List<LatLng>,
    replayState: ParcelRouteReplayState
): Float {
    if (!replayState.isRunning || coordinates.size == 1) {
        return calculateInitialCameraZoom(coordinates)
    }

    val currentSegmentIndex = replayState.currentSegmentIndex
        .coerceIn(0, coordinates.lastIndex - 1)

    return calculateRouteCameraZoom(
        start = coordinates[currentSegmentIndex],
        end = coordinates[currentSegmentIndex + 1]
    )
}

private fun calculateInitialCameraZoom(
    coordinates: List<LatLng>
): Float {
    return if (coordinates.size == 1) {
        SinglePointCameraZoom
    } else {
        calculateRouteCameraZoom(
            start = coordinates[coordinates.lastIndex - 1],
            end = coordinates.last()
        )
    }
}

private fun calculateRouteCameraZoom(
    start: LatLng,
    end: LatLng
): Float = calculateRouteCameraZoom(SphericalUtil.computeDistanceBetween(start, end))

internal fun calculateRouteCameraZoom(distanceMeters: Double): Float {
    val distanceKm = distanceMeters / 1000.0

    // Shared by both map screens. Short segments need street-level framing during replay;
    // cap at 17 to retain context around nearby stops instead of zooming in on a single point.
    return when {
        distanceMeters < 250 -> 17f
        distanceMeters < 750 -> 16f
        distanceMeters < 1500 -> 15f
        distanceMeters < 3000 -> 14f
        distanceMeters < 7500 -> 13f
        distanceKm < 25 -> 12f
        distanceKm < 75 -> 10f
        distanceKm < 150 -> 7f
        distanceKm < 300 -> 6.5f
        distanceKm < 700 -> 5f
        distanceKm < 1500 -> 4.5f
        distanceKm < 3000 -> 4f
        distanceKm < 6000 -> 2f
        else -> 2f
    }.coerceIn(MinRouteCameraZoom, MaxRouteCameraZoom)
}

private fun interpolateLatLng(
    start: LatLng,
    end: LatLng,
    progress: Float
): LatLng {
    return SphericalUtil.interpolate(
        start,
        end,
        progress.coerceIn(0f, 1f).toDouble()
    )
}
