package com.yavin.parcelonmap.blurlab

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.yavin.parcelonmap.navigation.AppRoute
import com.yavin.parcelonmap.ui.R
import com.yavin.parcelonmap.ui.blurlab.BlurLabHomeScreen
import com.yavin.parcelonmap.ui.blurlab.BlurLabScreen
import com.yavin.parcelonmap.ui.blurlab.LabScreen

const val BLUR_LAB_AVAILABLE = true

@Composable
fun BlurLabAction(onOpen: () -> Unit) {
    IconButton(onClick = onOpen) { Icon(painterResource(R.drawable.ic_blur_lab), stringResource(R.string.blur_lab_open)) }
}

@Composable
fun BlurLabDestination(screen: String, preset: String, benchmark: Boolean, onBack: () -> Unit, onOpen: (AppRoute) -> Unit) {
    if (screen == "home") BlurLabHomeScreen(onBack) { target ->
        onOpen(when (target) {
            LabScreen.Image -> AppRoute.BlurLabImage()
            LabScreen.List -> AppRoute.BlurLabList()
            LabScreen.Map -> AppRoute.BlurLabMap()
            LabScreen.Calibration -> AppRoute.BlurLabCalibration()
        })
    } else BlurLabScreen(LabScreen.entries.first { it.tag == screen }, preset, benchmark, onBack)
}
