package com.yavin.parcelonmap.ui.blurlab

import android.graphics.Paint
import androidx.core.graphics.createBitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.*

@Composable
internal fun rememberLabImage(): ImageBitmap? {
    val image by produceState<ImageBitmap?>(null) {
        value = withContext(Dispatchers.Default) {
            val bitmap = createBitmap(1200, 1600)
            val canvas = android.graphics.Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            canvas.drawColor(android.graphics.Color.rgb(235, 239, 247))
            for (y in 0 until 1600 step 32) for (x in 0 until 1200 step 32) {
                paint.color = android.graphics.Color.rgb((x * 7 + y) % 256, (y * 3 + x) % 256, (x + y * 5) % 256)
                canvas.drawRect(x.toFloat(), y.toFloat(), x + 26f, y + 26f, paint)
            }
            paint.color = android.graphics.Color.BLACK
            paint.textSize = 22f
            for (y in 30 until 1600 step 96) canvas.drawText("Parcel Blur Lab · coordinate row $y · Aa 0123456789", 16f, y.toFloat(), paint)
            paint.color = android.graphics.Color.WHITE
            paint.strokeWidth = 3f
            for (x in 0 until 1200 step 100) canvas.drawLine(x.toFloat(), 0f, 1200f - x, 1600f, paint)
            bitmap.asImageBitmap()
        }
    }
    return image
}

internal fun DrawScope.drawLabImage(image: ImageBitmap, viewport: Size, config: BlurLabConfig, clock: LabClock) {
    val motion = if (config.source == BackgroundSource.StaticImage) MotionMode.Idle else config.motion
    // Radius-only motion must update the effect, not invalidate the original image display list.
    val t = if (motion in listOf(MotionMode.Idle, MotionMode.Radius)) LabTransform() else labTransform(clock.seconds, motion, config.speed)
    val scale = max(viewport.width / image.width, viewport.height / image.height) * 1.6f * t.scale
    val w = image.width * scale
    val h = image.height * scale
    withTransform({
        translate(t.x, t.y)
        rotate(t.rotation, Offset(viewport.width / 2, viewport.height / 2))
    }) {
        drawImage(image, dstOffset = androidx.compose.ui.unit.IntOffset(((viewport.width - w) / 2).roundToInt(), ((viewport.height - h) / 2).roundToInt()),
            dstSize = IntSize(w.roundToInt(), h.roundToInt()))
    }
}

@Composable
internal fun ImageLabBackground(config: BlurLabConfig, clock: LabClock, image: ImageBitmap, modifier: Modifier) {
    Canvas(modifier) { labTrace(config.tracing, "backgroundDraw") { drawLabImage(image, size, config, clock) } }
}

