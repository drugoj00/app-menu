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
    fun text(n: Int) = if (n > 99) "99+" else n.toString()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = red }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFFFFFFFF.toInt() }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
    private val rect = RectF()

    /** Рисует таблетку так, что её правая граница = [right], верхняя = [top]; высота [h] px. */
    fun draw(c: Canvas, right: Float, top: Float, h: Float, n: Int) {
        val s = text(n)
        txt.textSize = h * 0.64f
        val w = maxOf(h, txt.measureText(s) + h * 0.55f)
        rect.set(right - w, top, right, top + h)
        c.drawRoundRect(rect, h / 2f, h / 2f, fill)
        ring.strokeWidth = maxOf(1f, h * 0.09f)
        val k = ring.strokeWidth / 2f
        rect.set(right - w + k, top + k, right - k, top + h - k)
        c.drawRoundRect(rect, h / 2f - k, h / 2f - k, ring)
        val fm = txt.fontMetrics
        c.drawText(s, right - w / 2f, top + h / 2f - (fm.ascent + fm.descent) / 2f, txt)
    }
}

/** То же число для «Дома» (Compose). [h]: высота таблетки; число читается из наблюдаемого состояния, поэтому меняется сразу. */
@Composable
fun NumBadgeView(pkg: String?, h: Dp, modifier: Modifier = Modifier) {
    if (pkg == null) return
    val n = if (Cfg.numBadges) (NotifService.counts.value[pkg] ?: 0) else 0
    if (n <= 0) return
    Box(
        modifier.defaultMinSize(minWidth = h, minHeight = h).background(Color(NumBadge.red), RoundedCornerShape(h / 2))
            .border((h.value * 0.09f).coerceAtLeast(1f).dp, Color.White, RoundedCornerShape(h / 2)).padding(horizontal = h * 0.25f),
        contentAlignment = Alignment.Center,
    ) {
        Text(NumBadge.text(n), color = Color.White, fontSize = (h.value * 0.62f).sp, lineHeight = (h.value * 0.62f).sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, textAlign = TextAlign.Center)
    }
}
