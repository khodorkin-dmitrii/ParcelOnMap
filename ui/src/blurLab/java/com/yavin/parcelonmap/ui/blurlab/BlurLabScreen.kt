package com.yavin.parcelonmap.ui.blurlab

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlurLabHomeScreen(onBack: () -> Unit, onOpen: (LabScreen) -> Unit) {
    Scaffold(modifier = Modifier.testTag("blur_lab_home").semantics { testTagsAsResourceId = true }, topBar = {
        TopAppBar(title = { Text("Compose Blur Lab") }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Back") }
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            LabScreen.entries.forEach { screen ->
                Card(onClick = { onOpen(screen) }, modifier = Modifier.fillMaxWidth().testTag("blur_lab_open_${screen.tag}")) {
                    Column(Modifier.padding(16.dp)) {
                        Text(screen.title, style = MaterialTheme.typography.titleLarge)
                        Text(screen.description, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
fun BlurLabScreen(screen: LabScreen, initialPreset: String, benchmark: Boolean, onBack: () -> Unit,
    automation: LabBenchmarkSession? = null) {
    val initial = remember(screen, initialPreset) { BlurLabPresets.find(screen, initialPreset) }
    var preset by remember(initial) { mutableStateOf(initial) }
    var config by remember(initial) { mutableStateOf(automation?.config ?: initial.config) }
    var runMode by remember(benchmark) { mutableStateOf(if (benchmark) LabRunMode.Benchmark else LabRunMode.Interactive) }
    var hidden by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    var presets by remember { mutableStateOf(false) }
    val limitation = config.limitation(screen) ?: blurSupport(config.algorithm)
    val motionActive = config.motion != MotionMode.Idle && config.source != BackgroundSource.StaticImage || config.motion == MotionMode.Radius
    val clock = rememberLabClock(motionActive && limitation == null)
    val backdrop = remember(clock.generation, preset.id) { LabBackdrop() }
    val diagnostics = remember(clock.generation, preset.id) { LabDiagnostics() }
    val image = if (screen in listOf(LabScreen.Image, LabScreen.List)) rememberLabImage() else null
    val hardware = LocalView.current.isHardwareAccelerated
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    val viewportCoordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    var mapReady by remember { mutableStateOf(false) }
    val hasFrame by remember(backdrop) { derivedStateOf { backdrop.frame != null } }
    val ready = viewportSize.width > 0 && viewportSize.height > 0 && limitation == null && when (screen) {
        LabScreen.Image, LabScreen.List -> image != null
        LabScreen.Map -> mapReady && (config.acquisition != Acquisition.MapSnapshot ||
            backdrop.prepared && (config.snapshotStage != SnapshotStage.Publish || hasFrame && backdrop.frameSourceSize == viewportSize))
        LabScreen.Calibration -> true
    }
    val density = androidx.compose.ui.platform.LocalDensity.current
    SideEffect {
        automation?.bind(clock, diagnostics, ready, backdrop.issue) {
            val origin = viewportCoordinates[0]?.takeIf { it.isAttached }?.positionInWindow()
            automation.metadata(config, viewportSize, origin, hardware, density.density, ready, backdrop.issue)
        }
        diagnostics.measurement = automation?.samples
    }
    LaunchedEffect(automation?.resetGeneration) {
        if (automation != null && automation.resetGeneration > 0) clock.restart()
    }
    fun toggleMotion() {
        if (!ready) return
        automation?.onToggle(!clock.playing)
        clock.playing = !clock.playing
    }
    val custom = config != preset.config
    val scenarioId = if (custom) "custom_${config.toString().hashCode().toUInt().toString(16)}" else preset.id
    fun restart() { clock.restart() }
    fun applyPreset(next: BlurLabPreset) { preset = next; config = next.config; restart() }

    // Source layers exist only in layer presets; baseline allocates no experimental GraphicsLayer.
    val layer = if (config.acquisition == Acquisition.GraphicsLayer && limitation == null) key(clock.generation, preset.id) { rememberGraphicsLayer() } else null
    SideEffect {
        backdrop.layer = layer
        if (image != null) {
            diagnostics.sourceWidth = image.width
            diagnostics.sourceHeight = image.height
        }
    }
    val traceScenario = config.tracing
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    if (clock.playing && traceScenario) LaunchedEffect(clock.generation, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val id = LabAsyncTrace.begin(true, "scenario")
            try { kotlinx.coroutines.awaitCancellation() } finally { LabAsyncTrace.end(true, "scenario", id) }
        }
    }

    BlurLabScaffold(screen.title, onBack, controlsVisible = !hidden && runMode == LabRunMode.Interactive,
        controls = {
            TextButton(onClick = ::toggleMotion, enabled = ready,
                modifier = Modifier.testTag(if (clock.playing) "blur_lab_stop" else "blur_lab_start")) { Text(if (clock.playing) "Pause" else "Play") }
            TextButton(onClick = ::restart, modifier = Modifier.testTag("blur_lab_restart")) { Text("Restart") }
            TextButton(onClick = { settings = true }, modifier = Modifier.testTag("blur_lab_settings_open")) { Text("Settings") }
            Box {
                TextButton(onClick = { presets = true }, modifier = Modifier.testTag("blur_lab_presets")) { Text(if (custom) "Custom (${preset.id})" else preset.id) }
                DropdownMenu(presets, onDismissRequest = { presets = false }, modifier = Modifier.heightIn(max = 400.dp).semantics { testTagsAsResourceId = true }) {
                    BlurLabPresets.forScreen(screen).forEach { option ->
                        DropdownMenuItem(text = { Text("${option.id} · ${option.title}") }, modifier = Modifier.testTag("blur_lab_preset_${option.id}"),
                            onClick = { presets = false; applyPreset(option) })
                    }
                }
            }
            TextButton(onClick = { applyPreset(preset) }, modifier = Modifier.testTag("blur_lab_reset")) { Text("Reset") }
            TextButton(onClick = { hidden = true }, modifier = Modifier.testTag("blur_lab_hide")) { Text("Hide") }
            TextButton(onClick = { restart(); config = config.copy(diagnostics = false); runMode = LabRunMode.Benchmark }, modifier = Modifier.testTag("blur_lab_benchmark")) { Text("Benchmark") }
        },
        hiddenControls = {
            // Reserved toolbar geometry stays identical. No controls enter the captured background.
            Box(Modifier.size(48.dp).testTag(if (clock.playing) "blur_lab_stop" else "blur_lab_start")
                .semantics { contentDescription = if (clock.playing) "Pause scenario" else "Start scenario" }
                .clickable(enabled = ready, onClick = ::toggleMotion))
            TextButton(onClick = { clock.playing = false; hidden = false; runMode = LabRunMode.Interactive }, modifier = Modifier.testTag("blur_lab_show")) { Text("Show controls") }
        }
    ) {
        Box(Modifier.fillMaxSize().clipToBounds().testTag("blur_lab_${screen.tag}")
            .onPlaced { viewportCoordinates[0] = it }
            .semantics {
                val origin = viewportCoordinates[0]?.takeIf { it.isAttached }?.positionInWindow()
                stateDescription = "${preset.id}; $runMode; $config"
                contentDescription = "viewport=${viewportSize.width}x${viewportSize.height}; origin=${origin?.x},${origin?.y}; hardware=$hardware; mode=$runMode"
            }
            .onSizeChanged { viewportSize = it }) {
            if (limitation != null) {
                Text("Unavailable: $limitation", Modifier.align(Alignment.Center).padding(24.dp), color = MaterialTheme.colorScheme.error)
            } else {
                val backgroundModifier = Modifier.fillMaxSize()
                when (screen) {
                    LabScreen.Image -> if (image != null) ImageLabBackground(config, clock, image,
                        backgroundModifier.recordLabBackground(backdrop, null, config, invalidation = {})
                            .then(if (config.acquisition == Acquisition.Direct) Modifier.labBlur(config, clock) else Modifier))
                    LabScreen.List -> ListLabBackground(config, clock, image, backdrop, layer, backgroundModifier)
                    LabScreen.Map -> MapLabBackground(config, clock, backdrop, diagnostics, viewportSize, { mapReady = it }, backgroundModifier)
                    LabScreen.Calibration -> CalibrationLabBackground(config, clock, backdrop, layer, backgroundModifier)
                }
                val drawImage: (DrawScope.(androidx.compose.ui.geometry.Size) -> Unit)? = if (image != null) ({ viewport -> drawLabImage(image, viewport, config, clock) }) else null
                if (config.panels != PanelLayout.None) LabPanels(config, clock, backdrop, diagnostics, drawImage)
                if (screen == LabScreen.Map && !ready) {
                    Text(backdrop.issue ?: if (mapReady) "Preparing snapshot…" else "Waiting for Google Maps…",
                        Modifier.align(Alignment.Center).padding(16.dp), color = MaterialTheme.colorScheme.error)
                }
            }
            // Semantics protocol adds no pixels or periodic UI work to a benchmark scenario.
            if (ready) Spacer(Modifier.size(1.dp).testTag("blur_lab_ready"))
            if (clock.playing) Spacer(Modifier.size(1.dp).testTag("blur_lab_running"))
            Spacer(Modifier.size(1.dp).testTag("blur_lab_scenario_$scenarioId"))
            if (config.diagnostics && runMode == LabRunMode.Interactive) {
                LabDiagnosticsOverlay(preset.id, custom, config, clock, diagnostics, Modifier.align(Alignment.Center))
            }
        }
    }
    if (settings && runMode == LabRunMode.Interactive) BlurLabSettingsSheet(screen, config,
        onChange = { config = it; clock.playing = false }, onDismiss = { settings = false }, onReset = { applyPreset(preset) },
        extra = { LabScreenSettings(screen, config) { config = it; clock.playing = false } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BlurLabScaffold(
    title: String, onBack: () -> Unit, controlsVisible: Boolean,
    controls: @Composable RowScope.() -> Unit, hiddenControls: @Composable RowScope.() -> Unit,
    content: @Composable () -> Unit
) {
    Scaffold(modifier = Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }, topBar = {
        Column {
            TopAppBar(title = { Text(title) }, navigationIcon = {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Back") }
            })
            Row(Modifier.fillMaxWidth().height(48.dp).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                if (controlsVisible) controls() else hiddenControls()
            }
        }
    }) { padding -> Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) { content() } }
}

@Composable
private fun LabDiagnosticsOverlay(id: String, custom: Boolean, config: BlurLabConfig, clock: LabClock, diagnostics: LabDiagnostics, modifier: Modifier) {
    var description by remember(diagnostics) { mutableStateOf(diagnostics.description()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(diagnostics, config, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val multiplier = if (config.motion == MotionMode.Radius) 0.5f + 0.5f * kotlin.math.sin(clock.seconds).toFloat() else 1f
                val effective = when (config.algorithm) {
                    BlurAlgorithm.None -> "Effective radius: none (no blur)"
                    BlurAlgorithm.Uniform -> "Effective screen radius: %.1f dp".format(config.uniformDp * multiplier)
                    BlurAlgorithm.Progressive -> "Effective screen radius: %.1f–%.1f dp".format(config.startDp * multiplier, config.endDp * multiplier)
                }
                description = "$effective\n" + diagnostics.description()
                delay(500)
            }
        }
    }
    Surface(modifier.padding(12.dp).testTag("blur_lab_diagnostics"), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)) {
        Text("${if (custom) "Custom / " else ""}$id · ${config.algorithm}\n" +
            "Configured U ${config.uniformDp} dp · P ${config.startDp}–${config.endDp} dp\n" +
            "Downsample ${config.downsample}x · overlay ${config.overlayAlpha}\n$description",
            Modifier.padding(8.dp), style = MaterialTheme.typography.labelSmall)
    }
}
