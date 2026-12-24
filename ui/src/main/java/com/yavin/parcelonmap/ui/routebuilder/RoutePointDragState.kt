package com.yavin.parcelonmap.ui.routebuilder

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Keeps the dragged row under the finger while the list reorders or scrolls beneath it. */
internal class RoutePointDragState(private val listState: LazyListState) {
    var draggedPointId by mutableStateOf<Long?>(null)
        private set
    private var centerY by mutableFloatStateOf(0f)
    private var pendingIndex: Int? = null

    val translationY: Float
        get() {
            val item = listState.layoutInfo.visibleItemsInfo.find { it.key == draggedPointId }
                ?: return 0f
            return centerY - (item.offset + item.size / 2f)
        }

    fun start(pointId: Long) {
        val item = listState.layoutInfo.visibleItemsInfo.find { it.key == pointId } ?: return
        centerY = item.offset + item.size / 2f
        pendingIndex = null
        draggedPointId = pointId
    }

    fun dragBy(delta: Float) {
        val item = listState.layoutInfo.visibleItemsInfo.find { it.key == draggedPointId } ?: return
        val layout = listState.layoutInfo
        val minCenter = layout.viewportStartOffset + item.size / 2f
        val maxCenter = layout.viewportEndOffset - item.size / 2f
        centerY = (centerY + delta).coerceIn(minCenter, maxOf(minCenter, maxCenter))
    }

    fun finish() {
        draggedPointId = null
        pendingIndex = null
    }

    suspend fun scrollAtEdge(edgeSize: Float, maxSpeed: Float, elapsedSeconds: Float) {
        val layout = listState.layoutInfo
        val edge = minOf(edgeSize, (layout.viewportEndOffset - layout.viewportStartOffset) / 2f)
        if (edge <= 0f) return
        val topDistance = centerY - layout.viewportStartOffset
        val bottomDistance = layout.viewportEndOffset - centerY
        val speed = when {
            topDistance < edge -> -(1f - topDistance / edge)
            bottomDistance < edge -> 1f - bottomDistance / edge
            else -> 0f
        }
        if (speed != 0f) listState.scrollBy(speed * maxSpeed * elapsedSeconds)
    }

    fun moveIfNeeded(onMovePoint: (Long, Int) -> Unit) {
        val pointId = draggedPointId ?: return
        val visibleItems = listState.layoutInfo.visibleItemsInfo
        val item = visibleItems.find { it.key == pointId } ?: return
        // A move updates application state immediately; wait for its layout before moving again.
        pendingIndex?.let { expected ->
            if (item.index != expected) return
            pendingIndex = null
        }
        val direction = if (centerY > item.offset + item.size / 2f) 1 else -1
        val neighbor = visibleItems.find { it.index == item.index + direction } ?: return
        val neighborCenter = neighbor.offset + neighbor.size / 2f
        if ((direction > 0 && centerY >= neighborCenter) ||
            (direction < 0 && centerY <= neighborCenter)
        ) {
            // Prevent LazyColumn from following the old first visible key after it is moved.
            listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
            pendingIndex = neighbor.index
            onMovePoint(pointId, direction)
        }
    }
}
