package com.yavin.parcelonmap.ui.blurlab

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BlurLabSettingsSheet(
    screen: LabScreen, config: BlurLabConfig, onChange: (BlurLabConfig) -> Unit,
    onDismiss: () -> Unit, onReset: () -> Unit, extra: @Composable ColumnScope.() -> Unit = {}
) {
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = Modifier.testTag("blur_lab_settings").semantics { testTagsAsResourceId = true }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Experiment settings", style = MaterialTheme.typography.titleLarge)
            val limitation = config.limitation(screen) ?: blurSupport(config.algorithm)
            if (limitation != null) Text("Unavailable: $limitation", color = MaterialTheme.colorScheme.error)
            LabChoice("Blur algorithm", config.algorithm, BlurAlgorithm.entries) { onChange(config.copy(algorithm = it)) }
            val acquisitions = when (screen) {
                LabScreen.Image -> listOf(Acquisition.None, Acquisition.Direct, Acquisition.RepeatedImage)
                LabScreen.List, LabScreen.Calibration -> listOf(Acquisition.None, Acquisition.GraphicsLayer)
                LabScreen.Map -> listOf(Acquisition.None, Acquisition.MapSnapshot)
            }
            LabChoice("Background acquisition", config.acquisition, acquisitions) { onChange(config.copy(acquisition = it)) }
            LabChoice("Panel appearance", config.appearance, PanelAppearance.entries) { onChange(config.copy(appearance = it)) }
            if (config.algorithm == BlurAlgorithm.Uniform) LabSlider("Uniform radius", config.uniformDp, 0f..48f, "dp") { onChange(config.copy(uniformDp = it)) }
            if (config.algorithm == BlurAlgorithm.Progressive) {
                LabSlider("Progressive start", config.startDp, 0f..48f, "dp") { onChange(config.copy(startDp = it)) }
                LabSlider("Progressive end", config.endDp, 0f..48f, "dp") { onChange(config.copy(endDp = it)) }
                LabChoice("Gradient direction", config.direction, GradientDirection.entries) { onChange(config.copy(direction = it)) }
            }
            LabSlider("Overlay alpha", config.overlayAlpha, 0f..1f, "") { onChange(config.copy(overlayAlpha = it)) }
            LabSlider("Corner radius", config.cornerDp, 0f..48f, "dp") { onChange(config.copy(cornerDp = it)) }
            LabSlider("Panel height", config.panelHeightDp, 120f..240f, "dp") { onChange(config.copy(panelHeightDp = it)) }
            LabChoice("Visible panels", config.panels, PanelLayout.entries) { onChange(config.copy(panels = it)) }
            if (config.acquisition in listOf(Acquisition.RepeatedImage, Acquisition.GraphicsLayer, Acquisition.MapSnapshot)) {
                LabChoice(if (config.productionSnapshotCap) "Downsampling factor (512px cap requires 1x)" else "Downsampling factor", config.downsample, listOf(1, 2, 4, 8)) { onChange(config.copy(downsample = it)) }
                LabChoice("Sampling margin dp (-1 = automatic)", config.samplingMarginDp, listOf(-1f, 0f, 48f, 72f, 144f)) { onChange(config.copy(samplingMarginDp = it)) }
                LabSwitch("Offscreen control layer (requires None blur)", config.offscreenControl) { onChange(config.copy(offscreenControl = it)) }
            }
            val motions = when (screen) {
                LabScreen.Image -> listOf(MotionMode.Idle, MotionMode.Horizontal, MotionMode.Vertical, MotionMode.Zoom, MotionMode.Combined, MotionMode.Rotation, MotionMode.Radius)
                LabScreen.List -> listOf(MotionMode.Idle, MotionMode.Vertical)
                LabScreen.Map -> listOf(MotionMode.Idle, MotionMode.Horizontal, MotionMode.Vertical, MotionMode.Zoom, MotionMode.RouteReplay)
                LabScreen.Calibration -> listOf(MotionMode.Idle, MotionMode.Horizontal, MotionMode.Vertical, MotionMode.Combined)
            }
            LabChoice("Motion", config.motion, motions) { onChange(config.copy(motion = it)) }
            LabChoice("Motion speed", config.speed, MotionSpeed.entries) { onChange(config.copy(speed = it)) }
            extra()
            LabSwitch("Show diagnostics", config.diagnostics) { onChange(config.copy(diagnostics = it)) }
            LabSwitch("Enable trace sections", config.tracing) { onChange(config.copy(tracing = it)) }
            TextButton(onClick = onReset) { Text("Reset to preset defaults") }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
internal fun <T> LabChoice(label: String, value: T, values: List<T>, onSelect: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth().testTag(labControlTag("choice", label))) { Text("$label: $value") }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }, modifier = Modifier.semantics { testTagsAsResourceId = true }) {
            values.forEach { option -> DropdownMenuItem(text = { Text(option.toString()) }, modifier = Modifier.testTag(labControlTag("option", option.toString())), onClick = { expanded = false; onSelect(option) }) }
        }
    }
}

