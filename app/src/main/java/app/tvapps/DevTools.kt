package app.tvapps

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * 30.0: поля экрана (калибровка рамки). На телевизорах с «overscan» края картинки обрезаны: поля сдвигают содержимое меню и «Дома» внутрь,
 * фон при этом остаётся на весь экран. Значения в dp по каждой стороне; хранятся в настройках приложения.
 */
object Overscan {
    private const val PREFS = "tvapps"
    val left = mutableIntStateOf(0)
    val top = mutableIntStateOf(0)
    val right = mutableIntStateOf(0)
    val bottom = mutableIntStateOf(0)

    fun load(c: Context) {
        val sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        left.intValue = sp.getInt("ov_l", 0); top.intValue = sp.getInt("ov_t", 0)
        right.intValue = sp.getInt("ov_r", 0); bottom.intValue = sp.getInt("ov_b", 0)
    }

    fun set(c: Context, side: String, v: Int) {
        val x = v.coerceIn(0, 150)
        when (side) { "l" -> left.intValue = x; "t" -> top.intValue = x; "r" -> right.intValue = x; "b" -> bottom.intValue = x }
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("ov_$side", x).apply()
    }

    fun reset(c: Context) { for (s in listOf("l", "t", "r", "b")) set(c, s, 0) }

    fun any(): Boolean = left.intValue + top.intValue + right.intValue + bottom.intValue > 0

    /** Отступы для содержимого экрана (читает состояния, поэтому подписывает на изменения). */
    fun pad(): PaddingValues = PaddingValues(start = left.intValue.dp, top = top.intValue.dp, end = right.intValue.dp, bottom = bottom.intValue.dp)
}

/** Сведения об устройстве одним текстом (для окна и копирования). */
object DeviceInfo {
    fun lines(c: Context): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        fun add(k: Int, v: String) { if (v.isNotBlank()) out.add(c.getString(k) to v) }
        add(R.string.di_model, listOf(Build.MANUFACTURER, Build.MODEL).filter { it.isNotBlank() }.joinToString(" ").trim())
        add(R.string.di_device, listOf(Build.DEVICE, Build.BOARD, Build.HARDWARE).filter { it.isNotBlank() && it != "unknown" }.distinct().joinToString(" / "))
        add(R.string.di_android, Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")")
        if (Build.VERSION.SDK_INT >= 23) add(R.string.di_patch, Build.VERSION.SECURITY_PATCH.orEmpty())
        add(R.string.di_build, Build.DISPLAY.orEmpty())
        add(R.string.di_fp, Build.FINGERPRINT.orEmpty())
        add(R.string.di_cpu, Build.SUPPORTED_ABIS.joinToString(", ") + " x" + Runtime.getRuntime().availableProcessors())
        runCatching {
            val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo(); am.getMemoryInfo(mi)
            add(R.string.di_ram, size(mi.totalMem) + " (" + c.getString(R.string.di_free) + " " + size(mi.availMem) + ")")
        }
        runCatching {
            val st = StatFs(Environment.getDataDirectory().path)
            add(R.string.di_storage, size(st.totalBytes) + " (" + c.getString(R.string.di_free) + " " + size(st.availableBytes) + ")")
        }
        runCatching {
            val dm = c.resources.displayMetrics
            val wm = c.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager
            @Suppress("DEPRECATION") val hz = wm.defaultDisplay.refreshRate
            add(R.string.di_screen, "${dm.widthPixels}x${dm.heightPixels}, ${dm.densityDpi} dpi, ${"%.0f".format(hz)} Hz")
        }
        add(R.string.di_ip, ip())
        add(R.string.di_uptime, uptime(c, SystemClock.elapsedRealtime()))
        add(R.string.di_app, BuildConfig.VERSION_NAME)
        return out
    }

    fun text(c: Context): String = lines(c).joinToString("\n") { it.first + ": " + it.second }

    private fun size(b: Long): String {
        val gb = b / 1073741824.0
        return if (gb >= 1) "%.1f GB".format(gb) else "%d MB".format(b / 1048576)
    }

    private fun ip(): String = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { n -> n.inetAddresses.toList().filter { it is Inet4Address && !it.isLoopbackAddress }.map { n.name + " " + it.hostAddress } }
            .joinToString(", ")
    }.getOrDefault("")

    private fun uptime(c: Context, ms: Long): String {
        val m = ms / 60000
        val d = m / 1440; val h = (m / 60) % 24; val mi = m % 60
        return (if (d > 0) "$d ${c.getString(R.string.di_d)} " else "") + "$h ${c.getString(R.string.di_h)} $mi ${c.getString(R.string.di_m)}"
    }
}

