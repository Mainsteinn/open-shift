package dev.mainstein.openshift.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val auroraBrush = Brush.linearGradient(listOf(Color(0xFF7C6CFF), Color(0xFF20C9A5)), Offset(26f, 22f), Offset(52f, 54f))

/** The layered-pages logo, drawn on a 64×64 grid. Colours follow the theme. */
@Composable
fun Logo(size: Dp, p: Palette) {
    Canvas(Modifier.size(size)) {
        scale(this.size.width / 64f, this.size.height / 64f, Offset.Zero) {
            drawRoundRect(p.logoBg, Offset(1f, 1f), Size(62f, 62f), CornerRadius(18f))
            drawRoundRect(p.logoLine, Offset(1f, 1f), Size(62f, 62f), CornerRadius(18f), style = Stroke(2f))
            drawRoundRect(p.logoL1, Offset(12f, 14f), Size(26f, 32f), CornerRadius(5f))
            drawRoundRect(p.logoL2, Offset(19f, 18f), Size(26f, 32f), CornerRadius(5f))
            drawRoundRect(auroraBrush, Offset(26f, 22f), Size(26f, 32f), CornerRadius(5f))
            val arrow = Path().apply { moveTo(32f, 38f); lineTo(46f, 38f); moveTo(41f, 33f); lineTo(46f, 38f); lineTo(41f, 43f) }
            drawPath(arrow, Color.White, style = Stroke(3.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

private val KIND = mapOf(
    "document" to (Color(0xFF4F86FF) to Color(0xFF2A5AD6)),
    "pdf" to (Color(0xFFFF5D62) to Color(0xFFD0303A)),
    "sheet" to (Color(0xFF2CBF74) to Color(0xFF138048)),
    "slides" to (Color(0xFFFF9A4D) to Color(0xFFD65F12)),
    "image" to (Color(0xFFB46BFF) to Color(0xFF7C33D6)),
    "video" to (Color(0xFFFF5A9A) to Color(0xFFC42A67)),
    "audio" to (Color(0xFF2FC6D9) to Color(0xFF0B8193)),
    "archive" to (Color(0xFFE0A72A) to Color(0xFFB07A0C)),
    "text" to (Color(0xFF8A90A6) to Color(0xFF545A70)),
)

/** A page with a folded corner, the kind's colour, a small symbol and the extension (40×48 grid). */
@Composable
fun FileIcon(kind: String, ext: String, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val (top, bottom) = KIND[kind] ?: KIND.getValue("text")
    Canvas(modifier.size(38.dp, 46.dp)) {
        scale(size.width / 40f, size.height / 48f, Offset.Zero) {
            val page = Path().apply {
                moveTo(6f, 1f); lineTo(26f, 1f); lineTo(39f, 14f); lineTo(39f, 41f)
                quadraticTo(39f, 47f, 33f, 47f); lineTo(6f, 47f); quadraticTo(0f, 47f, 0f, 41f)
                lineTo(0f, 7f); quadraticTo(0f, 1f, 6f, 1f); close()
            }
            drawPath(page, Brush.verticalGradient(listOf(top, bottom), 0f, 48f))
            val fold = Path().apply { moveTo(26f, 1f); lineTo(26f, 9f); quadraticTo(26f, 14f, 31f, 14f); lineTo(39f, 14f); close() }
            drawPath(fold, Color.White.copy(alpha = 0.35f))
            symbol(kind)
        }
        val label = ext.take(4).uppercase()
        val style = TextStyle(color = Color.White, fontSize = 7.sp, fontWeight = FontWeight.ExtraBold)
        val m = measurer.measure(label, style)
        drawText(m, topLeft = Offset((size.width - m.size.width) / 2f, size.height * 0.78f - m.size.height / 2f))
    }
}

private fun DrawScope.symbol(kind: String) {
    val w = Color.White
    when (kind) {
        "document" -> listOf(19f to 27f, 23.5f to 27f, 28f to 22f).forEach { (y, x2) -> drawLine(w, Offset(13f, y), Offset(x2, y), 2f, StrokeCap.Round) }
        "sheet" -> {
            drawRect(w, Offset(12f, 18f), Size(16f, 11f), style = Stroke(1.8f))
            drawLine(w, Offset(12f, 22f), Offset(28f, 22f), 1.8f); drawLine(w, Offset(12f, 25.5f), Offset(28f, 25.5f), 1.8f)
            drawLine(w, Offset(18f, 18f), Offset(18f, 29f), 1.8f)
        }
        "slides" -> {
            drawRoundRect(w, Offset(12f, 18f), Size(16f, 10f), CornerRadius(1.5f), style = Stroke(1.8f))
            drawLine(w, Offset(20f, 28f), Offset(20f, 31f), 1.8f, StrokeCap.Round)
        }
        "image" -> {
            drawCircle(w, 2f, Offset(16f, 20f))
            drawPath(Path().apply { moveTo(11f, 30f); lineTo(17f, 24f); lineTo(21f, 28f); lineTo(24f, 25f); lineTo(29f, 30f); close() }, w)
        }
        "video" -> drawPath(Path().apply { moveTo(17f, 18.5f); lineTo(17f, 28.5f); lineTo(25.5f, 23.5f); close() }, w)
        "audio" -> listOf(15f to 6f, 18f to 12f, 21f to 8f, 24f to 4f).forEach { (x, h) -> drawLine(w, Offset(x, 24f - h / 2), Offset(x, 24f + h / 2), 2f, StrokeCap.Round) }
        "pdf" -> drawPath(Path().apply { moveTo(14f, 29f); cubicTo(17f, 27f, 20f, 21f, 20f, 17f); cubicTo(20f, 15f, 18f, 15f, 18f, 17f); cubicTo(18f, 21f, 23f, 26f, 27f, 27f) }, w, style = Stroke(1.8f, cap = StrokeCap.Round))
        "archive" -> {
            for (y in listOf(15f, 19f, 23f)) drawLine(w, Offset(20f, y), Offset(20f, y + 2f), 2.4f, StrokeCap.Round)
            drawRoundRect(w, Offset(17f, 27f), Size(6f, 4f), CornerRadius(1f))
        }
        else -> {
            drawLine(w, Offset(14f, 18f), Offset(26f, 18f), 2.2f, StrokeCap.Round)
            drawLine(w, Offset(20f, 18f), Offset(20f, 30f), 2.2f, StrokeCap.Round)
        }
    }
}

/** Thin line glyphs on a 24×24 grid, in the Fluent manner. */
@Composable
fun Glyph(name: String, color: Color, modifier: Modifier = Modifier.size(20.dp)) {
    Canvas(modifier) {
        scale(this.size.width / 24f, this.size.height / 24f, Offset.Zero) {
            val s = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            fun line(vararg pts: Float) = drawPath(Path().apply {
                moveTo(pts[0], pts[1]); var i = 2
                while (i < pts.size) { lineTo(pts[i], pts[i + 1]); i += 2 }
            }, color, style = s)
            when (name) {
                "convert" -> { line(4f, 8f, 18f, 8f); line(14f, 4f, 18f, 8f, 14f, 12f); line(20f, 16f, 6f, 16f); line(10f, 12f, 6f, 16f, 10f, 20f) }
                "pdf" -> {
                    drawRoundRect(color, Offset(6f, 3f), Size(13f, 16f), CornerRadius(2f), style = s)
                    line(3f, 8f, 3f, 19f); line(3f, 19f, 3f, 21f, 14f, 21f); line(9f, 8f, 16f, 8f); line(9f, 11.5f, 16f, 11.5f); line(9f, 15f, 13f, 15f)
                }
                "history" -> { drawCircle(color, 8.5f, Offset(12f, 12f), style = s); line(12f, 7.5f, 12f, 12f, 15f, 14f) }
                "settings" -> {
                    drawCircle(color, 3f, Offset(12f, 12f), style = s)
                    for (k in 0 until 8) {
                        val a = Math.toRadians(k * 45.0)
                        val c = kotlin.math.cos(a).toFloat(); val n = kotlin.math.sin(a).toFloat()
                        line(12f + c * 6.5f, 12f + n * 6.5f, 12f + c * 9f, 12f + n * 9f)
                    }
                }
                "edit" -> { line(4f, 20f, 8f, 20f, 19f, 9f, 15f, 5f, 4f, 16f, 4f, 20f); line(13.5f, 6.5f, 17.5f, 10.5f) }
                "select" -> line(6f, 3f, 18f, 12f, 12.5f, 13.2f, 15f, 19f, 12.5f, 20.2f, 9.9f, 14.4f, 6f, 18f, 6f, 3f)
                "text" -> { line(5f, 6f, 5f, 4f, 19f, 4f, 19f, 6f); line(12f, 4f, 12f, 20f); line(9f, 20f, 15f, 20f) }
                "highlight" -> { line(14.5f, 4.5f, 19.5f, 9.5f, 11f, 18f, 6f, 18f, 6f, 13f, 14.5f, 4.5f); line(4f, 21f, 20f, 21f) }
                "ink" -> drawPath(Path().apply {
                    moveTo(3f, 17f); cubicTo(6f, 11f, 8f, 8f, 10f, 8f); cubicTo(13f, 8f, 9f, 17f, 12f, 17f)
                    cubicTo(14f, 17f, 15f, 13f, 17f, 13f); cubicTo(18.5f, 13f, 19f, 15f, 21f, 15f)
                }, color, style = s)
                "sign" -> { drawPath(Path().apply {
                    moveTo(3f, 18f); cubicTo(5f, 17f, 6f, 13f, 8f, 13f); cubicTo(10f, 13f, 9f, 17f, 11f, 17f)
                    cubicTo(13f, 17f, 14f, 11f, 16f, 11f); cubicTo(18f, 11f, 17f, 14f, 19f, 14f)
                }, color, style = s); line(3f, 21f, 21f, 21f) }
                "undo" -> { line(9f, 4f, 4f, 9f, 9f, 14f); drawPath(Path().apply { moveTo(4f, 9f); lineTo(14f, 9f); cubicTo(18f, 9f, 20f, 12f, 20f, 14.5f); cubicTo(20f, 17f, 18f, 20f, 14f, 20f); lineTo(10f, 20f) }, color, style = s) }
                "trash" -> { line(5f, 7f, 19f, 7f); line(10f, 7f, 10f, 5f, 14f, 5f, 14f, 7f); line(7f, 7f, 8f, 20f, 16f, 20f, 17f, 7f) }
                "plus" -> { line(12f, 5f, 12f, 19f); line(5f, 12f, 19f, 12f) }
                "x" -> { line(6.5f, 6.5f, 17.5f, 17.5f); line(17.5f, 6.5f, 6.5f, 17.5f) }
                "check" -> line(5f, 12.5f, 9.5f, 17f, 19f, 7.5f)
                "share" -> { line(12f, 15f, 12f, 4f); line(8f, 8f, 12f, 4f, 16f, 8f); line(5f, 12f, 5f, 20f, 19f, 20f, 19f, 12f) }
                "up" -> line(6f, 14f, 12f, 8f, 18f, 14f)
                "down" -> line(6f, 10f, 12f, 16f, 18f, 10f)
                "chevron" -> line(8f, 10f, 12f, 14f, 16f, 10f)
                "folder" -> drawPath(Path().apply {
                    moveTo(3f, 7f); lineTo(3f, 17f); quadraticTo(3f, 19f, 5f, 19f); lineTo(19f, 19f); quadraticTo(21f, 19f, 21f, 17f)
                    lineTo(21f, 9f); quadraticTo(21f, 7f, 19f, 7f); lineTo(11f, 7f); lineTo(9f, 5f); lineTo(5f, 5f); quadraticTo(3f, 5f, 3f, 7f); close()
                }, color, style = s)
            }
        }
    }
}
