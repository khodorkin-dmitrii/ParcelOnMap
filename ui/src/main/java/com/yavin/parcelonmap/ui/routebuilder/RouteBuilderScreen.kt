package com.yavin.parcelonmap.ui.routebuilder

import android.content.res.Configuration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.tooling.preview.Preview
import com.yavin.parcelonmap.ui.R
import com.yavin.parcelonmap.ui.parcel.map.ParcelMapPointUiModel
import com.yavin.parcelonmap.ui.parcel.map.ParcelRouteMap
import com.yavin.parcelonmap.ui.parcel.map.RouteMapEditing
import com.yavin.parcelonmap.ui.parcel.map.MapPanelSurface
import com.yavin.parcelonmap.ui.parcel.map.rememberMapPanelBackdrop
import com.yavin.parcelonmap.ui.theme.ParcelOnMapTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RouteBuilderScreen(
    state: RouteBuilderUiState,
    onBackClick: () -> Unit,
    onCameraChanged: (Double, Double, Float, Float, Float) -> Unit,
    onAimChanged: (Double, Double, Int?, Boolean) -> Unit,
    onAddPoint: () -> Unit,
    onDeletePoint: () -> Unit,
    onEditLabel: () -> Unit,
    onLabelChanged: (String) -> Unit,
    onSaveLabel: () -> Unit,
    onDismissLabel: () -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier
) {
    val backdrop = rememberMapPanelBackdrop()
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
            MapPanelSurface(backdrop = backdrop) {
                TopAppBar(
                    title = { Text(stringResource(R.string.route_builder_title)) },
                    navigationIcon = {
                        IconButton(onClick = onBackClick) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back_content_description))
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent
                    )
                )
            }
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
                backdrop = backdrop,
                editing = RouteMapEditing(
                    enabled = !state.replay.isRunning,
                    selectedPointIndex = state.points.indexOfFirst { it.id == state.selectedPointId }
                        .takeIf { it >= 0 },
                    onAimChanged = onAimChanged
                )
            )
            Box(Modifier.fillMaxSize().padding(padding)) {
                if (!state.replay.isRunning) {
                    Crosshair(Modifier.align(Alignment.Center))
                }
                MapPanelSurface(
                    backdrop = backdrop,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp),
                    shape = MaterialTheme.shapes.large
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = if (state.replay.isRunning) stringResource(R.string.route_playing)
                            else state.selectedPoint?.let { point ->
                                stringResource(R.string.route_selected_point,
                                    state.points.indexOf(point) + 1, point.label)
                            } ?: stringResource(R.string.route_aim_hint, state.points.size),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (state.selectedPoint != null) {
                                TextButton(onClick = onDeletePoint, enabled = state.canEdit) {
                                    Text(stringResource(R.string.route_delete_point))
                                }
                                TextButton(onClick = onEditLabel, enabled = state.canEdit) {
                                    Text(stringResource(R.string.route_label_point))
                                }
                            } else {
                                TextButton(onClick = onAddPoint, enabled = state.canEdit) {
                                    Text(stringResource(R.string.route_add_point))
                                }
                            }
                            Button(onClick = onPlay, enabled = state.canEdit && state.points.size >= 2) {
                                Text(stringResource(R.string.route_play))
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
            onEditLabel = {},
            onLabelChanged = {},
            onSaveLabel = {},
            onDismissLabel = {},
            onPlay = {}
        )
    }
}
