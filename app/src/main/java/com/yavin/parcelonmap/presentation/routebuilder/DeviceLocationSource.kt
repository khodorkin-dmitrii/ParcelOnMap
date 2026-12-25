package com.yavin.parcelonmap.presentation.routebuilder

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import androidx.core.location.LocationManagerCompat
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.Granularity
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.gms.tasks.Task
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout

internal interface DeviceLocationSource {
    fun isLocationEnabled(): Boolean
    suspend fun checkSettings(precise: Boolean)
    suspend fun currentLocation(precise: Boolean): Location?
}

internal class GoogleDeviceLocationSource(context: Context) : DeviceLocationSource {
    private val appContext = context.applicationContext
    private val client = LocationServices.getFusedLocationProviderClient(appContext)
    private val settings = LocationServices.getSettingsClient(appContext)

    override fun isLocationEnabled(): Boolean = LocationManagerCompat.isLocationEnabled(
        appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    )

    override suspend fun checkSettings(precise: Boolean) = withTimeout(10_000L) {
        val request = LocationSettingsRequest.Builder()
            .addLocationRequest(LocationRequest.Builder(priority(precise), 1000L).build())
            .setAlwaysShow(true)
            .build()
        settings.checkLocationSettings(request).awaitResult()
        Unit
    }

    // The caller checks permission before each request; revocation is handled by the UI flow.
    @SuppressLint("MissingPermission")
    override suspend fun currentLocation(precise: Boolean): Location? = withTimeout(20_000L) {
        val cancellation = CancellationTokenSource()
        val request = CurrentLocationRequest.Builder()
            .setPriority(priority(precise))
            .setGranularity(Granularity.GRANULARITY_PERMISSION_LEVEL)
            .setMaxUpdateAgeMillis(10_000L)
            .setDurationMillis(15_000L)
            .build()
        client.getCurrentLocation(request, cancellation.token).awaitResult { cancellation.cancel() }
    }

    private fun priority(precise: Boolean): Int =
        if (precise) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY
}

private suspend fun <T> Task<T>.awaitResult(onCancel: () -> Unit = {}): T =
    suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { onCancel() }
        addOnCompleteListener { task ->
            if (!continuation.isActive) return@addOnCompleteListener
            when {
                task.isCanceled -> continuation.cancel(CancellationException("Location request cancelled"))
                task.exception != null -> continuation.resumeWithException(task.exception!!)
                else -> continuation.resume(task.result)
            }
        }
    }
