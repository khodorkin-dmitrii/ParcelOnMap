package com.yavin.parcelonmap

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yavin.parcelonmap.presentation.routebuilder.RouteBuilderViewModel
import com.yavin.parcelonmap.ui.routebuilder.RouteBuilderScreen
import com.yavin.parcelonmap.ui.theme.ParcelOnMapTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoutePointReorderingTest {
    @get:Rule val compose = createComposeRule()
    private val viewModel = RouteBuilderViewModel()

    @Test
    fun dragUpdatesOrderBeforeReleaseAndCanMoveBackUp() {
        showPoints(4)
        compose.mainClock.autoAdvance = false
        val handle = compose.onNodeWithContentDescription("Drag to reorder point 1", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        compose.onRoot().performTouchInput {
            down(handle.center)
            moveBy(Offset(0f, handle.height * 1.5f))
        }
        compose.mainClock.advanceTimeBy(350)
        compose.runOnIdle { assertEquals(listOf(1L, 0L, 2L, 3L), viewModel.uiState.value.points.map { it.id }) }
        compose.onRoot().performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        val movedHandle = compose.onNodeWithContentDescription("Drag to reorder point 2", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput {
            down(movedHandle.center)
            moveBy(Offset(0f, -movedHandle.height * 1.5f))
        }
        compose.mainClock.advanceTimeBy(350)
        compose.runOnIdle { assertEquals(listOf(0L, 1L, 2L, 3L), viewModel.uiState.value.points.map { it.id }) }
        compose.onRoot().performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        // The non-gesture alternative remains available to accessibility services.
        val actions = compose.onNodeWithText("Stop 0").fetchSemanticsNode().config[SemanticsActions.CustomActions]
        compose.runOnIdle {
            assertTrue(actions.first { it.label == "Move point 1 down" }.action())
        }
        compose.runOnIdle { assertEquals(listOf(1L, 0L, 2L, 3L), viewModel.uiState.value.points.map { it.id }) }
    }

    @Test
    fun holdingAtBothEdgesAutoScrollsAndCancellationStopsReordering() {
        showPoints(20)
        val viewport = compose.onNode(hasScrollAction()).fetchSemanticsNode().boundsInRoot
        val handle = compose.onNodeWithContentDescription("Drag to reorder point 1", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput {
            down(handle.center)
            moveTo(Offset(handle.center.x, viewport.bottom - 2f))
        }
        compose.mainClock.advanceTimeBy(4000)
        compose.runOnIdle { assertTrue(viewModel.uiState.value.points.indexOfFirst { it.id == 0L } > 8) }
        compose.onRoot().performTouchInput { cancel() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        val releasedOrder = viewModel.uiState.value.points
        compose.mainClock.advanceTimeBy(1000)
        compose.runOnIdle { assertEquals(releasedOrder, viewModel.uiState.value.points) }

        val movedRow = compose.onNodeWithText("Stop 0").fetchSemanticsNode().boundsInRoot
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput {
            down(Offset(handle.center.x, movedRow.center.y))
            moveTo(Offset(handle.center.x, viewport.top + 2f))
        }
        compose.mainClock.advanceTimeBy(5000)
        compose.runOnIdle { assertEquals(0L, viewModel.uiState.value.points.first().id) }
        compose.onRoot().performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("Reorder points · 20").assertExists()
    }

    private fun showPoints(count: Int) {
        repeat(count) { index ->
            viewModel.onAimChanged(47.49 + index * 0.001, 19.04, null, false)
            viewModel.addPoint()
            viewModel.editLabel()
            viewModel.changeLabelDraft("Stop $index")
            viewModel.saveLabel()
        }
        compose.setContent {
            val state by viewModel.uiState.collectAsState()
            ParcelOnMapTheme {
                RouteBuilderScreen(
                    state = state,
                    onBackClick = {},
                    onCameraChanged = { _, _, _, _, _ -> },
                    onAimChanged = { _, _, _, _ -> },
                    onAddPoint = {},
                    onDeletePoint = {},
                    onMovePoint = viewModel::movePoint,
                    onEditLabel = {},
                    onLabelChanged = {},
                    onSaveLabel = {},
                    onDismissLabel = {},
                    onPlay = {}
                )
            }
        }
        compose.onNodeWithText("Reorder points · $count").performClick()
        compose.waitForIdle()
    }
}
