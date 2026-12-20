package com.yavin.parcelonmap.ui.blurlab

import kotlin.math.cos
import kotlin.math.sin

enum class LabScreen(val title: String, val description: String, val tag: String) {
    Image("Image Lab", "Uniform and progressive blur on static and animated images.", "image"),
    List("Compose List Lab", "Dynamic backdrop blur over scrolling Compose content.", "list"),
    Map("Google Maps Lab", "Snapshot-based blur and Google Maps rendering overhead.", "map"),
    Calibration("Calibration Lab", "Visual alignment, background latency and rendering artifacts.", "calibration")
}

enum class BackgroundSource { StaticImage, AnimatedImage, ComposeList, GoogleMaps, Calibration }
enum class Acquisition { None, Direct, RepeatedImage, GraphicsLayer, MapSnapshot }
enum class BlurAlgorithm { None, Uniform, Progressive }
enum class PanelAppearance { Opaque, Translucent, Backdrop }
enum class PanelLayout { None, Top, Bottom, Both, Four }
enum class MotionMode { Idle, Horizontal, Vertical, Zoom, Combined, Rotation, RouteReplay, Radius }
enum class MotionSpeed(val multiplier: Float) { Slow(0.5f), Normal(1f), Fast(2f) }
enum class GradientDirection { Vertical, Horizontal }
enum class ListComplexity { Simple, Normal, Complex }
enum class Pattern { VerticalStripes, HorizontalStripes, Checkerboard, Grid, ColorBars, Detail }
enum class SnapshotStage { Capture, Scale, Publish }
enum class LabRunMode { Interactive, Benchmark }

data class BlurLabConfig(
    val source: BackgroundSource,
    val acquisition: Acquisition = Acquisition.None,
    val algorithm: BlurAlgorithm = BlurAlgorithm.None,
    val appearance: PanelAppearance = PanelAppearance.Translucent,
    val panels: PanelLayout = PanelLayout.Both,
    val uniformDp: Float = 16f,
    val startDp: Float = 12f,
    val endDp: Float = 24f,
    val direction: GradientDirection = GradientDirection.Vertical,
    val overlayAlpha: Float = 0.68f,
    val cornerDp: Float = 24f,
    val samplingMarginDp: Float = -1f,
    val offscreenControl: Boolean = false,
    val panelHeightDp: Float = 180f,
    val downsample: Int = 1,
    val snapshotDownsample: Int = 0, // 0 preserves interactive shared-factor behavior.
    val motion: MotionMode = MotionMode.Horizontal,
    val speed: MotionSpeed = MotionSpeed.Normal,
    val complexity: ListComplexity = ListComplexity.Normal,
    val pattern: Pattern = Pattern.Grid,
    val patternSizePx: Float = 48f,
    val calibrationPxPerSecond: Float = 100f,
    val alternateColors: Boolean = false,
    val alignmentMarkers: Boolean = true,
    val simulatedHz: Int = 0,
    val snapshotHz: Int = 4,
    val adaptive: Boolean = false,
    val productionSnapshotCap: Boolean = false,
    val snapshotStage: SnapshotStage = SnapshotStage.Publish,
    val idleOnly: Boolean = false,
    val diagnostics: Boolean = false,
    val tracing: Boolean = false
) {
    fun limitation(screen: LabScreen): String? = when {
        source !in when (screen) {
            LabScreen.Image -> listOf(BackgroundSource.StaticImage, BackgroundSource.AnimatedImage)
            LabScreen.List -> listOf(BackgroundSource.ComposeList)
            LabScreen.Map -> listOf(BackgroundSource.GoogleMaps)
            LabScreen.Calibration -> listOf(BackgroundSource.Calibration)
        } -> "Background source does not match the selected Lab."
        downsample !in listOf(1, 2, 4, 8) -> "Downsampling must be 1x, 2x, 4x or 8x."
        offscreenControl && (algorithm != BlurAlgorithm.None || acquisition !in listOf(Acquisition.RepeatedImage, Acquisition.GraphicsLayer, Acquisition.MapSnapshot)) -> "Offscreen control requires backdrop acquisition and Blur algorithm None."
        source == BackgroundSource.GoogleMaps && screen != LabScreen.Map -> "Google Maps requires Map Lab."
        screen == LabScreen.Map && acquisition !in listOf(Acquisition.None, Acquisition.MapSnapshot) -> "Map content is available through GoogleMap.snapshot only."
        screen == LabScreen.List && acquisition !in listOf(Acquisition.None, Acquisition.GraphicsLayer) -> "The list uses a single GraphicsLayer; no duplicated list."
        screen == LabScreen.Calibration && acquisition !in listOf(Acquisition.None, Acquisition.GraphicsLayer) -> "Calibration uses GraphicsLayer replay."
        screen == LabScreen.Image && acquisition !in listOf(Acquisition.None, Acquisition.Direct, Acquisition.RepeatedImage) -> "Image Lab uses direct drawing or a repeated image."
        acquisition == Acquisition.None && algorithm != BlurAlgorithm.None -> "Choose a background acquisition before enabling blur."
        appearance == PanelAppearance.Backdrop && acquisition == Acquisition.None && panels != PanelLayout.None -> "Backdrop appearance requires an acquired background."
        appearance == PanelAppearance.Backdrop && acquisition == Acquisition.Direct -> "Direct surface blur affects the image; choose Opaque or Translucent foreground panels."
        appearance != PanelAppearance.Backdrop && acquisition in listOf(Acquisition.RepeatedImage, Acquisition.GraphicsLayer) -> "Layer replay requires Backdrop panel appearance."
        acquisition == Acquisition.Direct && downsample != 1 -> "Direct surface downsampling is unavailable: this pipeline renders the original at full resolution."
        source == BackgroundSource.GoogleMaps && snapshotStage != SnapshotStage.Publish && algorithm != BlurAlgorithm.None -> "Capture/scale-only stages do not display a background to blur."
        source == BackgroundSource.GoogleMaps && snapshotStage == SnapshotStage.Publish && acquisition == Acquisition.MapSnapshot && appearance != PanelAppearance.Backdrop -> "Publishing snapshots requires Backdrop appearance; use Capture/Scale to omit drawing."
        source == BackgroundSource.GoogleMaps && snapshotStage == SnapshotStage.Capture && downsample != 1 -> "Capture-only does not perform downsampling."
        productionSnapshotCap && (source != BackgroundSource.GoogleMaps || downsample != 1 || snapshotStage == SnapshotStage.Capture) -> "The production 512px cap requires Map Scale/Publish stage and factor 1x."
        downsample != 1 && acquisition == Acquisition.None -> "Baseline has no acquired background to downsample."
        else -> null
    }
}

