package com.yavin.parcelonmap.presentation.map

import androidx.lifecycle.ViewModelStore
import com.yavin.parcelonmap.data.sample.ParcelMockDataFactory
import com.yavin.parcelonmap.testing.FakeParcelRepository
import com.yavin.parcelonmap.testing.MainDispatcherRule
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ParcelMapStorageViewModelTest {
    @get:Rule val mainDispatcher = MainDispatcherRule()
    private val store = ViewModelStore()
    @After fun tearDown() = store.clear()

    @Test
    fun `failed route observation stops replay and retry restores data and camera`() = runTest {
        val parcel = ParcelMockDataFactory().createParcels().first()
        val failRead = CompletableDeferred<Unit>()
        val repository = FakeParcelRepository().apply {
            parcelSource = {
                flow {
                    emit(parcel)
                    failRead.await()
                    throw IOException("Database read failed")
                }
            }
        }
        val viewModel = ParcelMapViewModel(repository, parcel.id).also { store.put("map", it) }
        runCurrent()
        viewModel.onCameraPositionChanged(44.0, 20.0, 7f, 0f, 0f)
        val camera = viewModel.uiState.value.cameraState
        viewModel.onRouteReplayClick()
        runCurrent()
        assertTrue(viewModel.uiState.value.replayState.isRunning)

        failRead.complete(Unit)
        runCurrent()
        assertTrue(viewModel.uiState.value.hasError)
        assertFalse(viewModel.uiState.value.isLoading)
        assertFalse(viewModel.uiState.value.replayState.isRunning)
        assertTrue(viewModel.uiState.value.points.isEmpty())
        viewModel.onRouteReplayClick()
        runCurrent()
        assertFalse(viewModel.uiState.value.replayState.isRunning)

        repository.parcelSource = { flowOf(parcel) }
        viewModel.retry()
        runCurrent()
        assertFalse(viewModel.uiState.value.hasError)
        assertEquals(parcel.routePoints.size, viewModel.uiState.value.points.size)
        assertEquals(camera, viewModel.uiState.value.cameraState)
        assertEquals(2, repository.parcelSubscriptions)
        viewModel.onRouteReplayClick()
        runCurrent()
        assertEquals(2L, viewModel.uiState.value.replayState.runId)
    }

    @Test
    fun `source creation failure is retryable and missing parcel is not an error`() = runTest {
        val repository = FakeParcelRepository().apply {
            parcelSource = { throw IOException("Open failed") }
        }
        val viewModel = ParcelMapViewModel(repository, "missing").also { store.put("map", it) }
        runCurrent()
        assertTrue(viewModel.uiState.value.hasError)

        repository.parcelSource = { flowOf(null) }
        viewModel.retry()
        runCurrent()
        assertFalse(viewModel.uiState.value.hasError)
        assertFalse(viewModel.uiState.value.isLoading)
        assertEquals("Not found", viewModel.uiState.value.status)
    }

    @Test
    fun `clearing map cancels the source without reporting a storage error`() = runTest {
        var sourceCancelled = false
        val repository = FakeParcelRepository().apply {
            parcelSource = {
                flow {
                    try {
                        awaitCancellation()
                    } finally {
                        sourceCancelled = true
                    }
                }
            }
        }
        val viewModel = ParcelMapViewModel(repository, "parcel").also { store.put("map", it) }
        runCurrent()
        store.clear()
        runCurrent()
        assertTrue(sourceCancelled)
        assertFalse(viewModel.uiState.value.hasError)
    }
}