@Composable
internal fun LabSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, unit: String, onChange: (Float) -> Unit) {
    // Reproducible settings across display densities: whole dp/px, or 0.01 for alpha.
    val steps = if (unit.isEmpty()) 99 else (range.endInclusive - range.start).toInt().minus(1).coerceAtLeast(0)
    val state = remember(range, steps) { SliderState(value = value, steps = steps, trackRange = range) }
    SideEffect { state.value = value }
    Text("$label: %.2f %s".format(value, unit), style = MaterialTheme.typography.labelLarge)
    Slider(state = state, onValueChange = { state.value = it; onChange(it) }, modifier = Modifier.testTag(labControlTag("slider", label)))
}

@Composable
internal fun LabSwitch(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, Modifier.weight(1f).padding(top = 12.dp))
        Switch(value, onCheckedChange = onChange, modifier = Modifier.testTag(labControlTag("switch", label)))
    }
}

private fun labControlTag(kind: String, label: String): String =
    "blur_lab_${kind}_" + label.lowercase(java.util.Locale.ROOT).replace(Regex("[^a-z0-9]+"), "_").trim('_')

@Composable
internal fun ColumnScope.LabScreenSettings(screen: LabScreen, config: BlurLabConfig, onChange: (BlurLabConfig) -> Unit) {
    when (screen) {
        LabScreen.Image -> LabChoice("Image source", config.source, listOf(BackgroundSource.StaticImage, BackgroundSource.AnimatedImage)) { onChange(config.copy(source = it)) }
        LabScreen.List -> LabChoice("List complexity", config.complexity, ListComplexity.entries) { onChange(config.copy(complexity = it)) }
        LabScreen.Map -> if (config.acquisition == Acquisition.MapSnapshot) {
            LabChoice("Snapshot stage", config.snapshotStage, SnapshotStage.entries) { onChange(config.copy(snapshotStage = it)) }
            LabChoice("Requested FPS (0 = as fast as possible)", config.snapshotHz, listOf(1, 4, 8, 15, 30, 0)) { onChange(config.copy(snapshotHz = it)) }
            LabSwitch("Adaptive request rate", config.adaptive) { onChange(config.copy(adaptive = it)) }
            LabSwitch("Production snapshot cap (≤512px)", config.productionSnapshotCap) { onChange(config.copy(productionSnapshotCap = it)) }
            LabSwitch("Only after camera idle", config.idleOnly) { onChange(config.copy(idleOnly = it)) }
        }
        LabScreen.Calibration -> {
            LabChoice("Pattern", config.pattern, Pattern.entries) { onChange(config.copy(pattern = it)) }
            LabSlider("Stripe / grid size", config.patternSizePx, 8f..128f, "px") { onChange(config.copy(patternSizePx = it)) }
            LabChoice("Fixed motion (px/s at Normal speed)", config.calibrationPxPerSecond, listOf(100f, 300f, 600f, 1200f)) { onChange(config.copy(calibrationPxPerSecond = it)) }
            LabChoice("Simulated delay Hz (0 = synchronized)", config.simulatedHz, listOf(0, 30, 15, 8, 4, 1)) { onChange(config.copy(simulatedHz = it)) }
            LabSwitch("Blue / amber colors", config.alternateColors) { onChange(config.copy(alternateColors = it)) }
            LabSwitch("Alignment markers", config.alignmentMarkers) { onChange(config.copy(alignmentMarkers = it)) }
        }
    }
}
