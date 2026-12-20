package app.tvapps

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 29.0 (просьба Sergenty, слово владельца «добавить в 29.0»): красное число уведомлений у значка программы, в «Меню» и на «Доме».
 * Число берётся из [NotifService.countOf] (тот же фильтр, что у колокольчика; выключатель «Числа уведомлений на значках»).
 * 100 и больше: «99+».
 */
object NumBadge {
    val red = 0xFFE53935.toInt()
    /** Палитры настройки «Вид числа»: фон таблетки, цвет цифры, обводка (индексы лежат в Cfg.numBg, numFg, numRing). */
    val bgColors = intArrayOf(0xFFE53935.toInt(), 0xFFFB8C00.toInt(), 0xFFFDD835.toInt(), 0xFF43A047.toInt(), 0xFF1E88E5.toInt(), 0xFF8E24AA.toInt(), 0xFF212121.toInt(), 0xFFFFFFFF.toInt())
    val fgColors = intArrayOf(0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFFFFEB3B.toInt(), 0xFFE53935.toInt())
    fun text(n: Int) = if (n > 99) "99+" else n.toString()
    /** Множитель размера: меньше, обычный, больше. */
    fun scale() = when (Cfg.numSize) { 0 -> 0.8f; 2 -> 1.3f; else -> 1f }
    /** Радиус скругления для высоты [h]: кружок (полукруг по бокам) или квадрат с небольшим скруглением. */
    fun radius(h: Float) = if (Cfg.numShape == 1) h * 0.22f else h / 2f
    /** Цвет обводки или 0, если обводки нет. */
    fun ringColor() = when (Cfg.numRing) { 1 -> 0; 2 -> 0xFF000000.toInt(); else -> 0xFFFFFFFF.toInt() }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = red }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFFFFFFFF.toInt() }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
    private val rect = RectF()

    /** Ширина таблетки для числа [n] при высоте [h0] (до масштаба настройки считается внутри). */
    fun widthOf(h0: Float, n: Int): Float {
        val h = h0 * scale()
        txt.textSize = h * 0.64f
        return if (Cfg.numShape == 1) maxOf(h, txt.measureText(text(n)) + h * 0.45f) else maxOf(h, txt.measureText(text(n)) + h * 0.55f)
    }
    fun heightOf(h0: Float) = h0 * scale()

    /** Рисует таблетку так, что её правая граница = [right], верхняя = [top]; высота [h] px. */
    fun draw(c: Canvas, right: Float, top: Float, h0: Float, n: Int) {
        val h = h0 * scale()
        val s = text(n)
        txt.textSize = h * 0.64f
        txt.color = fgColors[Cfg.numFg]
        fill.color = bgColors[Cfg.numBg]
        val w = if (Cfg.numShape == 1) maxOf(h, txt.measureText(s) + h * 0.45f) else maxOf(h, txt.measureText(s) + h * 0.55f)
        val r = radius(h)
        rect.set(right - w, top, right, top + h)
        c.drawRoundRect(rect, r, r, fill)
        val rc = ringColor()
        if (rc != 0) {
            ring.color = rc
            ring.strokeWidth = maxOf(1f, h * 0.09f)
            val k = ring.strokeWidth / 2f
            rect.set(right - w + k, top + k, right - k, top + h - k)
            c.drawRoundRect(rect, maxOf(0f, r - k), maxOf(0f, r - k), ring)
        }
        val fm = txt.fontMetrics
        c.drawText(s, right - w / 2f, top + h / 2f - (fm.ascent + fm.descent) / 2f, txt)
    }
}

/** То же число для «Дома» (Compose). [h]: высота таблетки; число читается из наблюдаемого состояния, поэтому меняется сразу. */
@Composable
fun NumBadgeView(pkg: String?, h0: Dp, modifier: Modifier = Modifier) {
    if (pkg == null) return
    val n = if (Cfg.numBadges) (NotifService.counts.value[pkg] ?: 0) else 0
    if (n <= 0) return
    val h = h0 * NumBadge.scale()
    val shape = RoundedCornerShape(if (Cfg.numShape == 1) h * 0.22f else h / 2)
    val rc = NumBadge.ringColor()
    var m = modifier.defaultMinSize(minWidth = h, minHeight = h).background(Color(NumBadge.bgColors[Cfg.numBg]), shape)
    if (rc != 0) m = m.border((h.value * 0.09f).coerceAtLeast(1f).dp, Color(rc), shape)
    Box(m.padding(horizontal = h * 0.25f), contentAlignment = Alignment.Center) {
        Text(NumBadge.text(n), color = Color(NumBadge.fgColors[Cfg.numFg]), fontSize = (h.value * 0.62f).sp, lineHeight = (h.value * 0.62f).sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, textAlign = TextAlign.Center)
    }
}
