package com.yavin.parcelonmap.ui.routebuilder

import android.content.res.Configuration
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.yavin.parcelonmap.ui.R
import com.yavin.parcelonmap.ui.parcel.map.ParcelMapPointUiModel
import com.yavin.parcelonmap.ui.parcel.map.ParcelRouteMap
import com.yavin.parcelonmap.ui.parcel.map.RouteMapEditing
import com.yavin.parcelonmap.ui.theme.ParcelOnMapTheme

@Composable
fun RouteBuilderScreen(
    state: RouteBuilderUiState,
    onBackClick: () -> Unit,
    onCameraChanged: (Double, Double, Float, Float, Float) -> Unit,
    onAimChanged: (Double, Double, Int?, Boolean) -> Unit,
    onAddPoint: () -> Unit,
    onDeletePoint: () -> Unit,
    onMovePoint: (Long, Int) -> Unit,
    onEditLabel: () -> Unit,
    onLabelChanged: (String) -> Unit,
    onSaveLabel: () -> Unit,
    onDismissLabel: () -> Unit,
    onPlay: () -> Unit,
    onMyLocationClick: () -> Unit = {},
    isLocating: Boolean = false,
    onCameraMoveHandled: (Long) -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showPointOrder by rememberSaveable { mutableStateOf(false) }
    var isPointDragging by remember { mutableStateOf(false) }
    val mapPoints = remember(state.points) {
        state.points.mapIndexed { index, point ->
            ParcelMapPointUiModel(
                title = "${index + 1}. ${point.label}",
                latitude = point.latitude,
                longitude = point.longitude,
                timeLabel = "",
                markerLabel = point.label
            )
        }
    }
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.route_builder_title)) },
                navigationIcon = {
                    IconButton(onClick = {
                        if (showPointOrder) showPointOrder = false else onBackClick()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back_content_description))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)
                )
            )
        }
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            ParcelRouteMap(
                points = mapPoints,
                replayState = state.replay,
                cameraState = state.camera,
                onCameraPositionChanged = onCameraChanged,
                contentPadding = padding,
                modifier = Modifier.fillMaxSize(),
                cameraMoveRequest = state.cameraMoveRequest,
                onCameraMoveHandled = onCameraMoveHandled,
                editing = RouteMapEditing(
                    enabled = !state.replay.isRunning && !isPointDragging,
                    selectedPointIndex = state.points.indexOfFirst { it.id == state.selectedPointId }
                        .takeIf { it >= 0 },
                    onAimChanged = onAimChanged
                )
            )
            BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
                val pointListMaxHeight = maxHeight * 0.4f
                if (!state.replay.isRunning && !showPointOrder) {
                    Crosshair(Modifier.align(Alignment.Center))
                }
                Column(
                    modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    snackbarHost()
                    if (!showPointOrder && !state.replay.isRunning) {
                        val locationDescription = stringResource(
                            if (isLocating) R.string.route_location_loading else R.string.route_my_location
                        )
                        FilledTonalIconButton(
                            onClick = onMyLocationClick,
                            enabled = !isLocating && state.canEdit,
                            modifier = Modifier.size(48.dp).semantics { contentDescription = locationDescription }
                        ) {
                            if (isLocating) {
                                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.LocationOn, contentDescription = null)
                            }
                        }
                    }
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)
                    ) {
                        AnimatedContent(
                            targetState = showPointOrder,
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.BottomCenter,
                            transitionSpec = {
                                (fadeIn(tween(durationMillis = 150, delayMillis = 90)) togetherWith
                                    fadeOut(tween(durationMillis = 90)))
                                    .using(SizeTransform { _, _ -> tween(durationMillis = 240) })
                            },
                            label = "Route builder panel"
                        ) { isPointOrder ->
                            if (isPointOrder) {
                                RoutePointOrderPanel(
                                    points = state.points,
                                    canMove = state.canEdit && !isLocating,
                                    listMaxHeight = pointListMaxHeight,
                                    onMovePoint = onMovePoint,
                                    onDraggingChanged = { isPointDragging = it },
                                    onDone = { showPointOrder = false }
                                )
                            } else {
                                RouteBuilderControlsPanel(
                                    state = state,
                                    enabled = !isLocating,
                                    onReorderPoints = { showPointOrder = true },
                                    onAddPoint = onAddPoint,
                                    onDeletePoint = onDeletePoint,
                                    onEditLabel = onEditLabel,
                                    onPlay = onPlay
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    if (state.editingPointId != null) {
        AlertDialog(
            onDismissRequest = onDismissLabel,
            title = { Text(stringResource(R.string.route_label_point)) },
            text = {
                OutlinedTextField(
                    value = state.labelDraft,
                    onValueChange = onLabelChanged,
                    label = { Text(stringResource(R.string.route_point_label)) },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = onSaveLabel) { Text(stringResource(R.string.save_parcel_button)) }
            },
            dismissButton = {
                TextButton(onClick = onDismissLabel) { Text(stringResource(R.string.route_cancel)) }
            }
        )
    }
}

@Composable
private fun RouteBuilderControlsPanel(
    state: RouteBuilderUiState,
    enabled: Boolean,
    onReorderPoints: () -> Unit,
    onAddPoint: () -> Unit,
    onDeletePoint: () -> Unit,
    onEditLabel: () -> Unit,
    onPlay: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = if (state.replay.isRunning) stringResource(R.string.route_playing)
            else state.selectedPoint?.let { point ->
                stringResource(R.string.route_selected_point, state.points.indexOf(point) + 1, point.label)
            } ?: stringResource(R.string.route_aim_hint, state.points.size),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            TextButton(
                onClick = onReorderPoints,
                enabled = enabled && !state.replay.isRunning && state.points.size >= 2
            ) {
                Text(stringResource(R.string.route_reorder_points, state.points.size))
            }
            if (state.selectedPoint != null) {
                TextButton(onClick = onDeletePoint, enabled = enabled && state.canEdit) {
                    Text(stringResource(R.string.route_delete_point))
                }
                TextButton(onClick = onEditLabel, enabled = enabled && state.canEdit) {
                    Text(stringResource(R.string.route_label_point))
                }
            } else {
                TextButton(onClick = onAddPoint, enabled = enabled && state.canEdit) {
                    Text(stringResource(R.string.route_add_point))
                }
            }
            Button(onClick = onPlay, enabled = enabled && state.canEdit && state.points.size >= 2) {
                Text(stringResource(R.string.route_play))
            }
        }
    }
}

@Composable
private fun Crosshair(modifier: Modifier = Modifier) {
    val description = stringResource(R.string.route_crosshair)
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier.size(40.dp).semantics { contentDescription = description }) {
        val radius = 7.dp.toPx()
        val length = 18.dp.toPx()
        // White outline keeps the reticle visible over both light and dark map tiles.
        listOf(Color.White to 5.dp.toPx(), color to 2.dp.toPx()).forEach { (stroke, width) ->
            drawCircle(stroke, radius, style = androidx.compose.ui.graphics.drawscope.Stroke(width))
            drawLine(stroke, Offset(center.x - length, center.y), Offset(center.x - radius, center.y), width)
            drawLine(stroke, Offset(center.x + radius, center.y), Offset(center.x + length, center.y), width)
            drawLine(stroke, Offset(center.x, center.y - length), Offset(center.x, center.y - radius), width)
            drawLine(stroke, Offset(center.x, center.y + radius), Offset(center.x, center.y + length), width)
        }
    }
}

@Preview(name = "Route builder — light", showBackground = true)
@Preview(name = "Route builder — dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun RouteBuilderScreenPreview() {
    ParcelOnMapTheme {
        RouteBuilderScreen(
            state = RouteBuilderUiState(
                points = listOf(
                    RouteBuilderPoint(1, 47.49, 19.04, "Depot"),
                    RouteBuilderPoint(2, 47.50, 19.05, "Sorting center"),
                    RouteBuilderPoint(3, 47.51, 19.07, "Destination")
                ),
                selectedPointId = 2,
                isMapReady = true
            ),
            onBackClick = {},
            onCameraChanged = { _, _, _, _, _ -> },
            onAimChanged = { _, _, _, _ -> },
            onAddPoint = {},
            onDeletePoint = {},
            onMovePoint = { _, _ -> },
            onEditLabel = {},
            onLabelChanged = {},
            onSaveLabel = {},
            onDismissLabel = {},
            onPlay = {}
        )
    }
}
