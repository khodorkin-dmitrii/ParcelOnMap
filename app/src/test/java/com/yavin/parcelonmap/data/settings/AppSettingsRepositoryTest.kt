package com.yavin.parcelonmap.data.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import com.yavin.parcelonmap.testing.FakeSettingsDataStore
import com.yavin.parcelonmap.ui.theme.AppThemeMode
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.buffer

@OptIn(ExperimentalCoroutinesApi::class)
class AppSettingsRepositoryTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun `failed initial read returns a safe theme for startup`() = runTest {
        val store = FakeSettingsDataStore().apply { nextReadFailure = IOException("Read failed") }

        assertEquals(AppThemeMode.System, AppSettingsRepository(store).themeMode.first())
        assertEquals(1, store.readAttempts)
    }

    @Test
    fun `theme observation recovers after a transient read failure`() = runTest {
        val store = FakeSettingsDataStore(
            preferencesOf(stringPreferencesKey("theme_mode") to "dark")
        ).apply { nextReadFailure = IOException("Read failed") }

        val themes = AppSettingsRepository(store).themeMode.take(2).toList()

        assertEquals(listOf(AppThemeMode.System, AppThemeMode.Dark), themes)
        assertEquals(2, store.readAttempts)
    }

    @Test
    fun `read cancellation propagates instead of becoming a fallback theme`() = runTest {
        val cancellation = CancellationException("Screen closed")
        val store = FakeSettingsDataStore().apply { nextReadFailure = cancellation }
        try {
            AppSettingsRepository(store).themeMode.first()
            fail("Cancellation should propagate")
        } catch (error: CancellationException) {
            assertSame(cancellation, error)
        }
        assertEquals(1, store.readAttempts)
    }

    @Test
    fun `unexpected read failure is not hidden as a storage error`() = runTest {
        val failure = IllegalStateException("Programming error")
        val store = FakeSettingsDataStore().apply { nextReadFailure = failure }
        try {
            AppSettingsRepository(store).themeMode.first()
            fail("Unexpected failure should propagate")
        } catch (error: IllegalStateException) {
            assertSame(failure, error)
        }
    }

    @Test
    fun `corrupted preferences recover and allow saving a new theme`() = runTest {
        val file = folder.newFile("settings.preferences_pb")
        file.writeBytes(byteArrayOf(0xff.toByte()))
        val path = file.absolutePath.toPath()
        val dataStore = PreferenceDataStoreFactory.create(
            // Android FileStorage uses renameTo in JVM tests, which cannot replace files on Windows.
            storage = OkioStorage(
                fileSystem = FileSystem.SYSTEM,
                serializer = PreferencesSerializer,
                producePath = { path }
            ),
            corruptionHandler = appSettingsCorruptionHandler,
            scope = backgroundScope
        )
        val repository = AppSettingsRepository(dataStore)

        // Check actual recovery rather than the repository's fallback after an IOException.
        assertEquals(emptyPreferences(), dataStore.data.first())
        assertEquals(AppThemeMode.System, repository.themeMode.first())
        repository.setThemeMode(AppThemeMode.Dark)
        assertEquals(AppThemeMode.Dark, repository.themeMode.first())
        repository.setThemeMode(AppThemeMode.Light)
        assertEquals(AppThemeMode.Light, repository.themeMode.first())

        FileSystem.SYSTEM.source(path).buffer().use { source ->
            val persisted = PreferencesSerializer.readFrom(source)
            assertEquals("light", persisted[stringPreferencesKey("theme_mode")])
        }
    }
}
