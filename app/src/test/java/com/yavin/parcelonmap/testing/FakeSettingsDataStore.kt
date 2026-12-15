package com.yavin.parcelonmap.testing

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

class FakeSettingsDataStore(initial: Preferences = emptyPreferences()) : DataStore<Preferences> {
    private val preferences = MutableStateFlow(initial)
    var nextReadFailure: Exception? = null
    var writeFailure: Exception? = null
    var readAttempts = 0
        private set

    override val data = flow {
        readAttempts++
        val failure = nextReadFailure
        nextReadFailure = null
        if (failure != null) throw failure
        emitAll(preferences)
    }

    override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
        writeFailure?.let { throw it }
        return transform(preferences.value).also { preferences.value = it }
    }
}
