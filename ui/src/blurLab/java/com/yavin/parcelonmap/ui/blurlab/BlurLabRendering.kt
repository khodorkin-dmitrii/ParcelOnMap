package com.yavin.parcelonmap.ui.blurlab

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.blur.BlurRadiusSpec
import androidx.compose.ui.graphics.blur.BlurStop
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.*
import kotlin.math.max

internal class LabBackdrop {
    var layer: GraphicsLayer? = null
    var coordinates: LayoutCoordinates? = null
    var size = Size.Zero
    var frame by mutableStateOf<ImageBitmap?>(null)
    var frameSourceSize = IntSize.Zero
    var prepared by mutableStateOf(false)
    var issue by mutableStateOf<String?>(null)
    private val consumers = mutableSetOf<ReplayNode>()
    fun attach(node: ReplayNode) { consumers.add(node) }
    fun detach(node: ReplayNode) { consumers.remove(node) }
    fun changed() { consumers.forEach { if (it.isAttached) it.invalidateDraw() } }
}

@Composable
internal fun blurSupport(algorithm: BlurAlgorithm): String? {
    val hardware = LocalView.current.isHardwareAccelerated
    return when {
        algorithm == BlurAlgorithm.None -> null
        LocalInspectionMode.current -> "Blur unavailable in Preview."
        !hardware -> "Blur requires hardware acceleration."
        algorithm == BlurAlgorithm.Uniform && Build.VERSION.SDK_INT < 31 -> "Uniform Blur requires Android 12 / API 31+."
        algorithm == BlurAlgorithm.Progressive && Build.VERSION.SDK_INT < 33 -> "Progressive Blur requires Android 13 / API 33+."
        else -> null
    }
}

internal fun Modifier.labBlur(config: BlurLabConfig, clock: LabClock, factor: Int = 1, overscanDp: Float = 0f): Modifier = when (config.algorithm) {
    BlurAlgorithm.None -> this
    BlurAlgorithm.Uniform -> if (config.motion == MotionMode.Radius) blur {
        blurRadiusSpec = BlurRadiusSpec.uniform(animatedRadius(config.uniformDp, clock.seconds).dp / factor)
        edgeTreatment = BlurredEdgeTreatment.Rectangle
    } else blur((config.uniformDp / factor).dp, BlurredEdgeTreatment.Rectangle)
    BlurAlgorithm.Progressive -> blur {
        val start = if (config.motion == MotionMode.Radius) animatedRadius(config.startDp, clock.seconds) else config.startDp
        val end = if (config.motion == MotionMode.Radius) animatedRadius(config.endDp, clock.seconds) else config.endDp
        blurRadiusSpec = BlurRadiusSpec.linearGradient(
            start = DpOffset((overscanDp / factor).dp, (overscanDp / factor).dp),
            end = if (config.direction == GradientDirection.Vertical)
                DpOffset((overscanDp / factor).dp, size.height - (overscanDp / factor).dp)
            else DpOffset(size.width - (overscanDp / factor).dp, (overscanDp / factor).dp),
            stops = listOf(BlurStop(0f, (start / factor).dp), BlurStop(1f, (end / factor).dp))
        )
        edgeTreatment = BlurredEdgeTreatment.Rectangle
    }
}

private fun animatedRadius(radius: Float, seconds: Double) = radius * (0.5f + 0.5f * kotlin.math.sin(seconds).toFloat())

internal fun Modifier.recordLabBackground(
    backdrop: LabBackdrop,
    layer: GraphicsLayer?,
    config: BlurLabConfig,
    invalidation: () -> Unit,
    recordOverride: (DrawScope.() -> Unit)? = null
): Modifier = onPlaced { backdrop.coordinates = it }.drawWithContent {
    val resized = backdrop.size != size
    backdrop.size = size
    if (layer == null) {
        drawContent()
        // Effect layers can draw before the source's first draw. Wake static replays once sized.
        if (resized) backdrop.changed()
    } else {
        invalidation()
        labTrace(config.tracing, "layerRecord") {
            layer.record(size = IntSize(size.width.toInt(), size.height.toInt())) {
                if (recordOverride != null) recordOverride() else this@drawWithContent.drawContent()
            }
        }
        labTrace(config.tracing, "backgroundDraw") {
            if (recordOverride == null) drawLayer(layer) else drawContent()
        }
        backdrop.changed()
    }
}

/** Explicit consumers invalidate only their draw, never the source or foreground composition. */
internal class ReplayNode(var draw: ContentDrawScope.() -> Unit, var backdrop: LabBackdrop) : Modifier.Node(), DrawModifierNode {
    override fun onAttach() { backdrop.attach(this) }
    override fun onDetach() { backdrop.detach(this) }
    override fun ContentDrawScope.draw() { draw.invoke(this) }
}

private data class ReplayElement(val backdrop: LabBackdrop, val draw: ContentDrawScope.() -> Unit) : ModifierNodeElement<ReplayNode>() {
    override fun create() = ReplayNode(draw, backdrop)
    override fun update(node: ReplayNode) {
        if (node.backdrop !== backdrop) { node.backdrop.detach(node); node.backdrop = backdrop; backdrop.attach(node) }
        node.draw = draw
        node.invalidateDraw()
    }
    override fun InspectorInfo.inspectableProperties() { name = "labReplay" }
}

