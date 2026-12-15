package com.yavin.parcelonmap.testing

import com.yavin.parcelonmap.data.model.Parcel
import com.yavin.parcelonmap.data.repository.ParcelRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

class FakeParcelRepository : ParcelRepository {
    var listSource: () -> Flow<List<Parcel>> = { flowOf(emptyList()) }
    var parcelSource: (String) -> Flow<Parcel?> = { flowOf(null) }
    var replace: suspend (List<Parcel>) -> Unit = {}
    var listSubscriptions = 0
        private set
    var parcelSubscriptions = 0
        private set

    override fun observeParcels(): Flow<List<Parcel>> {
        listSubscriptions++
        return listSource()
    }

    override fun observeParcel(parcelId: String): Flow<Parcel?> {
        parcelSubscriptions++
        return parcelSource(parcelId)
    }

    override suspend fun replaceParcels(parcels: List<Parcel>) = replace(parcels)
}
