package app.tvapps

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.TrafficStats
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar

// ------------------------------------------------------------------ 28.0: замок настроек «Дома»

object HomeLock {
    /** 0 нет, 1 по коду, 2 изменения запрещены. */
    var mode: Int
        get() = HomeStore.pref("home_lock")?.toIntOrNull() ?: 0
        set(v) = HomeStore.putPref("home_lock", v.toString())
    var code: String
        get() = HomeStore.pref("home_lock_code").orEmpty()
        set(v) = HomeStore.putPref("home_lock_code", v)

    /** После верного кода изменения открыты на пять минут. */
    @Volatile private var openUntil = 0L
    fun unlock() { openUntil = android.os.SystemClock.elapsedRealtime() + 5 * 60_000L }

    val locked: Boolean get() = mode != 0 && android.os.SystemClock.elapsedRealtime() >= openUntil

    /** Окна, которые меняют «Дом» (открытие папки и действия с программой его не меняют). */
    fun guards(d: Dlg?): Boolean = d != null && d !is Dlg.OpenFolder && d !is Dlg.AppActions
}

/** Вместо окна изменения при закрытом замке: ввод кода или сообщение о запрете. */
@Composable
internal fun HomeLockGate(onOpen: () -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    if (HomeLock.mode == 2 || HomeLock.code.isEmpty()) {
        ListDialog(stringResource(R.string.lock_title), listOf(Opt(stringResource(R.string.close)) { onClose() }), onClose, stringResource(R.string.lock_forbid_hint))
    } else {
        TextDialog(stringResource(R.string.lock_enter), "", "", { v ->
            if (v.trim() == HomeLock.code) { HomeLock.unlock(); onOpen() }
            else { Toast.makeText(ctx, ctx.getString(R.string.lock_wrong), Toast.LENGTH_SHORT).show(); onClose() }
        }, onClose, secret = true)
    }
}

/** Выбор замка в настройках программы. Снять или поменять замок с кодом можно только зная код. */
@Composable
internal fun HomeLockDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    var step by remember { mutableStateOf(if (HomeLock.mode == 1 && HomeLock.code.isNotEmpty()) "check" else "main") }
    var rev by remember { mutableStateOf(0) }
    when (step) {
        "check" -> TextDialog(stringResource(R.string.lock_enter), "", "", { v ->
            if (v.trim() == HomeLock.code) step = "main" else { Toast.makeText(ctx, ctx.getString(R.string.lock_wrong), Toast.LENGTH_SHORT).show(); onClose() }
        }, onClose, secret = true)
        "code" -> TextDialog(stringResource(R.string.lock_new), "", stringResource(R.string.lock_new_hint), { v ->
            if (v.isNotBlank()) { HomeLock.code = v.trim(); HomeLock.mode = 1 }
            onClose()
        }, { step = "main" }, secret = true)
        else -> {
            val m = if (rev >= 0) HomeLock.mode else 0
            ListDialog(
                stringResource(R.string.lock_title),
                listOf(
                    Opt(stringResource(R.string.lock_off), if (m == 0) "✓" else "") { HomeLock.mode = 0; rev++ },
                    Opt(stringResource(R.string.lock_code), if (m == 1) "✓" else "") { step = "code" },
                    Opt(stringResource(R.string.lock_forbid), if (m == 2) "✓" else "") { HomeLock.mode = 2; rev++ },
                ),
                onClose, stringResource(R.string.lock_hint),
            )
        }
    }
}

// ------------------------------------------------------------------ 28.0: что играет сейчас

internal class Playing(val pkg: String, val title: String, val artist: String, val art: Bitmap?, val playing: Boolean, val control: MediaController)

internal object Media {
    fun allowed(ctx: Context): Boolean = NotifService.enabledInSettings(ctx)