/** Окно «Информация об устройстве». */
@Composable
internal fun DeviceInfoDialog(onClose: () -> Unit) {
    val t = LocalBaseTh.current ?: LocalTh.current
    val ctx = LocalContext.current
    val rows = remember { DeviceInfo.lines(ctx) }
    val maxH = (LocalConfiguration.current.screenHeightDp * 0.88f).dp
    MotionDialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        MouseDragInDialog()
        FixedFont { androidx.compose.runtime.CompositionLocalProvider(LocalTh provides t) {
            Column(
                dlgWidth(320.dp, 560.dp).heightIn(max = maxH).clip(RoundedCornerShape(20.dp)).background(t.bg)
                    .border(1.dp, t.border, RoundedCornerShape(20.dp)).verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(stringResource(R.string.dev_info), color = t.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                rows.forEach { (k, v) ->
                    Column(Modifier.padding(vertical = 2.dp)) {
                        Text(k, color = t.sub, fontSize = 12.sp)
                        Text(v, color = t.text, fontSize = 15.sp)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    Chip(stringResource(R.string.dev_copy), true) {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("device", DeviceInfo.text(ctx)))
                        Toast.makeText(ctx, ctx.getString(R.string.copied), Toast.LENGTH_SHORT).show()
                    }
                    Chip(stringResource(R.string.close), false) { onClose() }
                }
            }
        } }
    }
}

/** Найденный на устройстве вход в инженерное или сервисное меню. */
class EngEntry(val title: String, val sub: String, val intent: Intent)

object EngMenus {
    // известные точки входа: показываются, только если на устройстве есть
    private val known = listOf(
        "com.mediatek.engineermode" to "com.mediatek.engineermode.EngineerMode",
        "com.mediatek.factorymode" to "com.mediatek.factorymode.FactoryMode",
        "com.android.settings" to "com.android.settings.RadioInfo",
        "com.android.settings" to "com.android.settings.TestingSettings",
        "com.android.tv.settings" to "com.android.tv.settings.MainSettings",
    )
    // имена пакетов и экранов, по которым ищутся сервисные меню изготовителей (Mediatek, AmLogic, Mstar, Xiaomi, FengOS и др.)
    private val hint = Regex("engineer|engmode|factory|hiddenmenu|hidden_menu|servicemenu|service_menu|projectmenu|project_menu|testmode|test_mode|builtintest|agingtest|aging_test|factorymenu", RegexOption.IGNORE_CASE)

    // опасные и посторонние экраны, которые подпадают под поиск (сброс данных, поиск телефона)
    private val skip = Regex("reset|wipe|erase|format|findmy|fmm|restore|backup", RegexOption.IGNORE_CASE)

    fun scan(c: Context): List<EngEntry> {
        val pm = c.packageManager
        val res = LinkedHashMap<String, EngEntry>()
        for ((p, cls) in known) {
            val i = Intent().setComponent(ComponentName(p, cls)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val ri = runCatching { pm.resolveActivity(i, 0) }.getOrNull() ?: continue
            if (!ri.activityInfo.exported) continue
            res["$p/$cls"] = EngEntry(label(pm, ri.activityInfo), p, i)
        }
        val pkgs = runCatching {
            if (Build.VERSION.SDK_INT >= 33) pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(PackageManager.GET_ACTIVITIES.toLong()))
            else @Suppress("DEPRECATION") pm.getInstalledPackages(PackageManager.GET_ACTIVITIES)
        }.getOrDefault(emptyList())
        for (pi in pkgs) {
            val acts = pi.activities ?: continue
            for (a in acts) {
                if (!a.exported || !a.enabled) continue
                if (!hint.containsIn(pi.packageName) && !hint.containsIn(a.name.substringAfterLast('.'))) continue
                if (skip.containsMatchIn(pi.packageName) || skip.containsMatchIn(a.name.substringAfterLast('.'))) continue
                val key = pi.packageName + "/" + a.name
                if (res.containsKey(key)) continue
                val i = Intent().setComponent(ComponentName(pi.packageName, a.name)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                res[key] = EngEntry(label(pm, a), pi.packageName, i)
            }
        }
        return res.values.sortedBy { it.title.lowercase() }
    }

    private fun Regex.containsIn(s: String) = containsMatchIn(s)

    private fun label(pm: PackageManager, a: android.content.pm.ActivityInfo): String =
        runCatching { a.loadLabel(pm).toString() }.getOrNull()?.takeIf { it.isNotBlank() } ?: a.name.substringAfterLast('.')

    /** Коды набора: открывают меню на телефонах и приставках с номеронабирателем. */
    val codes = listOf("*#*#3646633#*#*" to "MediaTek", "*#*#4636#*#*" to "Android", "*#06#" to "IMEI")

    fun dial(c: Context, code: String): Boolean {
        val i = Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(code))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (i.resolveActivity(c.packageManager) == null) return false
        return runCatching { c.startActivity(i) }.isSuccess
    }
}

