package com.yavin.parcelonmap

import android.Manifest
import android.content.pm.PackageManager
import android.location.Location
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.filters.SdkSuppress
import androidx.core.content.ContextCompat
import com.yavin.parcelonmap.presentation.routebuilder.DeviceLocationSource
import com.yavin.parcelonmap.presentation.routebuilder.RouteBuilderLocationFlow
import com.yavin.parcelonmap.presentation.routebuilder.RouteBuilderViewModel
import com.yavin.parcelonmap.ui.theme.ParcelOnMapTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.Assume.assumeFalse
import org.junit.rules.TestName
import org.junit.runners.MethodSorters
import java.io.FileInputStream

@SdkSuppress(minSdkVersion = 28)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class RouteBuilderLocationFlowTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val testName = TestName()
    private val source = FakeLocationSource()
    private val viewModel = RouteBuilderViewModel()
    private val showFlow = mutableStateOf(true)

    @Before
    fun grantLocationForProviderTests() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val packageName = instrumentation.targetContext.packageName
        if (testName.methodName == "aPermissionDenialsAndReturnFromSettings") {
            // The system-dialog scenario needs a fresh install/reset; do not revoke a user's permission.
            assumeFalse(ContextCompat.checkSelfPermission(
                instrumentation.targetContext, Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED)
            return
        }
        instrumentation.uiAutomation.grantRuntimePermission(packageName, Manifest.permission.ACCESS_COARSE_LOCATION)
        instrumentation.uiAutomation.grantRuntimePermission(packageName, Manifest.permission.ACCESS_FINE_LOCATION)
    }

    @Test
    fun aPermissionDenialsAndReturnFromSettings() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        showContent()
        compose.runOnIdle { assertEquals(0, source.requests) }
        compose.onNodeWithText("Locate").performClick()
        denySystemPermission()
        compose.onNodeWithText("Locate").performClick()
        compose.onNodeWithText("Continue").performClick()
        denySystemPermission()
        compose.onNodeWithText("Open settings").assertExists()
        compose.runOnIdle { assertEquals(0, source.requests) }
        compose.onNodeWithText("Open settings").performClick()
        compose.waitUntil(timeoutMillis = 10_000) {
            instrumentation.uiAutomation.rootInActiveWindow?.packageName?.toString() == "com.android.settings"
        }
        val packageName = instrumentation.targetContext.packageName
        instrumentation.uiAutomation.grantRuntimePermission(packageName, Manifest.permission.ACCESS_COARSE_LOCATION)
        instrumentation.uiAutomation.executeShellCommand("input keyevent 4").use { descriptor ->
            FileInputStream(descriptor.fileDescriptor).use { it.readBytes() }
        }
        compose.waitUntil(timeoutMillis = 10_000) { viewModel.uiState.value.cameraMoveRequest != null }
        compose.runOnIdle {
            assertTrue(viewModel.uiState.value.points.isEmpty())
            assertEquals(12f, viewModel.uiState.value.cameraMoveRequest!!.camera.zoom)
        }
    }

    @Test
    fun onlyClickStartsRequestAndApproximateResultMovesCameraWithoutAddingPoint() {
        source.pending = CompletableDeferred()
        showContent()
        compose.runOnIdle { assertEquals(0, source.requests) }
        compose.onNodeWithText("Locate").performClick()
        compose.onNodeWithText("Locating").assertIsNotEnabled()
        compose.runOnIdle {
            assertEquals(1, source.requests)
            source.pending!!.complete(testLocation(accuracy = 500f))
        }
        compose.waitUntil { viewModel.uiState.value.cameraMoveRequest != null }
        compose.runOnIdle {
            val request = viewModel.uiState.value.cameraMoveRequest!!
            assertEquals(47.5, request.camera.latitude, 0.0)
            assertEquals(19.0, request.camera.longitude, 0.0)
            assertEquals(12f, request.camera.zoom)
            assertTrue(viewModel.uiState.value.points.isEmpty())
        }
        compose.onNodeWithText("Location is approximate. Adjust the position using the crosshair before adding a point.").assertExists()
    }

    @Test
    fun nullLocationShowsRetryAndSuccessfulRetryPreservesRoute() {
        source.nextLocation = null
        viewModel.onAimChanged(10.0, 20.0, null, false)
        viewModel.addPoint()
        val original = viewModel.uiState.value.points
        showContent()
        compose.onNodeWithText("Locate").performClick()
        compose.onNodeWithText("Could not find a recent location in time. Try again outdoors or with a better signal.").assertExists()
        compose.runOnIdle { source.nextLocation = testLocation() }
        compose.onNodeWithText("Retry").performClick()
        compose.waitUntil { viewModel.uiState.value.cameraMoveRequest != null }
        compose.runOnIdle {
            assertEquals(2, source.requests)
            assertEquals(original, viewModel.uiState.value.points)
            assertEquals(16f, viewModel.uiState.value.cameraMoveRequest!!.camera.zoom)
        }
    }

    @Test
    fun unavailableLocationSettingsOfferSettingsAndCancelDoesNotRequestCoordinates() {
        source.enabled = false
        showContent()
        compose.onNodeWithText("Locate").performClick()
        compose.onNodeWithText("Open settings").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(0, source.requests) }
        compose.onNodeWithText("Locate").assertExists()
    }

    @Test
    fun leavingScreenCancelsPendingRequestAndDoesNotMoveCamera() {
        source.pending = CompletableDeferred()
        showContent()
        compose.onNodeWithText("Locate").performClick()
        compose.runOnIdle {
            assertEquals(1, source.requests)
            showFlow.value = false
        }
        compose.waitUntil { source.cancelled }
        compose.runOnIdle {
            assertFalse(source.pending!!.isCompleted)
            source.pending!!.complete(testLocation())
        }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(null, viewModel.uiState.value.cameraMoveRequest) }
    }

    private fun showContent() {
        compose.setContent {
            ParcelOnMapTheme {
                if (showFlow.value) {
                    val snackbar = androidx.compose.runtime.remember { SnackbarHostState() }
                    Column {
                        RouteBuilderLocationFlow(
                            enabled = true,
                            snackbarHostState = snackbar,
                            onLocationFound = viewModel::onDeviceLocationFound,
                            locationSource = source
                        ) { busy, onClick ->
                            Button(onClick = onClick, enabled = !busy) { Text(if (busy) "Locating" else "Locate") }
                        }
                        SnackbarHost(snackbar)
                    }
                }
            }
        }
    }

    private fun denySystemPermission() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        fun findDeny(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            val id = node.viewIdResourceName.orEmpty()
            if (id.endsWith("/permission_deny_button") ||
                id.endsWith("/permission_deny_and_dont_ask_again_button")
            ) return node
            repeat(node.childCount) { index -> findDeny(node.getChild(index))?.let { return it } }
            return null
        }
        var button: AccessibilityNodeInfo? = null
        compose.waitUntil(timeoutMillis = 10_000) {
            button = findDeny(automation.rootInActiveWindow)
            button != null
        }
        assertTrue(button!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private class FakeLocationSource : DeviceLocationSource {
        var enabled = true
        var requests = 0
        var cancelled = false
        var pending: CompletableDeferred<Location?>? = null
        var nextLocation: Location? = testLocation()
        override fun isLocationEnabled() = enabled
        override suspend fun checkSettings(precise: Boolean) {
            check(enabled)
        }
        override suspend fun currentLocation(precise: Boolean): Location? {
            requests++
            try {
                return if (pending != null) pending!!.await() else nextLocation
            } finally {
                cancelled = pending?.isCompleted == false
            }
        }
    }

    companion object {
        private fun testLocation(accuracy: Float = 5f) = Location("test").apply {
            latitude = 47.5
            longitude = 19.0
            this.accuracy = accuracy
        }
    }
}
