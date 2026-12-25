package com.yavin.parcelonmap.ui.routebuilder

import com.yavin.parcelonmap.ui.parcel.map.ParcelMapCameraState
import com.yavin.parcelonmap.ui.parcel.map.ParcelMapCameraMoveRequest
import com.yavin.parcelonmap.ui.parcel.map.ParcelRouteReplayState

data class RouteBuilderPoint(
    val id: Long,
    val latitude: Double,
    val longitude: Double,
    val label: String = ""
)

data class RouteBuilderUiState(
    val points: List<RouteBuilderPoint> = emptyList(),
    val selectedPointId: Long? = null,
    val camera: ParcelMapCameraState = ParcelMapCameraState(47.4979, 19.0402, 10f),
    val aimLatitude: Double = camera.latitude,
    val aimLongitude: Double = camera.longitude,
    val isMapReady: Boolean = false,
    val isCameraMoving: Boolean = false,
    val replay: ParcelRouteReplayState = ParcelRouteReplayState(),
    val editingPointId: Long? = null,
    val labelDraft: String = "",
    val cameraMoveRequest: ParcelMapCameraMoveRequest? = null
) {
    val canEdit: Boolean
        get() = isMapReady && !isCameraMoving && !replay.isRunning && cameraMoveRequest == null
    val selectedPoint: RouteBuilderPoint?
        get() = points.find { it.id == selectedPointId }
}
