package app.tvapps

import android.content.Context
import android.view.KeyEvent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.delay
import java.security.MessageDigest
import java.util.Calendar

/**
 * Родительский контроль (20.12.2026, по образцу Projectivy Launcher, но шире): PIN-код, закрытые приложения, свободное время без PIN
 * и защита настроек. Закрытое приложение открывается только после PIN; после верного PIN запуски свободны [unlockMin] минут.
 * В свободное время (например 16:00-19:00) закрытые приложения открываются без PIN. PIN хранится только как хэш с солью.
 * Забытый PIN: «Данные» этого приложения в настройках Android сбрасывают всё (в том числе PIN).
 * По умолчанию выключен.
 */
object Parental {
    private const val SP = "tvapps"
    val rev = mutableIntStateOf(0)
    private fun sp(c: Context) = c.applicationContext.getSharedPreferences(SP, Context.MODE_PRIVATE)

    fun on(c: Context) = sp(c).getBoolean("par_on", false) && hasPin(c)
    fun setOn(c: Context, v: Boolean) { sp(c).edit().putBoolean("par_on", v).apply(); rev.intValue++ }
    fun hasPin(c: Context) = !sp(c).getString("par_hash", "").isNullOrEmpty()

    private fun hash(salt: String, pin: String): String =
        MessageDigest.getInstance("SHA-256").digest((salt + ":" + pin).toByteArray()).joinToString("") { "%02x".format(it) }

    fun setPin(c: Context, pin: String) {
        val salt = java.util.UUID.randomUUID().toString()
        sp(c).edit().putString("par_salt", salt).putString("par_hash", hash(salt, pin)).apply(); rev.intValue++
    }

    private var wrong = 0
    private var blockedUntil = 0L
    /** Секунд до конца паузы после серии ошибок (0: можно вводить). */
    fun blockedSec(): Int = ((blockedUntil - System.currentTimeMillis() + 999) / 1000).toInt().coerceAtLeast(0)

    /** Проверка PIN: после 5 ошибок подряд ввод закрывается на 30 секунд. Верный PIN открывает запуски на [unlockMin] минут. */
    fun verify(c: Context, pin: String): Boolean {
        if (blockedSec() > 0) return false
        val salt = sp(c).getString("par_salt", "") ?: ""
        val ok = hash(salt, pin) == sp(c).getString("par_hash", "")
        if (ok) { wrong = 0; unlockedUntil = System.currentTimeMillis() + unlockMin(c) * 60_000L }
        else if (++wrong >= 5) { wrong = 0; blockedUntil = System.currentTimeMillis() + 30_000L }
        return ok
    }

    @Volatile private var unlockedUntil = 0L
    fun lockNow() { unlockedUntil = 0L }
    fun unlockMin(c: Context) = sp(c).getInt("par_unlock", 10)
    fun setUnlockMin(c: Context, v: Int) { sp(c).edit().putInt("par_unlock", v.coerceIn(0, 120)).apply(); rev.intValue++ }

    fun locked(c: Context): List<String> = (sp(c).getString("par_list", "") ?: "").split(',').filter { it.isNotBlank() }
    fun setLocked(c: Context, l: List<String>) { sp(c).edit().putString("par_list", l.joinToString(",")).apply(); rev.intValue++ }

    fun freeOn(c: Context) = sp(c).getBoolean("par_free_on", false)
    fun setFreeOn(c: Context, v: Boolean) { sp(c).edit().putBoolean("par_free_on", v).apply(); rev.intValue++ }
    fun freeFrom(c: Context) = sp(c).getInt("par_free_from", 16)
    fun freeTo(c: Context) = sp(c).getInt("par_free_to", 19)
    fun setFreeFrom(c: Context, v: Int) { sp(c).edit().putInt("par_free_from", v.coerceIn(0, 23)).apply(); rev.intValue++ }
    fun setFreeTo(c: Context, v: Int) { sp(c).edit().putInt("par_free_to", v.coerceIn(0, 23)).apply(); rev.intValue++ }
    /** Сейчас свободное время? Окно «с 22 до 7» тоже работает (через полночь). */
    fun inFree(c: Context): Boolean {
        if (!freeOn(c)) return false
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val a = freeFrom(c); val b = freeTo(c)
        return if (a == b) true else if (a < b) h in a until b else (h >= a || h < b)
    }

    fun protectSettings(c: Context) = sp(c).getBoolean("par_settings", false)
    fun setProtectSettings(c: Context, v: Boolean) { sp(c).edit().putBoolean("par_settings", v).apply(); rev.intValue++ }

