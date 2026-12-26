package ca.locationswitcher.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import ca.locationswitcher.app.geo.LatLon
import java.io.DataInputStream
import java.io.InputStream
import kotlin.math.cos

/** Coastlines, lakes and borders bundled with the app (Natural Earth, public domain), for drawing without a network. */
class Outline(val land: List<Ring>, val lakes: List<Ring>, val borders: List<Ring>, val regions: List<Ring>) {

    /** Longitude/latitude pairs in hundredths of a degree. */
    class Ring(val points: ShortArray) {
        val minX: Int; val maxX: Int; val minY: Int; val maxY: Int
        init {
            var x0 = Int.MAX_VALUE; var x1 = Int.MIN_VALUE; var y0 = Int.MAX_VALUE; var y1 = Int.MIN_VALUE
            for (i in points.indices step 2) {
                x0 = minOf(x0, points[i].toInt()); x1 = maxOf(x1, points[i].toInt())
                y0 = minOf(y0, points[i + 1].toInt()); y1 = maxOf(y1, points[i + 1].toInt())
            }
            minX = x0; maxX = x1; minY = y0; maxY = y1
        }
    }

    companion object {
        fun read(stream: InputStream): Outline {
            val input = DataInputStream(stream.buffered(1 shl 16))
            fun layer() = List(input.readInt()) { Ring(ShortArray(input.readInt() * 2) { input.readShort() }) }
            return Outline(layer(), layer(), layer(), layer())
        }
    }
}

private const val DEGREES_TALL = 13f

/** A small regional map centred on [center], drawn entirely from data on the phone. */
@Composable
fun LocatorMap(outline: Outline?, center: LatLon, running: Boolean, modifier: Modifier = Modifier) {
    val colors = LocalMapColors.current
    val mark = if (running) MaterialTheme.colorScheme.primary else colors.idle
    Box(
        modifier.clipToBounds().drawWithCache {
            val scale = size.height / DEGREES_TALL / 100f
            val squeeze = cos(Math.toRadians(center.latitude)).toFloat().coerceAtLeast(0.15f)
            val cx = (center.longitude * 100).toFloat()
            val cy = (center.latitude * 100).toFloat()
            val halfW = size.width / 2 / (scale * squeeze)
            val halfH = size.height / 2 / scale

            fun path(rings: List<Outline.Ring>, close: Boolean) = Path().apply {
                fillType = PathFillType.EvenOdd
                // Repeat the world on both sides so the date line has no gap.
                for (shift in intArrayOf(-36000, 0, 36000)) for (ring in rings) {
                    if (ring.maxX + shift < cx - halfW || ring.minX + shift > cx + halfW) continue
                    if (ring.maxY < cy - halfH || ring.minY > cy + halfH) continue
                    val p = ring.points
                    for (i in p.indices step 2) {
                        val x = size.width / 2 + (p[i] + shift - cx) * scale * squeeze
                        val y = size.height / 2 - (p[i + 1] - cy) * scale
                        if (i == 0) moveTo(x, y) else lineTo(x, y)
                    }
                    if (close) close()
                }
            }

            val land = outline?.let { path(it.land, true) }
            val lakes = outline?.let { path(it.lakes, true) }
            val borders = outline?.let { path(it.borders, false) }
            val regions = outline?.let { path(it.regions, false) }
            onDrawBehind {
                drawRect(colors.water)
                land?.let { drawPath(it, colors.land) }
                regions?.let { drawPath(it, colors.region, style = Stroke(1.dp.toPx())) }
                lakes?.let { drawPath(it, colors.water) }
                borders?.let { drawPath(it, colors.border, style = Stroke(1.5.dp.toPx())) }
            }
        }
    ) {
        if (running) {
            val pulse by rememberInfiniteTransition(label = "pulse")
                .animateFloat(0f, 1f, infiniteRepeatable(tween(2_200, easing = LinearEasing)), label = "ring")
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(mark.copy(alpha = 0.45f * (1 - pulse)), radius = (20 + 34 * pulse).dp.toPx(), style = Stroke(2.dp.toPx()))
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 3.5.dp.toPx()
            // Solid ring: simulating. Dashed ring: chosen, not simulating.
            val dash = if (running) null else PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx()))
            drawCircle(mark, radius = 20.dp.toPx(), style = Stroke(stroke, pathEffect = dash))
            drawCircle(mark, radius = 3.5.dp.toPx())
        }
    }
}