@Composable
internal fun ListLabBackground(config: BlurLabConfig, clock: LabClock, image: ImageBitmap?, backdrop: LabBackdrop, layer: GraphicsLayer?, modifier: Modifier) {
    val state = rememberLazyListState()
    val density = LocalDensity.current
    val height = when (config.complexity) { ListComplexity.Simple -> 96; ListComplexity.Normal -> 140; ListComplexity.Complex -> 188 }
    val rowPx = with(density) { (height + 8).dp.toPx() }
    LaunchedEffect(clock.generation, config.complexity) { state.scrollToItem(0) }
    if (config.motion != MotionMode.Idle) LaunchedEffect(state, clock, config.motion, config.speed, rowPx) {
        snapshotFlow { clock.seconds }.collect { seconds ->
            val pixels = seconds * 100 * config.speed.multiplier
            state.scrollToItem((pixels / rowPx).toInt() % 180, (pixels % rowPx).toInt())
        }
    }
    val data = remember { (0 until 200).toList() }
    LazyColumn(state = state, verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.recordLabBackground(backdrop, layer, config, invalidation = {
            state.firstVisibleItemIndex; state.firstVisibleItemScrollOffset
        })) {
        items(data, key = { it }, contentType = { config.complexity }) { index ->
            Card(Modifier.fillMaxWidth().height(height.dp)) {
                Row(Modifier.fillMaxSize().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (config.complexity != ListComplexity.Simple && image != null) {
                        Canvas(Modifier.size(64.dp)) {
                            drawImage(image, dstSize = IntSize(size.width.toInt(), size.height.toInt()))
                        }
                    }
                    Column {
                        Text("Parcel #${1000 + index}", style = MaterialTheme.typography.titleMedium)
                        Text("Deterministic delivery row $index", style = MaterialTheme.typography.bodyMedium)
                        Box(Modifier.padding(top = 8.dp).width((40 + index % 5 * 20).dp).height(12.dp).background(Color(0xFF2255AA + index * 170L)))
                        if (config.complexity == ListComplexity.Complex) {
                            Text("Route · Hub ${index % 7} · ${(index * 13) % 100}%")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                repeat(3) { n -> Surface(color = MaterialTheme.colorScheme.secondaryContainer) { Text("Stage $n", Modifier.padding(4.dp)) } }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CalibrationLabBackground(config: BlurLabConfig, clock: LabClock, backdrop: LabBackdrop, layer: GraphicsLayer?, modifier: Modifier) {
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 18f; color = android.graphics.Color.BLACK } }
    // Direct primitive recording for D4: child display lists must not update the delayed layer.
    Canvas(modifier.recordLabBackground(backdrop, layer, config, { clock.seconds },
        recordOverride = if (config.simulatedHz > 0) ({
            val sampled = floor(clock.seconds * config.simulatedHz) / config.simulatedHz
            drawLabPattern(config, sampled, paint)
        }) else null)) {
        labTrace(config.tracing, "backgroundDraw") { drawLabPattern(config, clock.seconds, paint) }
    }
}

private fun DrawScope.drawLabPattern(config: BlurLabConfig, seconds: Double, paint: Paint) {
    val cell = config.patternSizePx.coerceAtLeast(4f)
    val diagonal = if (config.motion == MotionMode.Combined) 1 / sqrt(2.0) else 1.0
    val travel = seconds * config.calibrationPxPerSecond * config.speed.multiplier * diagonal
    val distance = (travel % (cell * 8)).toFloat()
    val worldCells = floor(travel / (cell * 8)).toInt() * 8
    val x = if (config.motion in listOf(MotionMode.Horizontal, MotionMode.Combined)) distance else 0f
    val y = if (config.motion in listOf(MotionMode.Vertical, MotionMode.Combined)) distance else 0f
    val a = if (config.alternateColors) Color(0xFF001C55) else Color.Black
    val b = if (config.alternateColors) Color(0xFFFFB000) else Color.White
    drawRect(b)
    translate(-x, -y) {
        val cols = ceil(size.width / cell).toInt() + 9
        val rows = ceil(size.height / cell).toInt() + 9
        for (row in 0..rows) for (col in 0..cols) {
            val left = col * cell; val top = row * cell
            when (config.pattern) {
                Pattern.VerticalStripes -> if (col % 2 == 0) drawRect(a, Offset(left, top), Size(cell, cell))
                Pattern.HorizontalStripes -> if (row % 2 == 0) drawRect(a, Offset(left, top), Size(cell, cell))
                Pattern.Checkerboard -> if ((row + col) % 2 == 0) drawRect(a, Offset(left, top), Size(cell, cell))
                Pattern.Grid -> { drawLine(a, Offset(left, top), Offset(left + cell, top), 1f); drawLine(a, Offset(left, top), Offset(left, top + cell), 1f) }
                Pattern.ColorBars -> drawRect(Color.hsv((col % 8) * 45f, 0.8f, 0.9f), Offset(left, top), Size(cell, cell))
                Pattern.Detail -> {
                    drawCircle(a, cell / 5, Offset(left + cell / 2, top + cell / 2))
                    val worldCol = col + if (config.motion in listOf(MotionMode.Horizontal, MotionMode.Combined)) worldCells else 0
                    val worldRow = row + if (config.motion in listOf(MotionMode.Vertical, MotionMode.Combined)) worldCells else 0
                    drawIntoCanvas { it.nativeCanvas.drawText("$worldCol:$worldRow", left, top + 18, paint) }
                }
            }
        }
    }
    if (config.alignmentMarkers) {
        drawLine(Color.Red, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 2f)
        drawLine(Color.Red, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 2f)
    }
}
