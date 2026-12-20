package app.tvapps

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 26.0 (просьба владелицы 10.12.2026): значки любых программ в верхней строке, сколько нужно. Элемент строки с id "app:<пакет>";
 * значок программы яркий, когда она работает, и тусклый, когда нет; нажатие открывает выбор: открыть или запустить, кнопки самого
 * уведомления программы (например «Остановить»), остановить (нужен ADB или root), убрать значок.
 * «Работает»: у программы есть уведомление (служба на переднем плане) или её процесс есть в списке процессов (ADB или root);
 * если определить нельзя, значок остаётся ярким.
 */
internal object TopApps {
    const val PREFIX = "app:"
    fun isApp(id: String) = id.startsWith(PREFIX)
    fun pkg(id: String) = id.removePrefix(PREFIX)

    /** true работает, false нет; нет записи: неизвестно. */
    val run = mutableStateMapOf<String, Boolean>()
    /** Счётчик: растёт после каждого обновления состояния, чтобы строка перерисовалась. */
    val rev = mutableIntStateOf(0)
    /** Свой контекст для остановки и обновления: окно действий закрывается сразу, а работа должна дойти до конца. */
    val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main)
    private var lastMs = 0L
    private val bmps = HashMap<String, ImageBitmap>()

    fun icon(ctx: Context, pkg: String): ImageBitmap? =
        bmps[pkg] ?: runCatching { ctx.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull()?.also { bmps[pkg] = it }

    fun label(ctx: Context, pkg: String): String =
        runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)

    fun add(pkg: String) = HomeStore.updateTop { t ->
        val id = PREFIX + pkg
        if (t.status.any { it.id == id }) t else {
            val at = t.status.indexOfFirst { it.id == "date" }
            val n = HStatus(id, true, 0)
            t.copy(status = if (at >= 0) t.status.take(at) + n + t.status.drop(at) else t.status + n)
        }
    }

    fun remove(pkg: String) = HomeStore.updateTop { t ->
        val id = PREFIX + pkg
        t.copy(status = t.status.filter { it.id != id }, order = t.order.filter { it != id })
    }

    /** Имена пакетов запущенных процессов (через ADB или root); null, если список получить не удалось. */
    private suspend fun runningPackages(): Set<String>? {
        val out = runCatching { Adb.shell("ps -A -o NAME 2>/dev/null; ps 2>/dev/null", 10_000) }.getOrDefault("")
        val set = HashSet<String>()
        for (line in out.lineSequence()) {
            val tok = line.trim().split(Regex("\\s+")).lastOrNull().orEmpty()
            if (tok.isEmpty() || tok.startsWith("/") || tok.startsWith("[")) continue
            val base = tok.substringBefore(':')
            if (base.contains('.')) set += base
        }
        return set.takeIf { it.size >= 5 }
    }

    /** Обновляет состояние «работает» (не чаще раза в 8 секунд, если не [force]). */
    suspend fun refresh(ctx: Context, pkgs: List<String>, force: Boolean = false) {
        if (pkgs.isEmpty()) return
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastMs < 8000L) return
        lastMs = now
        val withNotif = NotifService.list(ctx, true).map { it.packageName }.toSet()
        val procs = if (Adb.isConnected) runningPackages() else null
        for (p in pkgs) {
            val v: Boolean? = when { p in withNotif -> true; procs != null -> p in procs; else -> null }
            if (v == null) run.remove(p) else run[p] = v
        }
        rev.intValue++
    }

    /** Кнопки уведомления без поля ввода: их можно нажать без текста. */
    fun usableActions(n: Notification): List<Notification.Action> =
        n.actions?.filter { it.actionIntent != null && it.remoteInputs.isNullOrEmpty() && !it.title.isNullOrBlank() }.orEmpty()

    fun launch(ctx: Context, pkg: String) {
        val label = runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
        Parental.guard(ctx, pkg, label) {
            val i = ctx.packageManager.getLaunchIntentForPackage(pkg)
            if (i == null || runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isFailure)
                Toast.makeText(ctx, ctx.getString(R.string.home_cant_open), Toast.LENGTH_SHORT).show()
        }
    }
}

/** Значок программы в строке: яркий, если работает, тусклый, если нет. */
@Composable
internal fun AppBarIcon(bmp: ImageBitmap, on: Boolean, size: Dp, pad: Dp) {
    Box(Modifier.padding(pad)) {
        Image(bmp, null, Modifier.size(size).alpha(if (on) 1f else 0.4f))
    }
}

/** Окно по нажатию на значок программы: открыть или запустить, кнопки её уведомления, остановить, убрать значок. */
@Composable
internal fun AppActionDialog(pkg: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val label = remember(pkg) { TopApps.label(ctx, pkg) }
    var acts by remember { mutableStateOf(emptyList<Notification.Action>()) }
    LaunchedEffect(pkg) {
        TopApps.refresh(ctx, listOf(pkg), force = true)
        while (true) {
            acts = NotifService.list(ctx, true).filter { it.packageName == pkg }.flatMap { TopApps.usableActions(it.notification) }
            delay(1000)
        }
    }
    val st = TopApps.run[pkg]
    val stopLabel = stringResource(R.string.stop)
    val ownStop = acts.any { it.title.toString().equals(stopLabel, true) }
    val noAdb = stringResource(R.string.app_stop_need_adb)
    val opts = buildList {
        add(Opt(stringResource(if (st == true) R.string.st_app_open else R.string.st_app_start), "", onClick = { TopApps.launch(ctx, pkg); onClose() }))
        acts.forEach { a -> add(Opt(a.title.toString(), "", onClick = { runCatching { a.actionIntent.send() }; TopApps.scope.launch { delay(800); TopApps.refresh(ctx, listOf(pkg), force = true) }; onClose() })) }
        if (st != false && !ownStop) add(Opt(stopLabel, "", danger = true, onClick = {
            TopApps.scope.launch {
                if (!Adb.isConnected) Toast.makeText(ctx, noAdb, Toast.LENGTH_LONG).show()
                else { Actions.forceStop(pkg); delay(600); TopApps.refresh(ctx, listOf(pkg), force = true) }
            }
            onClose()
        }))
        add(Opt(stringResource(R.string.st_app_remove), "", onClick = { TopApps.remove(pkg); onClose() }))
    }
    ListDialog(label, opts, onClose)
}
