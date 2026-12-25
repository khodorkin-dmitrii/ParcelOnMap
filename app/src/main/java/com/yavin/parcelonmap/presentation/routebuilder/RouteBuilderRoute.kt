package com.yavin.parcelonmap.presentation.routebuilder

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yavin.parcelonmap.ui.routebuilder.RouteBuilderScreen

@Composable
fun RouteBuilderRoute(
    onBackClick: () -> Unit,
    viewModel: RouteBuilderViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    RouteBuilderLocationFlow(
        enabled = !state.replay.isRunning && state.editingPointId == null,
        snackbarHostState = snackbarHostState,
        onLocationFound = viewModel::onDeviceLocationFound
    ) { isLocating, onMyLocationClick ->
        RouteBuilderScreen(
            state = state,
            onBackClick = onBackClick,
            onCameraChanged = viewModel::onCameraChanged,
            onAimChanged = viewModel::onAimChanged,
            onAddPoint = viewModel::addPoint,
            onDeletePoint = viewModel::deletePoint,
            onMovePoint = viewModel::movePoint,
            onEditLabel = viewModel::editLabel,
            onLabelChanged = viewModel::changeLabelDraft,
            onSaveLabel = viewModel::saveLabel,
            onDismissLabel = viewModel::dismissLabel,
            onPlay = viewModel::play,
            isLocating = isLocating,
            onMyLocationClick = onMyLocationClick,
            onCameraMoveHandled = viewModel::onCameraMoveHandled,
            snackbarHost = { SnackbarHost(snackbarHostState) }
        )
    }
}
