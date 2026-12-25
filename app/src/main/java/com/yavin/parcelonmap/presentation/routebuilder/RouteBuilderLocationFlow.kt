package com.yavin.parcelonmap.presentation.routebuilder

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.google.android.gms.common.api.ResolvableApiException
import com.yavin.parcelonmap.ui.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch

private enum class LocationStep {
    Idle, Rationale, Permission, PermissionSettings, WaitingPermissionSettings,
    CheckingSettings, Resolution, LocationSettings, WaitingLocationSettings, Locating, Error
}

/** Owns platform dialogs and the cancellable, foreground-only location request. */
@Composable
internal fun RouteBuilderLocationFlow(
    enabled: Boolean,
    snackbarHostState: SnackbarHostState,
    onLocationFound: (Double, Double, Boolean) -> Unit,
    locationSource: DeviceLocationSource? = null,
    content: @Composable (isLocating: Boolean, onMyLocationClick: () -> Unit) -> Unit
) {
    val context = LocalContext.current
    val activity = context.findActivity()
    val source = locationSource ?: remember(context) { GoogleDeviceLocationSource(context) }
    val scope = rememberCoroutineScope()
    val currentResources by rememberUpdatedState(LocalResources.current)
    var step by rememberSaveable { mutableStateOf(LocationStep.Idle) }
    var errorMessage by rememberSaveable { mutableStateOf(R.string.route_location_failed) }
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnLocationFound by rememberUpdatedState(onLocationFound)

    fun notice(message: Int) {
        scope.launch { snackbarHostState.showSnackbar(currentResources.getString(message)) }
    }
    fun needsRationale(): Boolean = activity != null &&
        (ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.ACCESS_COARSE_LOCATION) ||
            ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.ACCESS_FINE_LOCATION))

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (!currentEnabled) {
            step = LocationStep.Idle
        } else if (context.hasLocationPermission()) {
            step = LocationStep.CheckingSettings
        } else if (result.isNotEmpty() && !needsRationale()) {
            // Only classify a denial after a real request; false rationale alone also means "first use".
            step = LocationStep.PermissionSettings
        } else {
            step = LocationStep.Idle
            notice(R.string.route_location_permission_denied)
        }
    }
    val appSettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (step == LocationStep.WaitingPermissionSettings) {
            step = if (currentEnabled && context.hasLocationPermission()) LocationStep.CheckingSettings else LocationStep.Idle
            if (currentEnabled && !context.hasLocationPermission()) notice(R.string.route_location_permission_denied)
        }
    }
    val locationSettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (step == LocationStep.WaitingLocationSettings) {
            step = if (currentEnabled && source.isLocationEnabled()) LocationStep.CheckingSettings else LocationStep.Idle
            if (currentEnabled && !source.isLocationEnabled()) notice(R.string.route_location_disabled)
        }
    }
    val resolutionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val launchFailed = result.data?.hasExtra(
            ActivityResultContracts.StartIntentSenderForResult.EXTRA_SEND_INTENT_EXCEPTION
        ) == true
        step = when {
            !currentEnabled -> LocationStep.Idle
            launchFailed -> LocationStep.LocationSettings
            result.resultCode == Activity.RESULT_OK -> LocationStep.Locating
            else -> LocationStep.Idle
        }
        if (currentEnabled && !launchFailed && result.resultCode != Activity.RESULT_OK) {
            notice(R.string.route_location_disabled)
        }
    }

    fun requestPermission() {
        step = LocationStep.Permission
        permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }
    fun start() {
        if (!currentEnabled || (step != LocationStep.Idle && step != LocationStep.Error)) return
        when {
            context.hasLocationPermission() -> step = LocationStep.CheckingSettings
            needsRationale() -> step = LocationStep.Rationale
            else -> requestPermission()
        }
    }
    fun openSettings(intent: Intent, waiting: LocationStep) {
        try {
            step = waiting
            if (waiting == LocationStep.WaitingPermissionSettings) appSettingsLauncher.launch(intent)
            else locationSettingsLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            errorMessage = R.string.route_location_settings_unavailable
            step = LocationStep.Error
        } catch (_: SecurityException) {
            errorMessage = R.string.route_location_settings_unavailable
            step = LocationStep.Error
        }
    }

    LaunchedEffect(enabled) {
        if (!enabled) step = LocationStep.Idle
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (step == LocationStep.Locating || step == LocationStep.CheckingSettings) step = LocationStep.Idle
    }
    LaunchedEffect(step) {
        if (step != LocationStep.CheckingSettings && step != LocationStep.Locating) return@LaunchedEffect
        if (!context.hasLocationPermission()) {
            step = LocationStep.Idle
            notice(R.string.route_location_permission_denied)
            return@LaunchedEffect
        }
        try {
            val precise = context.hasPreciseLocationPermission()
            if (step == LocationStep.CheckingSettings) {
                try {
                    source.checkSettings(precise)
                    step = LocationStep.Locating
                } catch (resolution: ResolvableApiException) {
                    step = LocationStep.Resolution
                    try {
                        resolutionLauncher.launch(IntentSenderRequest.Builder(resolution.resolution).build())
                    } catch (_: Exception) {
                        step = LocationStep.LocationSettings
                    }
                }
            } else {
                val location = source.currentLocation(precise)
                if (location == null) {
                    errorMessage = R.string.route_location_timeout
                    step = LocationStep.Error
                } else if (currentEnabled) {
                    step = LocationStep.Idle
                    val approximate = !context.hasPreciseLocationPermission() || (location.hasAccuracy() && location.accuracy > 100f)
                    currentOnLocationFound(location.latitude, location.longitude, approximate)
                    if (approximate) notice(R.string.route_location_approximate)
                }
            }
        } catch (_: SecurityException) {
            step = LocationStep.Idle
            notice(R.string.route_location_permission_denied)
        } catch (_: TimeoutCancellationException) {
            errorMessage = R.string.route_location_timeout
            step = LocationStep.Error
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (!source.isLocationEnabled()) {
                step = LocationStep.LocationSettings
            } else {
                errorMessage = R.string.route_location_failed
                step = LocationStep.Error
            }
        }
    }

    val busy = step in listOf(
        LocationStep.Permission, LocationStep.CheckingSettings, LocationStep.Resolution,
        LocationStep.WaitingPermissionSettings, LocationStep.WaitingLocationSettings, LocationStep.Locating
    )
    content(busy) { if (!busy) start() }

    val dialogMessage = when (step) {
        LocationStep.Rationale -> R.string.route_location_permission_rationale
        LocationStep.PermissionSettings -> R.string.route_location_permission_settings
        LocationStep.LocationSettings -> R.string.route_location_enable_message
        LocationStep.Error -> errorMessage
        else -> null
    }
    if (dialogMessage != null) {
        AlertDialog(
            onDismissRequest = { step = LocationStep.Idle },
            title = { Text(stringResource(R.string.route_my_location)) },
            text = { Text(stringResource(dialogMessage)) },
            confirmButton = {
                TextButton(onClick = {
                    when (step) {
                        LocationStep.Rationale -> requestPermission()
                        LocationStep.PermissionSettings -> openSettings(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")),
                            LocationStep.WaitingPermissionSettings
                        )
                        LocationStep.LocationSettings -> openSettings(
                            Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS), LocationStep.WaitingLocationSettings
                        )
                        else -> start()
                    }
                }) {
                    Text(stringResource(when (step) {
                        LocationStep.Rationale -> R.string.route_location_continue
                        LocationStep.PermissionSettings, LocationStep.LocationSettings -> R.string.route_location_open_settings
                        else -> R.string.retry_button
                    }))
                }
            },
            dismissButton = {
                TextButton(onClick = { step = LocationStep.Idle }) { Text(stringResource(R.string.route_cancel)) }
            }
        )
    }
}

private fun Context.hasPreciseLocationPermission(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

private fun Context.hasLocationPermission(): Boolean = hasPreciseLocationPermission() ||
    ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