/** Окно «Инженерные меню»: что нашлось на этом устройстве. */
@Composable
internal fun EngineerDialog(onClose: () -> Unit) {
    val t = LocalBaseTh.current ?: LocalTh.current
    val ctx = LocalContext.current
    var list by remember { mutableStateOf<List<EngEntry>?>(null) }
    LaunchedEffect(Unit) { list = withContext(Dispatchers.IO) { runCatching { EngMenus.scan(ctx) }.getOrDefault(emptyList()) } }
    val maxH = (LocalConfiguration.current.screenHeightDp * 0.88f).dp
    MotionDialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        MouseDragInDialog()
        FixedFont { androidx.compose.runtime.CompositionLocalProvider(LocalTh provides t) {
            Column(
                dlgWidth(320.dp, 560.dp).heightIn(max = maxH).clip(RoundedCornerShape(20.dp)).background(t.bg)
                    .border(1.dp, t.border, RoundedCornerShape(20.dp)).verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.dev_eng), color = t.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.dev_eng_h), color = t.hint, fontSize = 12.sp)
                val l = list
                if (l == null) Text(stringResource(R.string.dev_eng_scan), color = t.sub, fontSize = 14.sp)
                else {
                    if (l.isEmpty()) Text(stringResource(R.string.dev_eng_none), color = t.sub, fontSize = 14.sp)
                    l.forEach { e ->
                        ActionRow(HIcons.gear, e.title, e.sub) {
                            val ok = runCatching { ctx.startActivity(e.intent) }.isSuccess
                            if (!ok) Toast.makeText(ctx, ctx.getString(R.string.dev_eng_fail), Toast.LENGTH_SHORT).show()
                        }
                    }
                    val hasDialer = remember { Intent(Intent.ACTION_DIAL, Uri.parse("tel:123")).resolveActivity(ctx.packageManager) != null }
                    if (hasDialer) Text(stringResource(R.string.dev_eng_codes), color = t.sub, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                    if (hasDialer) EngMenus.codes.forEach { (code, who) ->
                        ActionRow(HIcons.input, code, who) {
                            if (!EngMenus.dial(ctx, code)) Toast.makeText(ctx, ctx.getString(R.string.dev_eng_nodial), Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                Chip(stringResource(R.string.close), false, Modifier.padding(top = 6.dp)) { onClose() }
            }
        } }
    }
}

/**
 * 30.0: профили отображения. Профиль запоминает поля экрана, размер интерфейса и размер текста под название («ТВ в комнате», «Монитор»);
 * применить профиль можно одним нажатием. Хранятся в настройках приложения.
 */
object DisplayProfiles {
    class P(val name: String, val l: Int, val t: Int, val r: Int, val b: Int, val ui: Float, val text: Float)
    val rev = mutableIntStateOf(0)

    private fun sp(c: Context) = c.getSharedPreferences("tvapps_profiles", Context.MODE_PRIVATE)

    fun list(c: Context): List<P> = runCatching {
        val a = org.json.JSONArray(sp(c).getString("list", "[]"))
        (0 until a.length()).map { i -> a.getJSONObject(i).let { P(it.getString("n"), it.optInt("l"), it.optInt("t"), it.optInt("r"), it.optInt("b"), it.optDouble("u", 1.0).toFloat(), it.optDouble("x", 1.0).toFloat()) } }
    }.getOrDefault(emptyList())

    private fun write(c: Context, l: List<P>) {
        val a = org.json.JSONArray()
        for (p in l) a.put(org.json.JSONObject().put("n", p.name).put("l", p.l).put("t", p.t).put("r", p.r).put("b", p.b).put("u", p.ui.toDouble()).put("x", p.text.toDouble()))
        sp(c).edit().putString("list", a.toString()).apply(); rev.intValue++
    }

    /** Сохраняет текущие поля и размеры под именем (одноимённый профиль заменяется). */
    fun save(c: Context, name: String) {
        val n = name.trim().take(24)
        if (n.isEmpty()) return
        val cur = P(n, Overscan.left.intValue, Overscan.top.intValue, Overscan.right.intValue, Overscan.bottom.intValue, Cfg.uiMul, Cfg.textMul)
        write(c, list(c).filter { it.name != n } + cur)
    }

    fun apply(c: Context, p: P) {
        Overscan.set(c, "l", p.l); Overscan.set(c, "t", p.t); Overscan.set(c, "r", p.r); Overscan.set(c, "b", p.b)
        Cfg.changeUiMul(p.ui); Cfg.changeTextMul(p.text)
    }

    fun delete(c: Context, name: String) { write(c, list(c).filter { it.name != name }) }
}
