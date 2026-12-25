package com.yavin.parcelonmap.presentation.routebuilder

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yavin.parcelonmap.ui.parcel.map.ParcelMapCameraState
import com.yavin.parcelonmap.ui.parcel.map.ParcelMapCameraMoveRequest
import com.yavin.parcelonmap.ui.parcel.map.ParcelRouteReplayPhase
import com.yavin.parcelonmap.ui.parcel.map.ParcelRouteReplayState
import com.yavin.parcelonmap.ui.routebuilder.RouteBuilderPoint
import com.yavin.parcelonmap.ui.routebuilder.RouteBuilderUiState
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class RouteBuilderViewModel internal constructor(private val nowMillis: () -> Long) : ViewModel() {
    @Inject constructor() : this({ System.nanoTime() / 1_000_000L })

    private val mutableState = MutableStateFlow(RouteBuilderUiState())
    val uiState = mutableState.asStateFlow()
    private var nextPointId = 0L
    private var nextCameraMoveId = 0L

    fun onDeviceLocationFound(latitude: Double, longitude: Double, approximate: Boolean) {
        val state = uiState.value
        if (state.replay.isRunning || state.editingPointId != null ||
            !latitude.isFinite() || !longitude.isFinite() ||
            latitude !in -90.0..90.0 || longitude !in -180.0..180.0
        ) return
        val target = state.camera.copy(
            latitude = latitude,
            longitude = longitude,
            zoom = if (approximate) 12f else 16f
        )
        mutableState.value = state.copy(
            cameraMoveRequest = ParcelMapCameraMoveRequest(++nextCameraMoveId, target)
        )
    }

    fun onCameraMoveHandled(requestId: Long) {
        mutableState.update {
            if (it.cameraMoveRequest?.id == requestId) it.copy(cameraMoveRequest = null) else it
        }
    }

    fun onCameraChanged(latitude: Double, longitude: Double, zoom: Float, bearing: Float, tilt: Float) {
        mutableState.update {
            it.copy(camera = ParcelMapCameraState(latitude, longitude, zoom, bearing, tilt))
        }
    }

    fun onAimChanged(latitude: Double, longitude: Double, selectedIndex: Int?, moving: Boolean) {
        mutableState.update { state ->
            state.copy(
                aimLatitude = latitude,
                aimLongitude = longitude,
                selectedPointId = state.points.getOrNull(selectedIndex ?: -1)?.id,
                isMapReady = true,
                isCameraMoving = moving
            )
        }
    }

    fun addPoint() {
        val state = uiState.value
        if (!state.canEdit || state.selectedPointId != null) return
        val point = RouteBuilderPoint(nextPointId++, state.aimLatitude, state.aimLongitude)
        mutableState.value = state.copy(
            points = state.points + point,
            selectedPointId = point.id,
            replay = ParcelRouteReplayState(runId = state.replay.runId)
        )
    }

    fun deletePoint() {
        val state = uiState.value
        if (!state.canEdit || state.selectedPointId == null) return
        mutableState.value = state.copy(
            points = state.points.filterNot { it.id == state.selectedPointId },
            selectedPointId = null,
            replay = ParcelRouteReplayState(runId = state.replay.runId)
        )
    }

    fun movePoint(pointId: Long, offset: Int) {
        val state = uiState.value
        if (!state.canEdit || state.editingPointId != null || (offset != -1 && offset != 1)) return
        val fromIndex = state.points.indexOfFirst { it.id == pointId }
        val toIndex = fromIndex + offset
        if (fromIndex < 0 || toIndex !in state.points.indices) return
        val points = state.points.toMutableList().apply {
            add(toIndex, removeAt(fromIndex))
        }
        mutableState.value = state.copy(
            points = points,
            replay = ParcelRouteReplayState(runId = state.replay.runId)
        )
    }

    fun editLabel() {
        val state = uiState.value
        if (!state.canEdit) return
        val point = state.selectedPoint ?: return
        mutableState.value = state.copy(editingPointId = point.id, labelDraft = point.label)
    }

    fun changeLabelDraft(value: String) {
        if (!uiState.value.replay.isRunning) mutableState.update { it.copy(labelDraft = value) }
    }

    fun dismissLabel() {
        mutableState.update { it.copy(editingPointId = null, labelDraft = "") }
    }

    fun saveLabel() {
        val state = uiState.value
        if (state.replay.isRunning || state.editingPointId == null) return
        mutableState.value = state.copy(
            points = state.points.map { point ->
                if (point.id == state.editingPointId) point.copy(label = state.labelDraft.trim()) else point
            },
            editingPointId = null,
            labelDraft = ""
        )
    }

    fun play() {
        val state = uiState.value
        if (!state.canEdit || state.points.size < 2 || state.editingPointId != null) return
        val runId = state.replay.runId + 1
        mutableState.value = state.copy(
            replay = ParcelRouteReplayState(
                phase = ParcelRouteReplayPhase.MovingToStart,
                runId = runId,
                showFullRoute = false
            )
        )
        viewModelScope.launch {
            delay(InitialCameraMoveDurationMillis)
            for (index in 0 until state.points.lastIndex) {
                val started = nowMillis()
                do {
                    val progress = ((nowMillis() - started).toFloat() / RouteSegmentDurationMillis)
                        .coerceIn(0f, 1f)
                    mutableState.update {
                        it.copy(
                            replay = ParcelRouteReplayState(
                                phase = ParcelRouteReplayPhase.DrawingRoute,
                                runId = runId,
                                currentSegmentIndex = index,
                                currentSegmentProgress = progress,
                                showFullRoute = false
                            )
                        )
                    }
                    if (progress >= 1f) break
                    delay(ReplayFrameDelayMillis)
                } while (true)
            }
            mutableState.update {
                it.copy(
                    replay = ParcelRouteReplayState(
                        phase = ParcelRouteReplayPhase.Finished,
                        runId = runId,
                        currentSegmentIndex = state.points.lastIndex,
                        currentSegmentProgress = 1f
                    )
                )
            }
        }
    }
}

private const val InitialCameraMoveDurationMillis = 1000L
private const val RouteSegmentDurationMillis = 3000L
private const val ReplayFrameDelayMillis = 16L
