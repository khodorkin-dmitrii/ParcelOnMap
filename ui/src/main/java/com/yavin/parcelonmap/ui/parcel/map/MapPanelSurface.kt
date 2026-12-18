package com.yavin.parcelonmap.ui.parcel.map

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.blur.BlurRadiusSpec
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** A single map-only snapshot shared by the panels on one screen. Never persisted. */
class MapPanelBackdrop internal constructor() {
    internal var frame by mutableStateOf<MapPanelFrame?>(null)
    internal var mapBounds by mutableStateOf(Rect.Zero)
}

internal data class MapPanelFrame(val image: ImageBitmap, val mapSize: IntSize) {
    fun covers(mapBounds: Rect, panelBounds: Rect): Boolean =
        mapSize.width == mapBounds.width.roundToInt() &&
            mapSize.height == mapBounds.height.roundToInt() &&
            panelBounds.width > 0 && panelBounds.height > 0 &&
            panelBounds.left >= mapBounds.left && panelBounds.top >= mapBounds.top &&
            panelBounds.right <= mapBounds.right && panelBounds.bottom <= mapBounds.bottom
}

@Composable
fun rememberMapPanelBackdrop(): MapPanelBackdrop? {
    val view = LocalView.current
    val inspectionMode = LocalInspectionMode.current
    // Progressive blur needs API 33 and a hardware-rendered host. Older devices keep solid panels.
    return remember(view, inspectionMode) {
        if (Build.VERSION.SDK_INT >= 33 && view.isHardwareAccelerated && !inspectionMode) {
            MapPanelBackdrop()
        } else null
    }
}

@Composable
fun MapPanelSurface(
    backdrop: MapPanelBackdrop?,
    modifier: Modifier = Modifier,
    shape: Shape = RectangleShape,
    content: @Composable BoxScope.() -> Unit
) {
    var panelBounds by remember { mutableStateOf(Rect.Zero) }
    val colors = MaterialTheme.colorScheme
    val surface = colors.surface
    val darkPanel = surface.luminance() < 0.5f
    val tint = if (darkPanel) lerp(surface, colors.surfaceContainerHigh, 0.35f) else surface
    val blurSpec = remember { BlurRadiusSpec.verticalGradient(startRadius = 12.dp, endRadius = 24.dp) }

    Surface(
        modifier = modifier.onGloballyPositioned { panelBounds = it.boundsInRoot() },
        shape = shape,
        color = surface,
        contentColor = if (darkPanel) Color.White else colors.onSurface
    ) {
        Box {
            if (backdrop != null) {
                Canvas(Modifier.matchParentSize().blur(blurRadiusSpec = blurSpec)) {
                    // Observe frames only while drawing: snapshot updates don't recompose panel content.
                    val frame = backdrop.frame ?: return@Canvas
                    val mapBounds = backdrop.mapBounds
                    if (!frame.covers(mapBounds, panelBounds)) return@Canvas
                    // Snapshot and panel share root coordinates, including edge-to-edge insets.
                    drawImage(
                        image = frame.image,
                        dstOffset = IntOffset(
                            (mapBounds.left - panelBounds.left).roundToInt(),
                            (mapBounds.top - panelBounds.top).roundToInt()
                        ),
                        dstSize = IntSize(mapBounds.width.roundToInt(), mapBounds.height.roundToInt())
                    )
                }
                // Keep themed contrast even over bright labels or dark satellite/map tiles.
                Box(Modifier.matchParentSize().drawBehind {
                    if (backdrop.frame?.covers(backdrop.mapBounds, panelBounds) == true) {
                        drawRect(tint.copy(alpha = 0.68f))
                    }
                })
            }
            content()
        }
    }
}
