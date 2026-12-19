package app.tvapps

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.runBlocking
import java.util.Calendar
import java.util.Locale

/**
 * 28.0: «Выключение по таймеру и по расписанию» (идея из ATV Launcher). Через заданное время или каждый день в ЧЧ:ММ устройство засыпает
 * (как кнопка питания на пульте) или выключается. Нужен root или ADB: обычной программе система этого не даёт.
 */
object SleepTimer {
    private const val ACT = "app.tvapps.SLEEP_TIMER"
    private const val ACT_DAILY = "app.tvapps.SLEEP_DAILY"
    val rev = mutableIntStateOf(0)
    /** Открыто окно таймера (из «Быстрых действий» и настроек). */
    val open = mutableStateOf(false)

    private fun sp(c: Context) = c.applicationContext.getSharedPreferences("tvapps", Context.MODE_PRIVATE)
    /** Когда сработает разовый таймер (мс), 0 - не задан. */
    fun at(c: Context): Long = sp(c).getLong("sleep_at", 0L).takeIf { it > System.currentTimeMillis() } ?: 0L
    /** Ежедневное время «ЧЧ:ММ» или пусто. */
    fun daily(c: Context): String = sp(c).getString("sleep_daily", "").orEmpty()
    /** 0 - сон, 1 - выключение. */
    fun kind(c: Context): Int = sp(c).getInt("sleep_kind", 0)
    fun setKind(c: Context, v: Int) { sp(c).edit().putInt("sleep_kind", v).apply(); rev.intValue++ }

    private fun pi(c: Context, action: String) = PendingIntent.getBroadcast(c.applicationContext, if (action == ACT) 7101 else 7102,
        Intent(c.applicationContext, SleepReceiver::class.java).setAction(action), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun schedule(c: Context, time: Long, action: String) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        try { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pi(c, action)) }
        catch (e: SecurityException) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pi(c, action)) }
    }
    private fun unschedule(c: Context, action: String) = runCatching { (c.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pi(c, action)) }

    fun setMinutes(c: Context, min: Int) {
        if (min <= 0) { sp(c).edit().remove("sleep_at").apply(); unschedule(c, ACT) }
        else { val t = System.currentTimeMillis() + min * 60_000L; sp(c).edit().putLong("sleep_at", t).apply(); schedule(c, t, ACT) }
        rev.intValue++
    }

    /** «23:30», «2330», «23.30»; пусто - убрать расписание. Возвращает false, если это не время. */
    fun setDaily(c: Context, text: String): Boolean {
        val s = text.trim()
        if (s.isEmpty()) { sp(c).edit().remove("sleep_daily").apply(); unschedule(c, ACT_DAILY); rev.intValue++; return true }
        val (h, m) = parseTime(s) ?: return false
        sp(c).edit().putString("sleep_daily", String.format(Locale.US, "%02d:%02d", h, m)).apply()
        schedule(c, nextDaily(h, m, System.currentTimeMillis()), ACT_DAILY); rev.intValue++
        return true
    }

    fun parseTime(s: String): Pair<Int, Int>? {
        val m = Regex("""^\s*(\d{1,2})\s*[:. \-]?\s*(\d{2})\s*$""").find(s) ?: return null
        val h = m.groupValues[1].toInt(); val mm = m.groupValues[2].toInt()
        return if (h in 0..23 && mm in 0..59) h to mm else null
    }

    fun nextDaily(h: Int, m: Int, now: Long): Long {
        val c = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        if (c.timeInMillis <= now + 1000) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }

    /** После перезагрузки система забывает будильники: ставим заново. */
    fun restore(c: Context) {
        val t = at(c); if (t > 0) schedule(c, t, ACT)
        parseTime(daily(c))?.let { (h, m) -> schedule(c, nextDaily(h, m, System.currentTimeMillis()), ACT_DAILY) }
    }

    internal fun fire(c: Context, action: String) {
        if (action == ACT) sp(c).edit().remove("sleep_at").apply()
        else parseTime(daily(c))?.let { (h, m) -> schedule(c, nextDaily(h, m, System.currentTimeMillis() + 60_000L), ACT_DAILY) }
        val cmd = if (kind(c) == 1) "reboot -p" else "input keyevent 223"
        runBlocking {
            runCatching {
                if (!Adb.isConnected && Cfg.useRoot) Adb.tryRoot()
                if (!Adb.isConnected) Adb.connectLocal(5555)
                Adb.shell(cmd)
            }
        }
        rev.intValue++
    }
}

class SleepReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val action = intent.action ?: return
        val done = goAsync()
        Thread {
            runCatching { Adb.init(app); SleepTimer.fire(app, action) }
            done.finish()
        }.start()
    }
}

/** Окно таймера: что делать, через сколько, расписание. */
@Composable
fun SleepTimerDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    SleepTimer.rev.intValue
    var askTime by remember { mutableStateOf(false) }
    if (askTime) {
        TextDialog(stringResource(R.string.sleep_daily), SleepTimer.daily(ctx), stringResource(R.string.sleep_daily_h), { v ->
            if (SleepTimer.setDaily(ctx, v)) askTime = false
            else android.widget.Toast.makeText(ctx, ctx.getString(R.string.sleep_bad_time), android.widget.Toast.LENGTH_SHORT).show()
        }, { askTime = false })
        return
    }
    val at = SleepTimer.at(ctx)
    val left = if (at > 0) ((at - System.currentTimeMillis() + 59_000L) / 60_000L).toInt() else 0
    val opts = ArrayList<Opt>()
    opts.add(Opt(stringResource(R.string.sleep_kind), choices = ChoiceSpec(listOf(stringResource(R.string.sleep_kind_sleep), stringResource(R.string.sleep_kind_off)), SleepTimer.kind(ctx)) { SleepTimer.setKind(ctx, it) }))
    listOf(15, 30, 45, 60, 90, 120).forEach { m -> opts.add(Opt(stringResource(R.string.sleep_in, m), onClick = { SleepTimer.setMinutes(ctx, m); android.widget.Toast.makeText(ctx, ctx.getString(R.string.sleep_set, m), android.widget.Toast.LENGTH_SHORT).show(); onClose() })) }
    if (at > 0) opts.add(Opt(stringResource(R.string.sleep_cancel), stringResource(R.string.sleep_left, left), onClick = { SleepTimer.setMinutes(ctx, 0) }))
    opts.add(Opt(stringResource(R.string.sleep_daily), SleepTimer.daily(ctx).ifEmpty { stringResource(R.string.sleep_none) }, onClick = { askTime = true }))
    ListDialog(stringResource(R.string.qa_a_sleep), opts, onClose, hint = stringResource(R.string.sleep_hint))
}
