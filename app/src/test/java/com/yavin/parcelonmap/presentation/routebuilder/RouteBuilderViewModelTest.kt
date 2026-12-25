package com.yavin.parcelonmap.presentation.routebuilder

import androidx.lifecycle.ViewModelStore
import com.yavin.parcelonmap.testing.MainDispatcherRule
import com.yavin.parcelonmap.ui.parcel.map.ParcelRouteReplayPhase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RouteBuilderViewModelTest {
    @get:Rule val mainDispatcher = MainDispatcherRule()
    private val store = ViewModelStore()
    @After fun tearDown() = store.clear()

    @Test
    fun `device location moves camera without adding or changing route points`() {
        val vm = RouteBuilderViewModel()
        vm.onAimChanged(10.0, 20.0, null, false)
        vm.addPoint()
        val points = vm.uiState.value.points
        vm.onDeviceLocationFound(47.5, 19.0, approximate = false)
        val request = vm.uiState.value.cameraMoveRequest!!
        assertEquals(47.5, request.camera.latitude, 0.0)
        assertEquals(19.0, request.camera.longitude, 0.0)
        assertEquals(16f, request.camera.zoom)
        assertEquals(points, vm.uiState.value.points)
        assertEquals(10.0, vm.uiState.value.aimLatitude, 0.0)
        assertFalse(vm.uiState.value.canEdit)
        vm.onCameraChanged(47.5, 19.0, 16f, 0f, 0f)
        vm.onAimChanged(47.5, 19.0, null, false)
        assertFalse(vm.uiState.value.canEdit)
        vm.onCameraMoveHandled(request.id)
        assertTrue(vm.uiState.value.canEdit)
        assertEquals(points, vm.uiState.value.points)
    }

    @Test
    fun `approximate location uses wider zoom and stale acknowledgement cannot clear a newer move`() {
        val vm = RouteBuilderViewModel()
        vm.onDeviceLocationFound(47.5, 19.0, approximate = false)
        val first = vm.uiState.value.cameraMoveRequest!!
        vm.onDeviceLocationFound(47.5, 19.0, approximate = true)
        val second = vm.uiState.value.cameraMoveRequest!!
        assertTrue(second.id > first.id)
        assertEquals(12f, second.camera.zoom)
        vm.onCameraMoveHandled(first.id)
        assertEquals(second, vm.uiState.value.cameraMoveRequest)
        vm.onCameraMoveHandled(second.id)
        assertNull(vm.uiState.value.cameraMoveRequest)
        assertTrue(vm.uiState.value.points.isEmpty())
    }

    @Test
    fun `invalid device coordinates and location while editing label are ignored`() {
        val vm = RouteBuilderViewModel()
        vm.onDeviceLocationFound(Double.NaN, 19.0, false)
        vm.onDeviceLocationFound(47.5, 181.0, false)
        vm.onDeviceLocationFound(-91.0, 19.0, false)
        assertNull(vm.uiState.value.cameraMoveRequest)
        vm.onAimChanged(10.0, 20.0, null, false)
        vm.addPoint()
        vm.editLabel()
        vm.onDeviceLocationFound(47.5, 19.0, false)
        assertNull(vm.uiState.value.cameraMoveRequest)
    }

    @Test
    fun `adding requires a ready stationary map and does not duplicate selected point`() {
        val vm = RouteBuilderViewModel()
        vm.addPoint()
        assertTrue(vm.uiState.value.points.isEmpty())
        vm.onAimChanged(10.0, 20.0, null, true)
        vm.addPoint()
        assertTrue(vm.uiState.value.points.isEmpty())
        vm.onAimChanged(10.0, 20.0, null, false)
        vm.addPoint()
        vm.addPoint()
        assertEquals(1, vm.uiState.value.points.size)
        assertEquals(10.0, vm.uiState.value.points.single().latitude, 0.0)
        assertEquals(20.0, vm.uiState.value.points.single().longitude, 0.0)
    }

    @Test
    fun `labels follow point identity and deleting preserves insertion order`() {
        val vm = RouteBuilderViewModel()
        repeat(3) { index ->
            vm.onAimChanged(index.toDouble(), 20.0, null, false)
            vm.addPoint()
        }
        val original = vm.uiState.value.points
        vm.onAimChanged(1.0, 20.0, 1, false)
        vm.editLabel()
        vm.changeLabelDraft("  Depot  ")
        vm.saveLabel()
        assertEquals("Depot", vm.uiState.value.points[1].label)
        vm.editLabel()
        vm.changeLabelDraft("Discarded")
        vm.dismissLabel()
        assertEquals("Depot", vm.uiState.value.points[1].label)
        vm.deletePoint()
        assertEquals(listOf(original[0].id, original[2].id), vm.uiState.value.points.map { it.id })
        assertNull(vm.uiState.value.selectedPointId)
        vm.onAimChanged(3.0, 20.0, null, false)
        vm.addPoint()
        assertEquals(listOf(0.0, 2.0, 3.0), vm.uiState.value.points.map { it.latitude })
        assertEquals(3, vm.uiState.value.points.map { it.id }.distinct().size)
    }

    @Test
    fun `moving points preserves identity coordinates labels and selection`() {
        val vm = RouteBuilderViewModel()
        repeat(3) { index ->
            vm.onAimChanged(index.toDouble(), 20.0, null, false)
            vm.addPoint()
        }
        vm.editLabel()
        vm.changeLabelDraft("Destination")
        vm.saveLabel()
        val original = vm.uiState.value.points
        val selectedId = vm.uiState.value.selectedPointId

        vm.movePoint(original[2].id, -1)
        assertEquals(listOf(original[0], original[2], original[1]), vm.uiState.value.points)
        assertEquals(selectedId, vm.uiState.value.selectedPointId)
        vm.movePoint(original[2].id, -1)
        assertEquals(listOf(original[2], original[0], original[1]), vm.uiState.value.points)
        vm.movePoint(original[2].id, 1)
        assertEquals(listOf(original[0], original[2], original[1]), vm.uiState.value.points)
    }

    @Test
    fun `moving ignores boundaries unknown ids invalid offsets and locked editing`() {
        val vm = RouteBuilderViewModel()
        vm.movePoint(0L, 1)
        assertTrue(vm.uiState.value.points.isEmpty())
        repeat(2) { index ->
            vm.onAimChanged(index.toDouble(), 20.0, null, false)
            vm.addPoint()
        }
        val original = vm.uiState.value.points
        vm.movePoint(original.first().id, -1)
        vm.movePoint(original.last().id, 1)
        vm.movePoint(-1L, 1)
        vm.movePoint(original.first().id, 0)
        vm.movePoint(original.first().id, 2)
        assertEquals(original, vm.uiState.value.points)
        vm.editLabel()
        vm.movePoint(original.first().id, 1)
        assertEquals(original, vm.uiState.value.points)
        vm.dismissLabel()
        vm.onAimChanged(0.0, 20.0, 0, true)
        vm.movePoint(original.first().id, 1)
        assertEquals(original, vm.uiState.value.points)
    }

    @Test
    fun `moving after replay resets playback and next replay uses reordered points`() = runTest {
        val vm = RouteBuilderViewModel { testScheduler.currentTime }.also { store.put("builder", it) }
        repeat(3) { index ->
            vm.onAimChanged(index.toDouble(), 20.0, null, false)
            vm.addPoint()
        }
        vm.play()
        advanceUntilIdle()
        val original = vm.uiState.value.points
        vm.movePoint(original[2].id, -1)
        assertEquals(ParcelRouteReplayPhase.Idle, vm.uiState.value.replay.phase)
        assertTrue(vm.uiState.value.replay.showFullRoute)
        assertEquals(1L, vm.uiState.value.replay.runId)
        val reordered = listOf(original[0], original[2], original[1])
        assertEquals(reordered, vm.uiState.value.points)
        vm.play()
        assertEquals(2L, vm.uiState.value.replay.runId)
        advanceUntilIdle()
        assertEquals(reordered, vm.uiState.value.points)
        assertEquals(ParcelRouteReplayPhase.Finished, vm.uiState.value.replay.phase)
    }

    @Test
    fun `replay requires two points locks mutations traverses in order and can run again`() = runTest {
        val vm = RouteBuilderViewModel { testScheduler.currentTime }.also { store.put("builder", it) }
        vm.onAimChanged(1.0, 20.0, null, false)
        vm.addPoint()
        vm.play()
        assertFalse(vm.uiState.value.replay.isRunning)
        repeat(2) { index ->
            vm.onAimChanged(index + 2.0, 20.0, null, false)
            vm.addPoint()
        }
        val points = vm.uiState.value.points
        vm.play()
        assertEquals(ParcelRouteReplayPhase.MovingToStart, vm.uiState.value.replay.phase)
        vm.onDeviceLocationFound(47.5, 19.0, false)
        assertNull(vm.uiState.value.cameraMoveRequest)
        vm.deletePoint()
        vm.editLabel()
        vm.changeLabelDraft("Blocked")
        vm.saveLabel()
        vm.movePoint(points.first().id, 1)
        vm.onAimChanged(50.0, 30.0, null, false)
        vm.addPoint()
        vm.play()
        assertEquals(points, vm.uiState.value.points)
        assertNull(vm.uiState.value.editingPointId)
        assertEquals("", vm.uiState.value.labelDraft)
        assertEquals(1L, vm.uiState.value.replay.runId)
        runCurrent()
        advanceTimeBy(2500L)
        runCurrent()
        assertEquals(0, vm.uiState.value.replay.currentSegmentIndex)
        assertTrue(vm.uiState.value.replay.currentSegmentProgress in 0.4f..0.6f)
        advanceTimeBy(3000L)
        runCurrent()
        assertEquals(1, vm.uiState.value.replay.currentSegmentIndex)
        advanceUntilIdle()
        assertEquals(ParcelRouteReplayPhase.Finished, vm.uiState.value.replay.phase)
        assertTrue(vm.uiState.value.canEdit)
        assertEquals(points, vm.uiState.value.points)
        vm.play()
        assertEquals(2L, vm.uiState.value.replay.runId)
        advanceUntilIdle()
    }

    @Test
    fun `leaving screen cancels replay and new screen starts empty`() = runTest {
        val vm = RouteBuilderViewModel { testScheduler.currentTime }.also { store.put("builder", it) }
        repeat(2) { index ->
            vm.onAimChanged(index.toDouble(), 20.0, null, false)
            vm.addPoint()
        }
        vm.play()
        runCurrent()
        store.clear()
        val lastState = vm.uiState.value
        advanceUntilIdle()
        assertEquals(lastState, vm.uiState.value)
        assertTrue(RouteBuilderViewModel().uiState.value.points.isEmpty())
    }
}