    fun art(m: MediaMetadata?): Bitmap? = m?.let {
        it.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: it.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: it.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
    }
    fun title(m: MediaMetadata?): String = (m?.getText(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: m?.getText(MediaMetadata.METADATA_KEY_TITLE))?.toString().orEmpty()

    fun now(ctx: Context): Playing? = runCatching {
        val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        val all = msm.getActiveSessions(NotifService.component(ctx))
        val c = all.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: all.firstOrNull { title(it.metadata).isNotEmpty() } ?: return null
        val m = c.metadata
        Playing(c.packageName, title(m), m?.getText(MediaMetadata.METADATA_KEY_ARTIST)?.toString().orEmpty(), art(m), c.playbackState?.state == PlaybackState.STATE_PLAYING, c)
    }.getOrNull()

    fun toggle(p: Playing) = runCatching { if (p.playing) p.control.transportControls.pause() else p.control.transportControls.play() }

    /** Выдаёт доступ к уведомлениям (без него система не показывает, что играет): сама через ADB, иначе открывает настройки. */
    fun grant(ctx: Context) {
        kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch {
            if (Adb.isConnected) withContext(Dispatchers.IO) { runCatching { Adb.shell("cmd notification allow_listener " + NotifService.component(ctx).flattenToString(), 8000) } }
            if (!allowed(ctx)) runCatching { ctx.startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure { Toast.makeText(ctx, ctx.getString(R.string.no_settings_page), Toast.LENGTH_SHORT).show() }
        }
    }

    /** ОК на виджете: пауза и продолжение; без доступа выдаёт его; тишина - ничего. */
    fun click(ctx: Context) {
        if (!allowed(ctx)) grant(ctx) else now(ctx)?.let { toggle(it) }
    }
}

@Composable
internal fun PlayingBody(refreshTick: Int) {
    val t = LocalTh.current
    val ctx = LocalContext.current
    val p by produceState<Playing?>(null, refreshTick) { while (true) { value = withContext(Dispatchers.IO) { Media.now(ctx) }; delay(1500) } }
    val cur = p
    BoxWithConstraints(Modifier.fillMaxSize().padding(10.dp), contentAlignment = Alignment.Center) {
        val h = maxHeight
        if (cur == null) {
            Text(stringResource(if (Media.allowed(ctx)) R.string.np_nothing else R.string.np_access), color = t.sub, fontSize = 13.sp, textAlign = TextAlign.Center)
        } else Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val art = remember(cur.title, cur.pkg, cur.art != null) {
                cur.art?.asImageBitmap() ?: runCatching { ctx.packageManager.getApplicationIcon(cur.pkg).toBitmap(192, 192).asImageBitmap() }.getOrNull()
            }
            art?.let { Image(it, null, Modifier.size(h.coerceAtMost(120.dp)).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(cur.title, color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (cur.artist.isNotEmpty()) Text(cur.artist, color = t.sub, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlayButton(0) { runCatching { cur.control.transportControls.skipToPrevious() } }
                    PlayButton(if (cur.playing) 2 else 1) { Media.toggle(cur) }
                    PlayButton(3) { runCatching { cur.control.transportControls.skipToNext() } }
                }
            }
        }
    }
}

/** Кнопка проигрывателя для пальца и мыши (пультом: ОК на самом виджете). kind: 0 назад, 1 пуск, 2 пауза, 3 вперёд. */
@Composable
private fun PlayButton(kind: Int, onClick: () -> Unit) {
    val t = LocalTh.current
    Box(Modifier.size(34.dp).clip(CircleShape).background(t.border.copy(alpha = 0.35f)).clickable { onClick() }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(14.dp)) {
            val w = size.width
            val h = size.height
            fun tri(x0: Float, x1: Float) = androidx.compose.ui.graphics.Path().apply { moveTo(x0, 0f); lineTo(x1, h / 2); lineTo(x0, h); close() }
            fun bar(x: Float) = drawRect(t.text, androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Size(w * 0.22f, h))
            when (kind) {
                1 -> drawPath(tri(w * 0.12f, w), t.text)
                2 -> { bar(w * 0.16f); bar(w * 0.62f) }
                0 -> { bar(0f); drawPath(tri(w, w * 0.2f), t.text) }
                else -> { drawPath(tri(0f, w * 0.8f), t.text); bar(w * 0.78f) }
            }
        }
    }
}

/** 28.0: запоминает, что играло в программах, в «Что смотрел» (по желанию; нужен доступ к уведомлениям). */
internal object WatchRecorder {
    val on: Boolean get() = HomeStore.pref("watch_apps") == "1"
    fun set(v: Boolean) = HomeStore.putPref("watch_apps", if (v) "1" else "0")

    private val watched = HashMap<String, Pair<MediaController, MediaController.Callback>>()
    private var listener: MediaSessionManager.OnActiveSessionsChangedListener? = null

    fun start(ctx: Context) {
        if (listener != null) return
        runCatching {
            val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val l = MediaSessionManager.OnActiveSessionsChangedListener { list -> attach(ctx, list.orEmpty()) }
            msm.addOnActiveSessionsChangedListener(l, NotifService.component(ctx))
            listener = l
            attach(ctx, msm.getActiveSessions(NotifService.component(ctx)))
        }
    }

    fun stop(ctx: Context) {
        val l = listener ?: return
        runCatching { (ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager).removeOnActiveSessionsChangedListener(l) }
        watched.values.forEach { (c, cb) -> runCatching { c.unregisterCallback(cb) } }
        watched.clear()
        listener = null
    }

    private fun attach(ctx: Context, list: List<MediaController>) {
        val now = list.associateBy { it.packageName }
        watched.keys.toList().filter { it !in now }.forEach { k -> watched.remove(k)?.let { (c, cb) -> runCatching { c.unregisterCallback(cb) } } }
        for ((pkg, c) in now) {
            if (pkg == ctx.packageName || pkg in watched) continue
            val cb = object : MediaController.Callback() {
                override fun onMetadataChanged(metadata: MediaMetadata?) = note(ctx, c)
                override fun onPlaybackStateChanged(state: PlaybackState?) = note(ctx, c)
            }
            c.registerCallback(cb)
            watched[pkg] = c to cb
            note(ctx, c)
        }
    }

    private var lastKey = ""
    private fun note(ctx: Context, c: MediaController) {
        if (!on || c.playbackState?.state != PlaybackState.STATE_PLAYING) return
        val m = c.metadata
        val title = Media.title(m)
        val key = c.packageName + "|" + title
        if (title.isEmpty() || key == lastKey) return
        lastKey = key
        runCatching {
            val pm = ctx.packageManager
            val launch = pm.getLeanbackLaunchIntentForPackage(c.packageName) ?: pm.getLaunchIntentForPackage(c.packageName) ?: return
            val uri = launch.putExtra("am_title", title).toUri(Intent.URI_INTENT_SCHEME)
            val art = Media.art(m)
            val poster = if (art != null) {
                val f = File(File(ctx.filesDir, "seen_art").apply { mkdirs() }, Integer.toHexString(key.hashCode()) + ".jpg")
                val k = 480f / art.width.coerceAtLeast(1)
                val small = if (k < 1f) Bitmap.createScaledBitmap(art, 480, (art.height * k).toInt().coerceAtLeast(1), true) else art
                f.outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                // старые картинки не копятся
                f.parentFile?.listFiles()?.sortedByDescending { it.lastModified() }?.drop(60)?.forEach { it.delete() }
                Uri.fromFile(f).toString()
            } else m?.getString(MediaMetadata.METADATA_KEY_ART_URI)?.takeIf { it.startsWith("http") }
            CardStore.record(ctx, title, poster, c.packageName, uri)
        }
    }
}

// ------------------------------------------------------------------ 28.0: календарь, система, QR

@Composable
internal fun CalendarBody() {
    val t = LocalTh.current
    val now = rememberNow()
    val loc = AppLoc.locale()
    val cal = Calendar.getInstance(loc).apply { timeInMillis = now }
    val today = cal.get(Calendar.DAY_OF_MONTH)
    val days = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val first = cal.firstDayOfWeek
    cal.set(Calendar.DAY_OF_MONTH, 1)
    val lead = (cal.get(Calendar.DAY_OF_WEEK) - first + 7) % 7
    val rows = (lead + days + 6) / 7
    BoxWithConstraints(Modifier.fillMaxSize().padding(8.dp)) {
        // в узком окне (телефон, несколько виджетов в ряд) размер ограничивает ширина столбца, иначе числа режутся
        val byWidth = with(androidx.compose.ui.platform.LocalDensity.current) { (maxWidth / 7 * 0.62f).toSp() }.value
        val line = with(androidx.compose.ui.platform.LocalDensity.current) { (maxHeight / (rows + 2)).toSp() }.value
        val fs = (line * 0.74f).coerceAtMost(20f).coerceAtMost(byWidth).coerceAtLeast(6f).sp
        // своя высота строки: со стандартной (как у крупного текста) числа обрезались пополам
        val lh = fs * 1.15f
        Column(Modifier.fillMaxSize()) {
            Text(DFmt.format("LLLL yyyy", loc, now).replaceFirstChar { it.uppercase() }, color = t.text, fontSize = fs, lineHeight = lh, fontWeight = FontWeight.Bold, maxLines = 1,
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            val names = java.text.DateFormatSymbols.getInstance(loc).shortWeekdays
            Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                for (i in 0..6) Text(names[(first - 1 + i) % 7 + 1].take(2), color = t.hint, fontSize = fs, lineHeight = lh, maxLines = 1, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            }
            for (r in 0 until rows) Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                for (i in 0..6) {
                    val d = r * 7 + i - lead + 1
                    Box(Modifier.weight(1f).fillMaxHeight().then(if (d == today) Modifier.clip(RoundedCornerShape(6.dp)).background(t.accent) else Modifier), contentAlignment = Alignment.Center) {
                        if (d in 1..days) Text("$d", color = if (d == today) t.bg else t.text, fontSize = fs, lineHeight = lh, maxLines = 1)
                    }
                }
            }
        }
    }
}

private class SysInfo(val cpu: Int?, val temp: Int?, val down: Long, val up: Long, val ip: String)

private fun readNum(path: String): Long? = runCatching { File(path).readText().trim().toLong() }.getOrNull()

/** Загрузка процессора по частоте ядер: доля текущей частоты от наибольшей (общий счётчик загрузки программам с Android 8 закрыт). */
private fun cpuPct(): Int? {
    var cur = 0L
    var max = 0L
    for (i in 0 until Runtime.getRuntime().availableProcessors()) {
        val d = "/sys/devices/system/cpu/cpu$i/cpufreq/"
        val c = readNum(d + "scaling_cur_freq") ?: continue
        val m = readNum(d + "cpuinfo_max_freq") ?: continue
        // некоторые прошивки отдают мусор вместо частоты: такое ядро не считаем
        if (m <= 0 || c < 0 || c > m * 2) continue
        cur += c; max += m
    }
    return if (max > 0) (cur * 100 / max).toInt().coerceAtMost(100) else null
}

private fun ipv4(): String = runCatching {
    java.net.NetworkInterface.getNetworkInterfaces().asSequence().filter { it.isUp && !it.isLoopback }
        .flatMap { it.inetAddresses.asSequence() }.firstOrNull { it is java.net.Inet4Address }?.hostAddress.orEmpty()
}.getOrDefault("")

private fun speed(bps: Long): String = if (bps >= 1_000_000) String.format(java.util.Locale.US, "%.1f MB/s", bps / 1_000_000f) else "${bps / 1000} KB/s"

@Composable
internal fun SystemBody() {
    val t = LocalTh.current
    val ctx = LocalContext.current
    val info by produceState<SysInfo?>(null) {
        var rx = TrafficStats.getTotalRxBytes()
        var tx = TrafficStats.getTotalTxBytes()
        var at = android.os.SystemClock.elapsedRealtime()
        while (true) {
            delay(2000)
            val v = withContext(Dispatchers.IO) {
                val r = TrafficStats.getTotalRxBytes()
                val s = TrafficStats.getTotalTxBytes()
                val n = android.os.SystemClock.elapsedRealtime()
                val dt = (n - at).coerceAtLeast(1)
                val battery = ctx.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val temp = readNum("/sys/class/thermal/thermal_zone0/temp")?.let { if (it > 1000) it / 1000 else it }?.toInt()
                    ?: battery?.takeIf { it.getBooleanExtra(android.os.BatteryManager.EXTRA_PRESENT, false) }?.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, 0)?.let { it / 10 }
                SysInfo(cpuPct(), temp?.takeIf { it in 1..130 }, (r - rx) * 1000 / dt, (s - tx) * 1000 / dt, ipv4()).also { rx = r; tx = s; at = n }
            }
            value = v
        }
    }
    val i = info
    BoxWithConstraints(Modifier.fillMaxSize().padding(10.dp), contentAlignment = Alignment.Center) {
        // узкое окно: приём и отдача в две строки, шрифт по ширине
        val narrow = maxWidth < 180.dp
        val byWidth = with(androidx.compose.ui.platform.LocalDensity.current) { (maxWidth / if (narrow) 8f else 11f).toSp() }.value
        val fs = (maxHeight.value / 6.5f).coerceIn(10f, 22f).coerceAtMost(byWidth).coerceAtLeast(7f).sp
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (i == null) Text(stringResource(R.string.working), color = t.sub, fontSize = fs) else {
                val head = listOfNotNull(i.cpu?.let { stringResource(R.string.sys_cpu, it) }, i.temp?.let { "$it °C" }).joinToString("  ·  ")
                if (head.isNotEmpty()) Text(head, color = t.text, fontSize = fs, fontWeight = FontWeight.Bold, maxLines = 1)
                if (narrow) { Text("↓ " + speed(i.down), color = t.text, fontSize = fs, maxLines = 1); Text("↑ " + speed(i.up), color = t.text, fontSize = fs, maxLines = 1) }
                else Text("↓ " + speed(i.down) + "   ↑ " + speed(i.up), color = t.text, fontSize = fs, maxLines = 1)
                if (i.ip.isNotEmpty()) Text(i.ip, color = t.sub, fontSize = fs, maxLines = 1)
            }
        }
    }
}