data class BlurLabPreset(val id: String, val screen: LabScreen, val title: String, val config: BlurLabConfig)

object BlurLabPresets {
    val all: List<BlurLabPreset> = buildList {
        fun addPreset(id: String, screen: LabScreen, title: String, config: BlurLabConfig) =
            add(BlurLabPreset(id, screen, title, config))
        val image = BlurLabConfig(BackgroundSource.AnimatedImage)
        fun image(id: String, title: String, config: BlurLabConfig) = addPreset(id, LabScreen.Image, title, config)
        image("A0", "Image only", image.copy(panels = PanelLayout.None))
        image("A1", "Translucent panels", image)
        val repeated = image.copy(acquisition = Acquisition.RepeatedImage, appearance = PanelAppearance.Backdrop)
        image("A2", "Repeated image, no blur", repeated)
        listOf(8f, 16f, 24f).forEachIndexed { i, r -> image("A${i + 3}", "Uniform $r dp", repeated.copy(algorithm = BlurAlgorithm.Uniform, uniformDp = r)) }
        listOf(0f to 16f, 8f to 24f, 12f to 24f).forEachIndexed { i, (a, b) -> image("A${i + 6}", "Progressive $a–$b dp", repeated.copy(algorithm = BlurAlgorithm.Progressive, startDp = a, endDp = b)) }
        image("A9", "Direct uniform surface", image.copy(acquisition = Acquisition.Direct, algorithm = BlurAlgorithm.Uniform))
        image("A10", "Direct progressive surface", image.copy(acquisition = Acquisition.Direct, algorithm = BlurAlgorithm.Progressive))
        image("A11", "Progressive 16–16 dp", repeated.copy(algorithm = BlurAlgorithm.Progressive, startDp = 16f, endDp = 16f))
        val list = BlurLabConfig(BackgroundSource.ComposeList, motion = MotionMode.Vertical)
        addPreset("B0", LabScreen.List, "List only", list.copy(panels = PanelLayout.None))
        addPreset("B1", LabScreen.List, "Opaque panels", list.copy(appearance = PanelAppearance.Opaque))
        addPreset("B2", LabScreen.List, "Translucent panels", list)
        val layer = list.copy(acquisition = Acquisition.GraphicsLayer, appearance = PanelAppearance.Backdrop)
        addPreset("B3", LabScreen.List, "GraphicsLayer replay", layer)
        addPreset("B4", LabScreen.List, "Layer + uniform", layer.copy(algorithm = BlurAlgorithm.Uniform))
        addPreset("B5", LabScreen.List, "Layer + progressive", layer.copy(algorithm = BlurAlgorithm.Progressive))
        addPreset("B6", LabScreen.List, "Layer + uniform / 4x", layer.copy(algorithm = BlurAlgorithm.Uniform, downsample = 4))
        addPreset("B7", LabScreen.List, "Layer + progressive / 4x", layer.copy(algorithm = BlurAlgorithm.Progressive, downsample = 4))
        val map = BlurLabConfig(BackgroundSource.GoogleMaps)
        fun map(id: String, title: String, config: BlurLabConfig) = addPreset(id, LabScreen.Map, title, config)
        map("C0", "Map only", map.copy(panels = PanelLayout.None))
        map("C1", "Opaque panels", map.copy(appearance = PanelAppearance.Opaque))
        map("C2", "Translucent panels", map)
        val snapshot = map.copy(acquisition = Acquisition.MapSnapshot, appearance = PanelAppearance.Backdrop)
        map("C3", "Snapshot callback only", snapshot.copy(panels = PanelLayout.None, snapshotStage = SnapshotStage.Capture))
        map("C4", "Snapshot + scale only / 4x", snapshot.copy(panels = PanelLayout.None, downsample = 4, snapshotStage = SnapshotStage.Scale))
        map("C5", "Snapshot + draw / 4x", snapshot.copy(downsample = 4))
        map("C6", "Snapshot + uniform / 4x", snapshot.copy(downsample = 4, algorithm = BlurAlgorithm.Uniform))
        map("C7", "Snapshot + progressive / 4x", snapshot.copy(downsample = 4, algorithm = BlurAlgorithm.Progressive))
        map("C8", "Progressive after camera idle", snapshot.copy(downsample = 4, algorithm = BlurAlgorithm.Progressive, idleOnly = true))
        map("C9", "Production adaptive policy / ≤512px", snapshot.copy(algorithm = BlurAlgorithm.Progressive, adaptive = true, productionSnapshotCap = true))
        val calibration = BlurLabConfig(BackgroundSource.Calibration)
        addPreset("D0", LabScreen.Calibration, "Original pattern", calibration.copy(panels = PanelLayout.None))
        val pattern = calibration.copy(acquisition = Acquisition.GraphicsLayer, appearance = PanelAppearance.Backdrop)
        addPreset("D1", LabScreen.Calibration, "Pattern replay", pattern)
        addPreset("D2", LabScreen.Calibration, "Pattern + uniform", pattern.copy(algorithm = BlurAlgorithm.Uniform))
        addPreset("D3", LabScreen.Calibration, "Pattern + progressive", pattern.copy(algorithm = BlurAlgorithm.Progressive))
        addPreset("D4", LabScreen.Calibration, "Simulated delay / 4 Hz", pattern.copy(algorithm = BlurAlgorithm.Progressive, simulatedHz = 4))
    }
    fun forScreen(screen: LabScreen) = all.filter { it.screen == screen }
    fun find(screen: LabScreen, id: String) = all.firstOrNull { it.screen == screen && it.id == id } ?: forScreen(screen).first()
}

data class LabTransform(val x: Float = 0f, val y: Float = 0f, val scale: Float = 1f, val rotation: Float = 0f)

fun labTransform(seconds: Double, motion: MotionMode, speed: MotionSpeed): LabTransform {
    val t = seconds * speed.multiplier
    return when (motion) {
        MotionMode.Horizontal -> LabTransform(x = sin(t * 0.5).toFloat() * 80f)
        MotionMode.Vertical -> LabTransform(y = sin(t * 0.5).toFloat() * 80f)
        MotionMode.Zoom -> LabTransform(scale = 1.15f + 0.15f * sin(t * 0.5).toFloat())
        MotionMode.Combined -> LabTransform(sin(t * 0.5).toFloat() * 60, cos(t * 0.5).toFloat() * 60, 1.2f + 0.1f * sin(t).toFloat())
        MotionMode.Rotation -> LabTransform(rotation = sin(t * 0.3).toFloat() * 12f)
        else -> LabTransform()
    }
}

fun downsampledSize(pixels: Int, factor: Int): Int = ((pixels + factor - 1) / factor).coerceAtLeast(1)
