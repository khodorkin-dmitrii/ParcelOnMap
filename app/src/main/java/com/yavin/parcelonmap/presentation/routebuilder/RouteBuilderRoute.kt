package com.yavin.parcelonmap.presentation.routebuilder

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yavin.parcelonmap.ui.routebuilder.RouteBuilderScreen

@Composable
fun RouteBuilderRoute(
    onBackClick: () -> Unit,
    viewModel: RouteBuilderViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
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
        onPlay = viewModel::play
    )
}
