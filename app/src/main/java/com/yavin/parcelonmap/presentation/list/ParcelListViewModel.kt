package com.yavin.parcelonmap.presentation.list

import android.database.sqlite.SQLiteException
import java.io.IOException
import androidx.lifecycle.ViewModel
import com.yavin.parcelonmap.data.model.Parcel
import com.yavin.parcelonmap.data.repository.ParcelRepository
import com.yavin.parcelonmap.ui.parcel.list.ParcelListItemUiModel
import com.yavin.parcelonmap.ui.parcel.list.ParcelListUiState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import androidx.lifecycle.viewModelScope

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ParcelListViewModel @Inject constructor(
    repository: ParcelRepository
) : ViewModel() {

    private val formatter = DateTimeFormatter.ofPattern("dd MMM HH:mm")
    private val zoneId = ZoneId.systemDefault()

    private val retryRequest = MutableStateFlow(0)

    val uiState: StateFlow<ParcelListUiState> = retryRequest
        .flatMapLatest {
            flow {
                emit(ParcelListUiState(isLoading = true))
                emitAll(repository.observeParcels().map { parcels ->
                    ParcelListUiState(parcels = parcels.map(::toUiModel))
                })
            }.catch { error ->
                if (error !is IOException && error !is SQLiteException) throw error
                emit(ParcelListUiState(hasError = true))
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = ParcelListUiState(isLoading = true)
        )

    fun retry() {
        retryRequest.update { it + 1 }
    }

    private fun toUiModel(parcel: Parcel): ParcelListItemUiModel {
        val sortedPoints = parcel.routePoints.sortedBy { it.timestamp }
        val firstPoint = sortedPoints.firstOrNull()
        val lastPoint = parcel.routePoints.maxByOrNull { it.timestamp }

        return ParcelListItemUiModel(
            id = parcel.id,
            trackingNumber = parcel.trackingNumber,
            fromCity = firstPoint?.cityName.orEmpty(),
            destinationCity = lastPoint?.cityName.orEmpty(),
            status = parcel.status,
            lastCity = lastPoint?.cityName.orEmpty(),
            lastUpdatedText = lastPoint?.timestamp
                ?.atZone(zoneId)
                ?.format(formatter)
                .orEmpty()
        )
    }

}