    private fun open(c: Context) = System.currentTimeMillis() < unlockedUntil || inFree(c)
    fun needsPin(c: Context, pkg: String): Boolean = on(c) && pkg in locked(c) && !open(c)
    /** Можно менять сам родительский контроль: он выключен или PIN недавно введён (свободное время сюда не относится). */
    fun adminOk(c: Context): Boolean = !on(c) || System.currentTimeMillis() < unlockedUntil
    fun settingsLocked(c: Context): Boolean = on(c) && protectSettings(c) && System.currentTimeMillis() >= unlockedUntil

    class Pending(val title: String, val go: () -> Unit)
    var pending by mutableStateOf<Pending?>(null)

    /** Общий вход для запуска приложения: свободно - сразу [go], закрыто - окно PIN, после верного PIN выполнится [go]. */
    fun guard(c: Context, pkg: String, label: String, go: () -> Unit) {
        if (needsPin(c, pkg)) pending = Pending(label, go) else go()
    }
}

/** Окно ввода PIN (цифры кнопками и с клавиатуры/пульта); [onDone] получает введённые цифры (от 4 до 8). */
@Composable
internal fun PinDialog(title: String, error: String, onDone: (String) -> Unit, onCancel: () -> Unit) {
    val t = LocalBaseTh.current ?: LocalTh.current
    var pin by remember { mutableStateOf("") }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var wait by remember { mutableIntStateOf(Parental.blockedSec()) }
    LaunchedEffect(wait) { if (wait > 0) { delay(1000); wait = Parental.blockedSec() } }
    fun add(d: String) { if (pin.length < 8) pin += d }
    fun submit() { if (pin.length >= 4 && wait == 0) { val p = pin; pin = ""; onDone(p); wait = Parental.blockedSec() } }
    MotionDialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        MouseDragInDialog()
        FixedFont { androidx.compose.runtime.CompositionLocalProvider(LocalTh provides t) {
            Column(
                Modifier.then(dlgWidth(280.dp, 340.dp))
                    .onPreviewKeyEvent { ev ->
                        val n = ev.nativeKeyEvent
                        if (n.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                        val k = n.keyCode
                        when {
                            k in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> { add((k - KeyEvent.KEYCODE_0).toString()); true }
                            k in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> { add((k - KeyEvent.KEYCODE_NUMPAD_0).toString()); true }
                            k == KeyEvent.KEYCODE_DEL -> { pin = pin.dropLast(1); true }
                            else -> false
                        }
                    }
                    .clip(RoundedCornerShape(20.dp)).background(t.bg).border(1.dp, t.border, RoundedCornerShape(20.dp)).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(title, color = t.text, style = Typo.iconLabel(), maxLines = 2)
                Text(if (pin.isEmpty()) "- - - -" else "●".repeat(pin.length), color = t.accent, fontSize = btnSp(26), fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 4.dp))
                val msg = if (wait > 0) stringResource(R.string.par_wait, wait) else error
                Text(msg, color = t.sub, fontSize = btnSp(13), minLines = 1)
                val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("⌫", "0", "OK"))
                rows.forEach { r ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        r.forEach { k ->
                            Chip(k, k == "OK", Modifier.weight(1f).then(if (k == "5") Modifier.focusRequester(first) else Modifier)) {
                                when (k) { "⌫" -> pin = pin.dropLast(1); "OK" -> submit(); else -> add(k) }
                            }
                        }
                    }
                }
                Chip(stringResource(R.string.cancel), false, Modifier.fillMaxWidth()) { onCancel() }
            }
        } }
    }
}

/** Задание нового PIN: два ввода подряд. */
@Composable
internal fun SetPinDialog(onClose: (Boolean) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var firstPin by remember { mutableStateOf<String?>(null) }
    var err by remember { mutableStateOf("") }
    val mismatch = stringResource(R.string.par_mismatch)
    PinDialog(
        stringResource(if (firstPin == null) R.string.par_new_pin else R.string.par_repeat_pin), err,
        onDone = { p ->
            val f = firstPin
            if (f == null) { firstPin = p; err = "" }
            else if (f == p) { Parental.setPin(ctx, p); Parental.setOn(ctx, true); onClose(true) }
            else { firstPin = null; err = mismatch }
        },
        onCancel = { onClose(false) },
    )
}

/** Показывается поверх экрана, когда запуск закрытого приложения ждёт PIN. Ставится на «Меню» и на «Дом». */
@Composable
internal fun ParentalHost() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val p = Parental.pending ?: return
    var err by remember(p) { mutableStateOf("") }
    val bad = stringResource(R.string.par_wrong)
    PinDialog(p.title, err,
        onDone = { pin -> if (Parental.verify(ctx, pin)) { Parental.pending = null; p.go() } else err = bad },
        onCancel = { Parental.pending = null })
}
