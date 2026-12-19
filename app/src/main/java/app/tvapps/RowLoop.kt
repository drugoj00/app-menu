package app.tvapps

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.launch

/** 28.0: переход по кругу в строке «Дома» (настройка «Строка по кругу», по умолчанию выключена: без неё модификаторы пустые). */
internal class RowLoop(val row: Modifier, val item: (Int) -> Modifier)

@Composable
internal fun rememberRowLoop(state: LazyListState, count: Int, enabled: Boolean = true): RowLoop {
    if (!Cfg.rowLoop || !enabled || count < 2) return RowLoop(Modifier) { Modifier }
    val scope = rememberCoroutineScope()
    val reqs = remember(count) { List(count) { FocusRequester() } }
    val cur = remember { intArrayOf(-1) }
    val row = Modifier.onPreviewKeyEvent { e ->
        // только одиночное нажатие: при удержании стрелки строка останавливается на краю, как раньше
        if (e.type != KeyEventType.KeyDown || e.nativeKeyEvent.repeatCount > 0) return@onPreviewKeyEvent false
        val to = when {
            e.key == Key.DirectionRight && cur[0] == count - 1 -> 0
            e.key == Key.DirectionLeft && cur[0] == 0 -> count - 1
            else -> return@onPreviewKeyEvent false
        }
        scope.launch {
            runCatching { state.scrollToItem(to) }
            androidx.compose.runtime.withFrameNanos { }
            androidx.compose.runtime.withFrameNanos { }
            runCatching { reqs[to].requestFocus() }
        }
        true
    }
    return RowLoop(row) { i -> Modifier.focusRequester(reqs.getOrElse(i) { FocusRequester.Default }).onFocusChanged { if (it.hasFocus) cur[0] = i } }
}