@Composable
internal fun LabPanels(
    config: BlurLabConfig,
    clock: LabClock,
    backdrop: LabBackdrop,
    diagnostics: LabDiagnostics,
    drawImage: (DrawScope.(Size) -> Unit)?
) {
    Box(Modifier.fillMaxSize().padding(16.dp)) {
        if (config.panels in listOf(PanelLayout.Top, PanelLayout.Both, PanelLayout.Four)) {
            LabPanel(config, clock, backdrop, diagnostics, drawImage, true,
                Modifier.align(Alignment.TopCenter).fillMaxWidth().height(config.panelHeightDp.dp))
        }
        if (config.panels in listOf(PanelLayout.Bottom, PanelLayout.Both, PanelLayout.Four)) {
            LabPanel(config, clock, backdrop, diagnostics, drawImage, false,
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(config.panelHeightDp.dp))
        }
        if (config.panels == PanelLayout.Four) {
            Row(Modifier.align(Alignment.Center).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(2) {
                    LabPanel(config, clock, backdrop, diagnostics, drawImage, true,
                        Modifier.weight(1f).height(config.panelHeightDp.dp))
                }
            }
        }
    }
}

@Composable
private fun LabPanel(
    config: BlurLabConfig, clock: LabClock, backdrop: LabBackdrop, diagnostics: LabDiagnostics,
    drawImage: (DrawScope.(Size) -> Unit)?, top: Boolean, modifier: Modifier
) {
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val color = MaterialTheme.colorScheme.surface
    val replay = config.appearance == PanelAppearance.Backdrop && config.acquisition in listOf(Acquisition.RepeatedImage, Acquisition.GraphicsLayer, Acquisition.MapSnapshot)
    val factor = config.downsample
    val maxRadius = when (config.algorithm) {
        BlurAlgorithm.None -> 0f
        BlurAlgorithm.Uniform -> config.uniformDp
        BlurAlgorithm.Progressive -> max(config.startDp, config.endDp)
    }
    // Three radii of overscan, followed by final shape clipping. Viewport edges still clamp.
    val paddingDp = if (config.samplingMarginDp >= 0f) config.samplingMarginDp else maxRadius * 3f
    Box(modifier.onPlaced {
        coordinates[0] = it
        diagnostics.panelWidth = it.size.width; diagnostics.panelHeight = it.size.height
    }.clip(RoundedCornerShape(config.cornerDp.dp))) {
        if (replay) {
            Box(Modifier.matchParentSize()
                .layout { measurable, constraints ->
                    val padding = paddingDp.dp.roundToPx()
                    val w = downsampledSize(constraints.maxWidth + 2 * padding, factor)
                    val h = downsampledSize(constraints.maxHeight + 2 * padding, factor)
                    val placeable = measurable.measure(Constraints.fixed(w, h))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        if (factor == 1) placeable.place(-padding, -padding)
                        else placeable.placeWithLayer(-padding, -padding) {
                            transformOrigin = TransformOrigin(0f, 0f)
                            scaleX = factor.toFloat(); scaleY = factor.toFloat()
                            compositingStrategy = CompositingStrategy.Offscreen
                        }
                    }
                }
                .then(if (config.offscreenControl) Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen } else Modifier)
                .labBlur(config, clock, factor, paddingDp)
                .then(ReplayElement(backdrop) {
                    diagnostics.layerWidth = size.width.toInt()
                    diagnostics.layerHeight = size.height.toInt()
                    val root = backdrop.coordinates
                    val panel = coordinates[0]
                    if (root != null && panel != null && root.isAttached && panel.isAttached) {
                        val origin = root.localPositionOf(panel, Offset.Zero)
                        val padding = paddingDp.dp.toPx()
                        labTrace(config.tracing, "layerDraw") {
                            scale(1f / factor, Offset.Zero) {
                                translate(padding - origin.x, padding - origin.y) {
                                    when (config.acquisition) {
                                        Acquisition.GraphicsLayer -> backdrop.layer?.let { drawLayer(it) }
                                        Acquisition.RepeatedImage -> drawImage?.invoke(this, backdrop.size)
                                        Acquisition.MapSnapshot -> backdrop.frame?.let { image ->
                                            if (backdrop.frameSourceSize == IntSize(backdrop.size.width.toInt(), backdrop.size.height.toInt())) {
                                                drawImage(image, dstSize = backdrop.frameSourceSize)
                                                diagnostics.drawnNs = labNow()
                                                diagnostics.measurement?.draw(diagnostics.frameRequestNs, diagnostics.drawnNs)
                                            }
                                        }
                                        else -> Unit
                                    }
                                }
                            }
                        }
                    }
                    drawContent()
                }))
        }
        Box(Modifier.matchParentSize().background(color.copy(alpha = if (config.appearance == PanelAppearance.Opaque) 1f else config.overlayAlpha)))
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            if (top) Row(Modifier.fillMaxSize().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Place, contentDescription = null)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text("Sample title", style = MaterialTheme.typography.titleMedium)
                    Text("Secondary information", style = MaterialTheme.typography.bodyMedium)
                }
                IconButton(onClick = {}) { Icon(Icons.Default.Favorite, contentDescription = "Favorite sample") }
            } else Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text("Sample panel", style = MaterialTheme.typography.titleMedium)
                    Text("A clear foreground over a detailed background.\nText and actions remain unblurred.", style = MaterialTheme.typography.bodyMedium)
                }
                Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {}) { Text("Cancel") }
                    Button(onClick = {}) { Text("Confirm") }
                }
            }
        }
    }
}