/** Сеть для QR хранится в ячейке виджета: название и пароль на двух строках. */
internal fun qrText(ref: String): String? {
    val name = ref.substringBefore('\n')
    val pass = ref.substringAfter('\n', "")
    if (name.isBlank()) return null
    fun esc(s: String) = s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace(":", "\\:").replace("\"", "\\\"")
    return "WIFI:T:" + (if (pass.isEmpty()) "nopass" else "WPA") + ";S:" + esc(name) + ";P:" + esc(pass) + ";;"
}

@Composable
internal fun QrBody(w: HWidget) {
    val t = LocalTh.current
    val name = w.ref.substringBefore('\n')
    val m = remember(w.ref) { qrText(w.ref)?.let { s -> runCatching { Qr.encode(s) }.getOrNull() } }
    BoxWithConstraints(Modifier.fillMaxSize().padding(8.dp), contentAlignment = Alignment.Center) {
        if (m == null) Text(stringResource(if (name.isBlank()) R.string.qr_set else R.string.qr_long), color = t.sub, fontSize = 13.sp, textAlign = TextAlign.Center)
        else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // подпись меряется первой, коду достаётся остаток: при любом размере шрифта она не режется
            Canvas(Modifier.weight(1f, fill = false).aspectRatio(1f, matchHeightConstraintsFirst = true).background(Color.White).padding(6.dp)) {
                val n = m.size
                val cell = size.width / n
                for (y in 0 until n) for (x in 0 until n) if (m[y][x]) drawRect(Color.Black, androidx.compose.ui.geometry.Offset(x * cell, y * cell), androidx.compose.ui.geometry.Size(cell + 0.6f, cell + 0.6f))
            }
            Text("Wi-Fi: $name", color = t.text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun WidgetQrDialog(ref: String, onDone: (String) -> Unit, onClose: () -> Unit) {
    var name by remember { mutableStateOf<String?>(null) }
    val n = name
    if (n == null) TextDialog(stringResource(R.string.qr_name), ref.substringBefore('\n'), stringResource(R.string.qr_name_hint), { v -> if (v.isBlank()) onClose() else name = v.trim() }, onClose)
    else TextDialog(stringResource(R.string.qr_pass), ref.substringAfter('\n', ""), stringResource(R.string.qr_pass_hint), { v -> onDone(n + "\n" + v) }, onClose)
}

// ------------------------------------------------------------------ 28.0: ярлыки на экраны программ

internal fun runShortcut(ctx: Context, uri: String) {
    val i = runCatching { Intent.parseUri(uri, Intent.URI_INTENT_SCHEME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }.getOrNull()
    val pkg = i?.component?.packageName ?: i?.`package` ?: ""
    // 30.0: ярлык закрытой программы тоже просит PIN
    Parental.guard(ctx, pkg, pkg) {
        val ok = i != null && runCatching { ctx.startActivity(i) }.isSuccess
        if (!ok) Toast.makeText(ctx, ctx.getString(R.string.home_cant_open), Toast.LENGTH_SHORT).show()
    }
}

private fun addShortcut(ctx: Context, rowId: String, intent: Intent, name: String, icon: Bitmap?) {
    val id = HomeStore.newId("i")
    val saved = icon != null && HomeImg.saveBitmap(ctx, id, icon)
    HomeStore.addItem(rowId, HItem(id, "shortcut", intent.toUri(Intent.URI_INTENT_SCHEME), name, "icon", showLabel = true, img = saved))
    if (saved) HomeStore.updateItem(rowId, id) { it.copy(mode = "icon", showLabel = true) }
}

/** Ярлык, который создаёт сама программа (CREATE_SHORTCUT), или любой её открытый экран. */
@Composable
internal fun ShortcutDialog(rowId: String, apps: List<Entry>, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var step by remember { mutableStateOf("main") }
    var pkg by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf<android.content.pm.ResolveInfo?>(null) }
    val pm = ctx.packageManager
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        val data = r.data
        @Suppress("DEPRECATION")
        val intent = data?.getParcelableExtra<Intent>(Intent.EXTRA_SHORTCUT_INTENT)
        if (intent == null) {
            if (r.resultCode == android.app.Activity.RESULT_OK) Toast.makeText(ctx, ctx.getString(R.string.sc_bad), Toast.LENGTH_LONG).show()
        } else {
            val name = data.getStringExtra(Intent.EXTRA_SHORTCUT_NAME).orEmpty()
            @Suppress("DEPRECATION")
            var icon: Bitmap? = data.getParcelableExtra(Intent.EXTRA_SHORTCUT_ICON)
            @Suppress("DEPRECATION")
            val res: Intent.ShortcutIconResource? = data.getParcelableExtra(Intent.EXTRA_SHORTCUT_ICON_RESOURCE)
            if (icon == null && res != null) icon = runCatching {
                val pr = pm.getResourcesForApplication(res.packageName)
                @Suppress("DEPRECATION")
                pr.getDrawable(pr.getIdentifier(res.resourceName, null, null)).toBitmap(192, 192)
            }.getOrNull()
            if (icon == null) icon = runCatching { pm.getActivityIcon(picked!!.activityInfo.let { android.content.ComponentName(it.packageName, it.name) }).toBitmap(192, 192) }.getOrNull()
            addShortcut(ctx, rowId, intent, name, icon)
            onClose()
        }
    }
    when (step) {
        "make" -> {
            val list = remember { pm.queryIntentActivities(Intent(Intent.ACTION_CREATE_SHORTCUT), 0).filter { it.activityInfo.exported }.sortedBy { it.loadLabel(pm).toString().lowercase() } }
            val opts = if (list.isEmpty()) listOf(Opt(stringResource(R.string.sc_none)) { step = "main" }) else list.map { ri ->
                Opt(ri.loadLabel(pm).toString(), runCatching { ri.activityInfo.applicationInfo.loadLabel(pm).toString() }.getOrDefault(""), icon = remember(ri) { runCatching { ri.loadIcon(pm).toBitmap(64, 64).asImageBitmap() }.getOrNull() }) {
                    picked = ri
                    runCatching { launcher.launch(Intent(Intent.ACTION_CREATE_SHORTCUT).setClassName(ri.activityInfo.packageName, ri.activityInfo.name)) }
                        .onFailure { Toast.makeText(ctx, ctx.getString(R.string.sc_bad), Toast.LENGTH_LONG).show() }
                }
            }
            ListDialog(stringResource(R.string.sc_make), opts, { step = "main" })
        }
        "app" -> {
            val opts = apps.filter { !it.isFolder }.sortedBy { it.label.lowercase() }.map { e -> Opt(e.label, icon = e.bmp) { pkg = e.pkg; step = "screen" } }
            ListDialog(stringResource(R.string.sc_screen), opts, { step = "main" })
        }
        "screen" -> {
            val acts by produceState<List<android.content.pm.ActivityInfo>?>(null, pkg) {
                value = withContext(Dispatchers.IO) {
                    runCatching { pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES).activities?.filter { it.exported && it.enabled && it.permission == null }.orEmpty() }.getOrDefault(emptyList())
                }
            }
            val l = acts
            val opts = when {
                l == null -> listOf(Opt(stringResource(R.string.working)) {})
                l.isEmpty() -> listOf(Opt(stringResource(R.string.sc_none)) { step = "app" })
                else -> l.map { a ->
                    val short = a.name.substringAfterLast('.')
                    val label = remember(a.name) { runCatching { a.loadLabel(pm).toString() }.getOrDefault(short) }
                    val appName = remember(pkg) { apps.firstOrNull { it.pkg == pkg }?.label.orEmpty() }
                    Opt(if (label == appName) short else label, if (label == appName) "" else short) {
                        val i = Intent(Intent.ACTION_MAIN).setClassName(pkg, a.name)
                        val icon = runCatching { pm.getActivityIcon(android.content.ComponentName(pkg, a.name)).toBitmap(192, 192) }.getOrNull()
                        addShortcut(ctx, rowId, i, if (label == appName) short else label, icon)
                        onClose()
                    }
                }
            }
            ListDialog(stringResource(R.string.sc_screen), opts, { step = "app" }, stringResource(R.string.sc_screen_hint))
        }
        else -> ListDialog(
            stringResource(R.string.add_shortcut),
            listOf(Opt(stringResource(R.string.sc_make)) { step = "make" }, Opt(stringResource(R.string.sc_screen)) { step = "app" }),
            onClose,
        )
    }
}

// ------------------------------------------------------------------ 28.0: перехват кнопки «Домой»

internal object HomeKey {
    /** 0 выключен, 1 сразу, 2 с задержкой (когда откроется родной главный экран). */
    var mode: Int
        get() = HomeStore.pref("home_key")?.toIntOrNull() ?: 0
        set(v) = HomeStore.putPref("home_key", v.toString())

    fun read(ctx: Context): Int = ctx.getSharedPreferences("tvapps", Context.MODE_PRIVATE).getString("home_key", "0")?.toIntOrNull() ?: 0

    fun open(ctx: Context) {
        runCatching { ctx.startActivity(Intent(ctx, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)) }
    }

    /** Другие главные экраны устройства. */
    fun otherHomes(ctx: Context): Set<String> = runCatching {
        ctx.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .map { it.activityInfo.packageName }.filter { it != ctx.packageName && it != "com.android.settings" }.toSet()
    }.getOrDefault(emptySet())

    fun accessOn(ctx: Context): Boolean = SaverPerm.accessListed(ctx)
}

@Composable
internal fun HomeKeyDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    var rev by remember { mutableStateOf(0) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun choose(m: Int) {
        HomeKey.mode = m
        rev++
        if (m != 0 && !HomeKey.accessOn(ctx)) scope.launch {
            withContext(Dispatchers.IO) { runCatching { SaverGuard.enableAccess(ctx) } }
            if (!HomeKey.accessOn(ctx)) runCatching { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure { Toast.makeText(ctx, ctx.getString(R.string.no_settings_page), Toast.LENGTH_SHORT).show() }
        }
    }
    val m = if (rev >= 0) HomeKey.mode else 0
    ListDialog(
        stringResource(R.string.hk_title),
        listOf(
            Opt(stringResource(R.string.lock_off), if (m == 0) "✓" else "") { choose(0) },
            Opt(stringResource(R.string.hk_now), if (m == 1) "✓" else "") { choose(1) },
            Opt(stringResource(R.string.hk_later), if (m == 2) "✓" else "") { choose(2) },
        ),
        onClose, stringResource(R.string.hk_hint),
    )
}
