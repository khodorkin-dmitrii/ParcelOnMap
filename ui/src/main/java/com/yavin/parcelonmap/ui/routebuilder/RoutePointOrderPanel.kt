package com.yavin.parcelonmap.ui.routebuilder

import android.content.res.Configuration
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.yavin.parcelonmap.ui.R
import com.yavin.parcelonmap.ui.theme.ParcelOnMapTheme
import kotlinx.coroutines.isActive

@Composable
internal fun RoutePointOrderPanel(
    points: List<RouteBuilderPoint>,
    canMove: Boolean,
    listMaxHeight: Dp,
    onMovePoint: (Long, Int) -> Unit,
    onDraggingChanged: (Boolean) -> Unit,
    onDone: () -> Unit
) {
    val listState = rememberLazyListState()
    val dragState = remember(listState) { RoutePointDragState(listState) }
    val currentOnMovePoint by rememberUpdatedState(onMovePoint)
    val currentOnDraggingChanged by rememberUpdatedState(onDraggingChanged)
    val edgeSize = with(LocalDensity.current) { 56.dp.toPx() }
    val maxScrollSpeed = with(LocalDensity.current) { 600.dp.toPx() }

    LaunchedEffect(dragState.draggedPointId) {
        currentOnDraggingChanged(dragState.draggedPointId != null)
        if (dragState.draggedPointId == null) return@LaunchedEffect
        var lastFrame = withFrameNanos { it }
        while (isActive) {
            val frame = withFrameNanos { it }
            val seconds = ((frame - lastFrame) / 1_000_000_000f).coerceAtMost(0.032f)
            lastFrame = frame
            dragState.moveIfNeeded(currentOnMovePoint)
            dragState.scrollAtEdge(edgeSize, maxScrollSpeed, seconds)
        }
    }
    LaunchedEffect(canMove) {
        if (!canMove) dragState.finish()
    }
    DisposableEffect(Unit) {
        onDispose { currentOnDraggingChanged(false) }
    }

    Column(Modifier.fillMaxWidth().padding(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(R.string.route_points_order), style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = onDone, enabled = dragState.draggedPointId == null) {
                Text(stringResource(R.string.route_points_done))
            }
        }
        Text(
            stringResource(R.string.route_points_order_hint),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = listMaxHeight),
            state = listState,
            userScrollEnabled = dragState.draggedPointId == null
        ) {
            itemsIndexed(points, key = { _, point -> point.id }) { index, point ->
                val isDragging = dragState.draggedPointId == point.id
                val translation by animateFloatAsState(
                    targetValue = if (isDragging) dragState.translationY else 0f,
                    animationSpec = if (isDragging) snap() else tween(durationMillis = 160),
                    label = "Dragged point position"
                )
                val moveUp = stringResource(R.string.route_move_point_up, index + 1)
                val moveDown = stringResource(R.string.route_move_point_down, index + 1)
                val dragDescription = stringResource(R.string.route_drag_point, index + 1)
                Surface(
                    modifier = Modifier.fillMaxWidth()
                        .zIndex(if (isDragging) 1f else 0f)
                        .animateItem(
                            fadeInSpec = null,
                            placementSpec = if (isDragging) null else tween(durationMillis = 220),
                            fadeOutSpec = null
                        )
                        .graphicsLayer { translationY = translation }
                        .semantics(mergeDescendants = true) {
                            customActions = if (canMove && dragState.draggedPointId == null) {
                                buildList {
                                    if (index > 0) add(CustomAccessibilityAction(moveUp) {
                                        currentOnMovePoint(point.id, -1)
                                        true
                                    })
                                    if (index < points.lastIndex) add(CustomAccessibilityAction(moveDown) {
                                        currentOnMovePoint(point.id, 1)
                                        true
                                    })
                                }
                            } else emptyList()
                        },
                    shape = MaterialTheme.shapes.small,
                    color = if (isDragging) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                    shadowElevation = if (isDragging) 6.dp else 0.dp
                ) {
                    Row(
                        modifier = Modifier.heightIn(min = 56.dp).padding(start = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${index + 1}",
                            modifier = Modifier.padding(end = 12.dp),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = point.label.ifBlank { stringResource(R.string.route_point_unlabeled) },
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Box(
                            modifier = Modifier.size(48.dp)
                                .semantics {
                                    contentDescription = dragDescription
                                    if (!canMove) disabled()
                                }
                                .pointerInput(point.id, canMove) {
                                    if (!canMove) return@pointerInput
                                    detectDragGestures(
                                        onDragStart = { dragState.start(point.id) },
                                        onDragEnd = dragState::finish,
                                        onDragCancel = dragState::finish
                                    ) { change, amount ->
                                        change.consume()
                                        dragState.dragBy(amount.y)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.Menu,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (canMove) 1f else 0.38f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Preview(name = "Point order — light", showBackground = true)
@Preview(name = "Point order — dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun RoutePointOrderPanelPreview() {
    ParcelOnMapTheme {
        Surface {
            RoutePointOrderPanel(
                points = listOf(
                    RouteBuilderPoint(1, 47.49, 19.04, "Depot"),
                    RouteBuilderPoint(2, 47.50, 19.05),
                    RouteBuilderPoint(3, 47.51, 19.07, "Destination")
                ),
                canMove = true,
                listMaxHeight = 240.dp,
                onMovePoint = { _, _ -> },
                onDraggingChanged = {},
                onDone = {}
            )
        }
    }
}
