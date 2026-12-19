package com.yavin.parcelonmap.blurlab

import androidx.compose.runtime.Composable
import com.yavin.parcelonmap.navigation.AppRoute

const val BLUR_LAB_AVAILABLE = false

@Composable
fun BlurLabAction(onOpen: () -> Unit) = Unit

@Composable
fun BlurLabDestination(screen: String, preset: String, benchmark: Boolean, onBack: () -> Unit, onOpen: (AppRoute) -> Unit) = Unit
