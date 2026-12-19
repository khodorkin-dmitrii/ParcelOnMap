package com.yavin.parcelonmap.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
sealed interface AppRoute : NavKey {

    @Serializable
    data object ParcelList : AppRoute

    @Serializable
    data class ParcelMap(val parcelId: String) : AppRoute

    @Serializable
    data object Settings : AppRoute

    @Serializable
    data object CreateParcel : AppRoute

    @Serializable
    data object RouteBuilder : AppRoute

    @Serializable
    data object BlurLabHome : AppRoute

    @Serializable
    data class BlurLabImage(val preset: String = "A0", val benchmark: Boolean = false) : AppRoute

    @Serializable
    data class BlurLabList(val preset: String = "B0", val benchmark: Boolean = false) : AppRoute

    @Serializable
    data class BlurLabMap(val preset: String = "C0", val benchmark: Boolean = false) : AppRoute

    @Serializable
    data class BlurLabCalibration(val preset: String = "D0", val benchmark: Boolean = false) : AppRoute
}
