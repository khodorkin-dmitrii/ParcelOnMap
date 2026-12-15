package com.yavin.parcelonmap.presentation.settings

import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.ViewModelStore
import com.yavin.parcelonmap.data.sample.ParcelMockDataFactory
import com.yavin.parcelonmap.data.settings.AppSettingsRepository
import com.yavin.parcelonmap.testing.FakeParcelRepository
import com.yavin.parcelonmap.testing.FakeSettingsDataStore
import com.yavin.parcelonmap.testing.MainDispatcherRule
import com.yavin.parcelonmap.ui.theme.AppThemeMode
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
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
class SettingsViewModelTest {
    @get:Rule val mainDispatcher = MainDispatcherRule()
    private val viewModels = ViewModelStore()
    @After fun tearDown() = viewModels.clear()

    private fun viewModel(
        settings: FakeSettingsDataStore,
        parcels: FakeParcelRepository = FakeParcelRepository()
    ) = SettingsViewModel(
        AppSettingsRepository(settings),
        ImportMockParcelsUseCase(parcels, ParcelMockDataFactory())
    ).also { viewModels.put("settings", it) }

    @Test
    fun `failed theme write keeps the saved theme and a later selection recovers`() = runTest {
        val settings = FakeSettingsDataStore(
            preferencesOf(stringPreferencesKey("theme_mode") to "light")
        ).apply { writeFailure = IOException("Disk full") }
        val viewModel = viewModel(settings)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        runCurrent()

        viewModel.onThemeModeSelected(AppThemeMode.Dark)
        runCurrent()
        assertEquals(AppThemeMode.Light, viewModel.uiState.value.themeMode)
        assertTrue(viewModel.uiState.value.hasThemeSaveError)

        settings.writeFailure = null
        viewModel.onThemeModeSelected(AppThemeMode.Dark)
        runCurrent()
        assertEquals(AppThemeMode.Dark, viewModel.uiState.value.themeMode)
        assertFalse(viewModel.uiState.value.hasThemeSaveError)
    }

    @Test
    fun `cancelled theme write is not shown as a save failure`() = runTest {
        val settings = FakeSettingsDataStore().apply { writeFailure = CancellationException() }
        val viewModel = viewModel(settings)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        viewModel.onThemeModeSelected(AppThemeMode.Dark)
        runCurrent()

        assertFalse(viewModel.uiState.value.hasThemeSaveError)
        assertEquals(AppThemeMode.System, viewModel.uiState.value.themeMode)
    }

    @Test
    fun `failed import reports failure and allows another attempt`() = runTest {
        val parcels = FakeParcelRepository().apply { replace = { throw IOException("Disk full") } }
        val viewModel = viewModel(FakeSettingsDataStore(), parcels)
        val events = mutableListOf<SettingsEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.events.collect { events += it } }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        viewModel.onLoadSampleDataClick()
        runCurrent()
        assertEquals(listOf(SettingsEvent.SampleDataImportFailed), events)
        assertFalse(viewModel.uiState.value.isSampleDataImporting)

        parcels.replace = {}
        viewModel.onLoadSampleDataClick()
        runCurrent()
        assertEquals(SettingsEvent.SampleDataImportSucceeded, events.last())
    }

    @Test
    fun `cancelled import does not emit an error message`() = runTest {
        val parcels = FakeParcelRepository().apply { replace = { throw CancellationException() } }
        val viewModel = viewModel(FakeSettingsDataStore(), parcels)
        val events = mutableListOf<SettingsEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.events.collect { events += it } }
        viewModel.onLoadSampleDataClick()
        runCurrent()
        assertTrue(events.isEmpty())
    }
}
