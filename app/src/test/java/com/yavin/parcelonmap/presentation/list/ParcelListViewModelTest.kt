package com.yavin.parcelonmap.presentation.list

import androidx.lifecycle.ViewModelStore
import com.yavin.parcelonmap.data.sample.ParcelMockDataFactory
import com.yavin.parcelonmap.testing.FakeParcelRepository
import com.yavin.parcelonmap.testing.MainDispatcherRule
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ParcelListViewModelTest {
    @get:Rule val mainDispatcher = MainDispatcherRule()
    private val store = ViewModelStore()
    @After fun tearDown() = store.clear()

    @Test
    fun `failed list load can be retried without recreating the screen`() = runTest {
        val repository = FakeParcelRepository().apply {
            listSource = { throw IOException("Database unavailable") }
        }
        val viewModel = ParcelListViewModel(repository).also { store.put("list", it) }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        runCurrent()

        assertTrue(viewModel.uiState.value.hasError)
        assertFalse(viewModel.uiState.value.isLoading)
        assertEquals(1, repository.listSubscriptions)

        val parcels = ParcelMockDataFactory().createParcels()
        repository.listSource = { flowOf(parcels) }
        viewModel.retry()
        runCurrent()

        assertFalse(viewModel.uiState.value.hasError)
        assertEquals(parcels.map { it.id }, viewModel.uiState.value.parcels.map { it.id })
        assertEquals(2, repository.listSubscriptions)
    }

    @Test
    fun `empty database is successful content and not a load failure`() = runTest {
        val viewModel = ParcelListViewModel(FakeParcelRepository()).also { store.put("list", it) }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        runCurrent()

        assertFalse(viewModel.uiState.value.hasError)
        assertFalse(viewModel.uiState.value.isLoading)
        assertTrue(viewModel.uiState.value.parcels.isEmpty())
    }
}
