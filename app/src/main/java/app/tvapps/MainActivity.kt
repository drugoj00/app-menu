@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package app.tvapps

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.zIndex
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.graphics.drawable.toBitmap
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.launch

/** Одно приложение в списке. */
data class Entry(
    val pkg: String, val label: String, val icon: Drawable, val system: Boolean, val launch: Intent,
    val installed: Long = 0L, val updated: Long = 0L,
    /** Готовая картинка значка: рисуется в фоне при загрузке списка, чтобы первый кадр не ждал. */
    val bmp: androidx.compose.ui.graphics.ImageBitmap? = null,
)

/** После долгого «ОК» меню открывается, пока кнопка ещё зажата: её повторы и отпускание не должны попасть в первый пункт меню и что-то запустить. */
/** Сколько держать «ОК» на пульте, чтобы это считалось долгим нажатием. */
internal const val LONG_OK_MS = 500L

/** Запросы к меню от «Дома»: открыть настройки или поиск, а также признак «пришли из Дома» (тогда «Назад» возвращает в Дом). */
internal object NavReq {
    var stamp by mutableIntStateOf(0)
    var screen: String? = null
    var q: String? = null
    var fromHome by mutableStateOf(false)
    var openSearch = false
    private var lastSave = 0L

    fun read(i: Intent?) {
        fromHome = i?.getBooleanExtra("from_home", false) == true
        screen = i?.getStringExtra("screen")
        q = i?.getStringExtra("q")
        openSearch = i?.getBooleanExtra("open_search", false) == true
        stamp++
    }

    /** Автоматическая копия: не чаще раза в минуту и не в главном потоке, чтобы переходы между экранами оставались мгновенными. */
    fun saveSoon(ctx: android.content.Context) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastSave < 60_000L) return
        lastSave = now
        val app = ctx.applicationContext
        Thread { Backup.autoSave(app) }.start()
        // 15.0: автокопия и синхронизация в сеть (если назначения заданы)
        BkEngine.runAutoAsync(app)
    }
}

internal object OkGuard {
    @Volatile var until = 0L
    fun arm() { until = android.os.SystemClock.elapsedRealtime() + 6000 }

    /** Задержка после показа окна действий, пока нажатия «ОК» на его пунктах не действуют (мс). */
    const val OPEN_DELAY_MS = 250L

    /** Результат разбора одной клавиши: съесть ли её и новое значение [until]. */
    class Step(val eat: Boolean, val until: Long)

    /**
     * Логика защиты от «хвоста» долгого «ОК» (чистая, проверяется тестом): после открытия окна по долгому «ОК» все события «ОК» от того же нажатия
     * (повторы и отпускание) съедаются, пока кнопку не отпустят; следующее нажатие работает. Устаревшая защита (до [until] не дошли) снимается сама.
     */
    fun step(until: Long, now: Long, isOk: Boolean, isUp: Boolean): Step {
        if (!isOk || until == 0L) return Step(false, until)
        if (now > until) return Step(false, 0L)
        return Step(true, if (isUp) 0L else until)
    }

    /** Нажатия «ОК» в первые [OPEN_DELAY_MS] мс после показа окна не действуют. */
    fun tooEarly(now: Long, shownAt: Long, isOk: Boolean): Boolean = isOk && now - shownAt < OPEN_DELAY_MS

    /** Для окон Compose (всплывающая карточка живёт в своём окне, до активности ключи не доходят). */
    fun eats(ev: androidx.compose.ui.input.key.KeyEvent, shownAt: Long): Boolean {
        val ok = ev.key == androidx.compose.ui.input.key.Key.DirectionCenter || ev.key == androidx.compose.ui.input.key.Key.Enter ||
            ev.key == androidx.compose.ui.input.key.Key.NumPadEnter
        val now = android.os.SystemClock.elapsedRealtime()
        val s = step(until, now, ok, ev.type == androidx.compose.ui.input.key.KeyEventType.KeyUp && !ev.nativeKeyEvent.isCanceled)
        until = s.until
        return s.eat || tooEarly(now, shownAt, ok)
    }
}

class MainActivity : ComponentActivity(), HasFx {
    override val fx = ScreenFx()
    private val resumeTick = mutableIntStateOf(0)

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) SysBars.apply(this)
    }

    override fun dispatchGenericMotionEvent(ev: android.view.MotionEvent): Boolean {
        HoverGate.onMotion(ev)
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun dispatchKeyEvent(ev: android.view.KeyEvent): Boolean {
        if (ev.action == android.view.KeyEvent.ACTION_DOWN) AppsMem.lastKeyAt = System.currentTimeMillis()
        HoverGate.onKey(ev)
        if (Voice.onKey(this, ev)) return true
        // 15.0: быстрые действия на кнопках пульта
        if (QuickActions.onKey(this, ev)) return true
        // «Назад» обрабатываем здесь, до списка: иначе первое нажатие после запуска из «Дома» гасилось списком и меню не закрывалось
        if (ev.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            if (ev.action == android.view.KeyEvent.ACTION_UP && !ev.isCanceled && (InstallerPick.cancelPending() || SelfUpd.closeIfInstalling())) return true
            if (ev.action == android.view.KeyEvent.ACTION_UP && !ev.isCanceled) onBackPressedDispatcher.onBackPressed()
            return true
        }
        val ok = ev.keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER || ev.keyCode == android.view.KeyEvent.KEYCODE_ENTER ||
            ev.keyCode == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER
        if (ok && OkGuard.until != 0L) {
            if (android.os.SystemClock.elapsedRealtime() > OkGuard.until) OkGuard.until = 0L
            else {
                // отменённое «отпускание» (система шлёт его старому окну, когда фокус ушёл в окно карточки) нажатием не считается: настоящее отпускание придёт в карточку
                if (ev.action == android.view.KeyEvent.ACTION_UP && !ev.isCanceled) OkGuard.until = 0L
                return true
            }
        }
        return super.dispatchKeyEvent(ev)
    }
    private var asHome by androidx.compose.runtime.mutableStateOf(false)

    /** Кнопка «Домой» нажата, когда меню уже на экране: это второе нажатие, уходим на родной главный экран. */
    private val homeKeyReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: Intent) {
            if (i.getStringExtra("reason") == "homekey" && asHome && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) goNativeHome()
        }
    }
    private var lastNative = 0L
    @Volatile private var onScreen = false

    private fun goNativeHome() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastNative < 1500) return
        lastNative = now
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ runCatching { nativeHomeIntent(this)?.let { startActivity(it) } } }, 250)
    }

    /** Язык из настроек программы (пусто - как в системе). Читается напрямую: Cfg здесь ещё не создан. */
    private var langAtStart = ""
    private var sysAtStart = ""

    override fun attachBaseContext(base: android.content.Context) {
        val l = runCatching { base.getSharedPreferences("tvapps", MODE_PRIVATE).getString("lang", "") }.getOrNull().orEmpty()
        langAtStart = l; sysAtStart = AppLoc.system.language
        if (l.isEmpty()) { java.util.Locale.setDefault(AppLoc.system); super.attachBaseContext(base); return }
        if (l == LangPack.CUSTOM) { LangPack.load(base); java.util.Locale.setDefault(LangPack.locale()); super.attachBaseContext(LangPack.wrap(base)); return }
        val loc = java.util.Locale(l)
        java.util.Locale.setDefault(loc)
        val conf = android.content.res.Configuration(base.resources.configuration)
        conf.setLocale(loc)
        super.attachBaseContext(base.createConfigurationContext(conf))
    }

    override fun onStart() {
        super.onStart()
        runCatching { registerReceiver(homeKeyReceiver, android.content.IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)) }
        val appCtx = applicationContext
        Thread { HomeControl.notePinned(appCtx); runCatching { kotlinx.coroutines.runBlocking { HomeControl.restoreDefault(appCtx) } } }.start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Cfg.init(this)
        Startup.mark("onCreate меню")
        HomeStore.init(this)
        WallNet.autoRefresh(this)
        asHome = intent?.categories?.contains(Intent.CATEGORY_HOME) == true
        // меню выключено в настройках: без особой просьбы (настройки, поиск) сразу открывается «Дом», сетка не грузится
        if (menuOffRedirect(intent) || startHomeRedirect(intent)) { openHomeInstead(this); return }
        if (asHome) MemoryCleaner.onHome(this)
        NavReq.read(intent)
        if (intent?.getBooleanExtra(UpdOpen.EXTRA, false) == true) UpdOpen.requested = true
        applyFullscreen()
        MouseAsTouch.install(window)
        setContent {
            UiScaleRoot {
            val tc = currentTC()
            MaterialTheme(colorScheme = (if (tc.dark) darkColorScheme() else lightColorScheme()).copy(primary = tc.accent, onPrimary = androidx.compose.ui.graphics.Color.White, secondary = tc.accent, tertiary = tc.accent, primaryContainer = tc.accent.copy(alpha = 0.28f), secondaryContainer = tc.accent.copy(alpha = 0.28f)), typography = AppFont.typography) {
                val mbg = HomeStore.menuBg
                CompositionLocalProvider(LocalTh provides adaptTheme(tc, mbg), LocalBaseTh provides tc) {
                    Box(Modifier.fillMaxSize().screenFx(fx).background(tc.bg)) {
                        HomeBackground(mbg, menu = true)
                        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().padding(Overscan.pad())) {
                            AllApps(resumeTick.intValue, asHome, onFullscreenChanged = { applyFullscreen() })
                        }
                    }
                }
            }
                    }
        }
    }

    // после удаления приложения, возврата из сведений или кнопки «Домой» список обновляется;
    // если есть очередь пакетных удалений или установок без ADB, открывается следующее окно
    override fun onResume() {
        super.onResume()
        fx.onResume()
        runCatching { HomeControl.restoreAliasAfterPicker(this) }
        onScreen = true
        HomeNav.menuOn = true
        resumeTick.intValue++
        applyFullscreen()
        Pending.next(this)
    }

    override fun onPause() {
        super.onPause()
        fx.onPause()
        HomeNav.menuOn = false
        HomeNav.menuPausedAt = android.os.SystemClock.elapsedRealtime()
        // положение в меню сохраняется (переживёт выгрузку из памяти); выход кнопкой «Назад» сбрасывает его, если не включено запоминание после выхода
        if (isFinishing && !Cfg.rememberPos) { MenuMemory.clear(this); Desks.resetNav() } else { MenuMemory.save(this); Desks.save(Cfg.rememberPos) }
    }

    override fun onDestroy() {
        super.onDestroy()
        fx.destroy()
        // меню выключено: после настроек или поиска всё лишнее освобождается
        if (Cfg.menuOff) { LabelCache.clear() }
    }

    override fun onStop() {
        super.onStop()
        onScreen = false
        HomeStore.flush(); Cfg.flush()
        runCatching { unregisterReceiver(homeKeyReceiver) }
        NavReq.saveSoon(this)
    }

    override fun onNewIntent(intent: Intent) {
        // на некоторых устройствах «Домой» при открытом меню приходит сюда: это тоже второе нажатие
        val isHome = intent.categories?.contains(Intent.CATEGORY_HOME) == true
        // меню на экране: на новых Android оно уже на паузе в момент нажатия, но ещё не остановлено
        val secondHome = isHome && onScreen
        super.onNewIntent(intent)
        setIntent(intent)
        if (menuOffRedirect(intent) || startHomeRedirect(intent)) { openHomeInstead(this); return }
        NavReq.read(intent)
        if (intent.getBooleanExtra(UpdOpen.EXTRA, false)) UpdOpen.requested = true
        asHome = isHome
        if (isHome) MemoryCleaner.onHome(this)
        if (secondHome) goNativeHome()
    }

    /** Полный экран: строки состояния и навигации скрыты и появляются по свайпу от края. */
    private fun applyFullscreen() { SysBars.apply(this) }
}

/** Одна загрузка за раз (параллельные загрузки значков при пакетной установке съедали память), нехватка памяти не роняет программу: остаётся прежний список. */
internal fun loadApps(ctx: android.content.Context, prev: List<Entry> = emptyList(), reuse: Boolean = false): List<Entry> = synchronized(AppsMem.loadLock) {
    try { loadAppsImpl(ctx, prev, reuse) } catch (e: OutOfMemoryError) { System.gc(); android.util.Log.w("TVApps", "loadApps: нехватка памяти, список не обновлён"); prev }
}

private fun loadAppsImpl(ctx: android.content.Context, prev: List<Entry> = emptyList(), reuse: Boolean = false): List<Entry> {
    val pm = ctx.packageManager
    // 18.11.2026 (находка по образцу ADB-phon: дорогая проверка без кэша на каждый клик): при каждом возврате в меню (resumeTick) список
    // перечитывался целиком - а это значит getPackageInfo ОТДЕЛЬНЫМ межпроцессным вызовом на КАЖДОЕ из ~130 приложений (reuse экономил только
    // подготовку значков, но не эти вызовы, нужные просто чтобы проверить, не изменилось ли время обновления). getChangedPackages - один дешёвый
    // вызов с номером последовательности: если он не изменился с прошлой полной загрузки, точно ни одно приложение не ставилось/не удалялось/
    // не обновлялось, и можно вернуть прежний список без единого обращения к PackageManager за приложение. Замеры - в ТОДО-файле программы.
    if (reuse && prev.isNotEmpty() && android.os.Build.VERSION.SDK_INT >= 26 && !IconPacks.ownChanged(ctx)) {
        val seq = AppsMem.pkgSeq
        val t0 = android.os.SystemClock.elapsedRealtime()
        if (seq >= 0 && runCatching { pm.getChangedPackages(seq) }.getOrNull() == null) {
            android.util.Log.i("TVApps", "перф: список приложений без изменений, быстрая проверка ${android.os.SystemClock.elapsedRealtime() - t0} мс (вместо полного перебора)")
            return prev
        }
    }
    val tFull0 = android.os.SystemClock.elapsedRealtime()
    val seen = HashSet<String>()
    val out = ArrayList<Entry>()
    // готовые значки прежнего списка: у приложения с тем же временем обновления картинка не готовится заново
    // (раньше при каждом возврате в меню для всех приложений заново загружался значок и рисовался в картинку: нагрузка и мусор для сборщика на слабом железе)
    val old = if (reuse && !IconPacks.ownChanged(ctx)) prev.filter { it.bmp != null }.associateBy { it.pkg } else emptyMap()
    // приложения для телевизора и обычные: берём всё, что можно запустить
    for (cat in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
        val q = Intent(Intent.ACTION_MAIN).addCategory(cat)
        for (ri in pm.queryIntentActivities(q, 0)) {
            val pkg = ri.activityInfo.packageName
            if (pkg == ctx.packageName || !seen.add(pkg)) continue
            val launch = Intent(Intent.ACTION_MAIN).addCategory(cat)
                .setClassName(pkg, ri.activityInfo.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            val ai = ri.activityInfo.applicationInfo
            val pi = runCatching { pm.getPackageInfo(pkg, 0) }.getOrNull()
            val installed = pi?.firstInstallTime ?: 0L
            val updated = pi?.lastUpdateTime ?: 0L
            val label = ri.loadLabel(pm).toString()
            val prevE = old[pkg]
            if (prevE != null && prevE.updated == updated && prevE.launch.component == launch.component) {
                out.add(prevE.copy(label = label, system = ai.flags and ApplicationInfo.FLAG_SYSTEM != 0, launch = launch, installed = installed))
                continue
            }
            val loaded = ri.loadIcon(pm)
            val entry = Entry(pkg, label, loaded, ai.flags and ApplicationInfo.FLAG_SYSTEM != 0, launch, installed, updated)
            val own = IconPacks.override(ctx, entry)
            val finalIcon = own ?: entry.icon
            // значок готовится один раз сразу в размер плитки (128 px); в памяти остаётся только он (раньше каждый Drawable держал
            // исходные картинки по 192-512 px: десятки мегабайт на 70 приложений и частая сборка мусора)
            // свой значок владельца берётся как есть; значок приложения проверяется: крупная плотность на магнитолах, детектор пустого/чёрного значка,
            // запасной значок (цвет по пакету и буква), чтобы не было чёрных квадратов (Pulsar до 2.2 в mdpi)
            val big = if (own != null) runCatching { finalIcon.toBitmap(192, 192) }.getOrNull()
            else runCatching { IconQuality.best(ctx.resources.displayMetrics.densityDpi, pm, ri.activityInfo, loaded, label, pkg) }.getOrNull()
                ?: runCatching { finalIcon.toBitmap(192, 192) }.getOrNull()
            if (big == null) { out.add(entry.copy(icon = finalIcon)); continue }
            val small = runCatching { android.graphics.Bitmap.createScaledBitmap(big, 128, 128, true) }.getOrDefault(big)
            // Drawable делит с плиткой одну картинку 128 px (раньше держал ещё свою 192 px: около 150 КБ на приложение, десятки МБ памяти на 100+ приложениях)
            out.add(entry.copy(icon = android.graphics.drawable.BitmapDrawable(ctx.resources, small), bmp = small.asImageBitmap()))
        }
    }
    android.util.Log.i("TVApps", "перф: полный перебор приложений (${out.size}) ${android.os.SystemClock.elapsedRealtime() - tFull0} мс")
    // номер последовательности для следующей быстрой проверки (getChangedPackages выше): getChangedPackages(seq) возвращает null, если счётчик
    // системы ещё не ушёл дальше seq - то есть он и есть текущий, запоминаем именно seq в этом случае (не трогаем «-1», сравнение растёт только вверх)
    if (android.os.Build.VERSION.SDK_INT >= 26) runCatching {
        val base = AppsMem.pkgSeq.coerceAtLeast(0)
        AppsMem.pkgSeq = pm.getChangedPackages(base)?.sequenceNumber ?: base
    }
    return out
}

/** Тот же набор приложений: пакеты, названия, признаки и время установки/обновления совпадают, значит значки и плитки перерисовывать не нужно. */
internal fun sameApps(a: List<Entry>, b: List<Entry>): Boolean {
    if (a.size != b.size) return false
    for (i in a.indices) {
        val x = a[i]; val y = b[i]
        if (x.pkg != y.pkg || x.label != y.label || x.system != y.system || x.installed != y.installed || x.updated != y.updated ||
            x.launch.component != y.launch.component) return false
    }
    return true
}

/** Скрытые убираются, остальное сортируется по настройке. */
internal fun arrange(all: List<Entry>, query: String): List<Entry> {
    val q = query.trim().lowercase()
    val list = all.filter { (Cfg.showHidden || !Cfg.isHidden(it.pkg)) && (q.isEmpty() || it.label.lowercase().contains(q) || it.pkg.lowercase().contains(q)) }
    val sorted = when (Cfg.sort) {
        "name_desc" -> list.sortedByDescending { it.label.lowercase() }
        "new" -> list.sortedByDescending { it.installed }
        "old" -> list.sortedBy { it.installed }
        "custom" -> {
            val idx = Cfg.order.withIndex().associate { it.value to it.index }
            list.sortedWith(compareBy<Entry> { idx[it.pkg] ?: Int.MAX_VALUE }.thenBy { it.label.lowercase() })
        }
        "freq" -> list.sortedWith(compareByDescending<Entry> { Cfg.launches(it.pkg) }.thenBy { it.label.lowercase() })
        else -> list.sortedBy { it.label.lowercase() }
    }
    // папки стоят первыми, кроме своего порядка: там они на том месте, куда их поставили
    return if (Cfg.sort == "custom") sorted else sorted.sortedBy { if (it.isFolder) 0 else 1 }
}

private fun iconDp(): Dp = (when (Cfg.iconSize) { 3 -> 34f; 0 -> 52f; 2 -> 96f; else -> 72f } * Cfg.iconScale / 100f).dp
/** Отступ вокруг значка в плитке и зазор между плитками по настройке «Плотность». */
private fun tilePad(): Float = when (Cfg.gridGap) { 0 -> 2f; 2 -> 14f; else -> if (Cfg.iconSize == 3) 3f else 10f }
private fun tileGap(narrow: Boolean): Float = when (Cfg.gridGap) { 0 -> 0f; 2 -> if (narrow) 8f else 18f; else -> if (narrow) 3f else 10f }
/** Базовый размер подписи в сетке (sp, умножается на системный масштаб шрифта). На магнитолах (облегчённый режим) 13 sp: на 140% это ~18 px, как у системных значков. */
internal fun gridLabelSp(narrow: Boolean): Int = if (Cfg.iconSize == 3) 11 else if (narrow) (if (Lite.on) 13 else 12) else (labelSp() * 1.15f).toInt()
private fun labelSp() = when (Cfg.iconSize) { 3 -> 10; 0 -> 12; 2 -> 16; else -> 14 }
/** Минимальная ширина ячейки на узком экране (телефон) по выбранному размеру значков и масштабу. */
private fun narrowCell(): Float = ((when (Cfg.iconSize) { 3 -> 48f; 0 -> 62f; 2 -> 96f; else -> 78f }) * Cfg.iconScale / 100f).coerceAtLeast(34f)

/** Длительности фаз анимации перехода между столами (мс): «туда» (старый стол уезжает) и «обратно» (новый приезжает на место). У «куба» и
 * «параллакса» чуть дольше - так читается их объём; у обычного «сдвига» короче, он был таким и раньше (свайп пальцем). */
internal fun deskAnimDurations(style: String): Pair<Int, Int> = when (style) {
    "cube" -> 170 to 190
    "zoom" -> 150 to 170
    "fade" -> 140 to 160
    "parallax" -> 160 to 190
    else -> 120 to 150   // slide
}

/** Предельный размер значка в сетке: на низком широком экране (магнитола 1200x600) значки ужимаются так, чтобы строки помещались целиком, без обрезанной снизу. null = без ограничения. */
private val LocalIconCap = androidx.compose.runtime.compositionLocalOf<Dp?> { null }

@Composable
private fun AllApps(tick: Int, asHome: Boolean, onFullscreenChanged: () -> Unit) {
    val ctx = LocalContext.current
    val t = LocalTh.current
    val scope = rememberCoroutineScope()
    var apps by remember { mutableStateOf<List<Entry>>(AppsMem.list) }
    var loadedOnce by remember { mutableStateOf(AppsMem.list.isNotEmpty()) }
    var menuFor by remember { mutableStateOf<Entry?>(null) }
    // смена экрана (меню ↔ настройки) идёт через общую анимацию переходов (ScreenFx.kt)
    val screenV = remember { MotionVar<String>((ctx as? android.app.Activity)?.intent?.getStringExtra("screen") ?: "main", { (ctx as? HasFx)?.fx }, { if (it == "main") -1 else 1 }) }
    var screen: String by screenV
    var searching by remember { mutableStateOf(!(ctx as? android.app.Activity)?.intent?.getStringExtra("q").isNullOrBlank()) }
    // ушли с главного экрана (настройки и др.): при возврате поле поиска получает фокус, но экранная клавиатура сама не открывается (только по ОК или касанию)
    LaunchedEffect(screen) { if (screen != "main") SearchKb.suppressNext = true }
    var query by remember { mutableStateOf((ctx as? android.app.Activity)?.intent?.getStringExtra("q").orEmpty()) }
    var selectMode by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmDelete by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf<String?>(null) }
    var folderOpen by remember { mutableStateOf<String?>(null) }
    var folderRename by remember { mutableStateOf<String?>(null) }
    var folderAdd by remember { mutableStateOf<String?>(null) }
    var versionsFor by remember { mutableStateOf<Entry?>(null) }
    var updatesFor by remember { mutableStateOf<Entry?>(null) }
    var updatesAll by remember { mutableStateOf(false) }
    var memBusy by remember { mutableStateOf(false) }
    // кнопка микрофона: распознанный текст идёт в поиск
    VoiceHost { txt -> query = txt; searching = true }
    QuickActionsHost()
    // «Дом» открывает меню, которое уже живёт в фоне: настройки или поиск приходят запросом
    LaunchedEffect(NavReq.stamp) {
        if (NavReq.stamp > 0) {
            screen = NavReq.screen ?: "main"
            val q = NavReq.q
            if (!q.isNullOrBlank()) { query = q; searching = true }
            else if (NavReq.openSearch) { query = ""; searching = true }
            else if (NavReq.fromHome) { query = ""; searching = false; selectMode = false; selected = emptySet() }
        }
    }
    // нажатие на уведомление «Доступно обновлений»: сразу открываем окно «Обновления»
    LaunchedEffect(UpdOpen.requested) { if (UpdOpen.requested) { screen = "main"; if (Cfg.autoInstall) UpdOpen.autoStart = true; updatesAll = true; UpdOpen.requested = false } }
    // «Устанавливать автоматически»: при открытии программы (один раз за процесс), если расписание нашло обновления, окно «Обновления» открывается и ставит само; всё на виду
    LaunchedEffect(Unit) {
        if (Cfg.autoInstall && Cfg.autoUpd && Cfg.updFound > 0 && !UpdOpen.autoShown) { UpdOpen.autoShown = true; UpdOpen.autoStart = true; updatesAll = true }
    }
    SelfUpdHost()
    ReceiveHost()
    // перетаскивание: над какой плиткой палец (и в центре ли) и готова ли папка принять значок
    var dragHover by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var mergeReady by remember { mutableStateOf<String?>(null) }
    // Перетаскивание пальцем: значок «летит» под пальцем отдельным слоем (положение читается только при отрисовке, без перекомпоновки сетки),
    // раскладка при этом не меняется (подсказка про стрелки не вставляется над сеткой), прокрутка у края идёт плавно по кадрам.
    var dragging by remember { mutableStateOf(false) }
    var dragEntry by remember { mutableStateOf<Entry?>(null) }
    var dragXY by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val moveHintOn by remember { derivedStateOf { moving != null && !dragging } }
    val dragDensity = androidx.compose.ui.platform.LocalDensity.current.density
    val gridLc = remember { arrayOfNulls<LayoutCoordinates>(1) }   // живые координаты контейнера сетки: палец переводится из окна в сетку без оглядки на плитку
    // место курсора запоминается, чтобы после прокрутки и возвращения из программы оно не терялось
    // только пока программа жива (уход «Домой» и возврат): после выгрузки из памяти курсор снова на первом значке
    var lastFocus by remember { mutableStateOf(MenuMemory.init(ctx).focusPkg) }
    var gridHasFocus by remember { mutableStateOf(false) }
    var headerHasFocus by remember { mutableStateOf(false) }
    var stripHasFocus by remember { mutableStateOf(false) }
    var deskPickFor by remember { mutableStateOf<List<String>?>(null) }
    var deskMenu by remember { mutableStateOf(false) }
    // цель фокуса на новом столе при переходе краем сетки: строка и «пришли слева»; после любого переключения из сетки фокус возвращается в сетку
    var deskTarget by remember { mutableStateOf<Pair<Int, Boolean>?>(null) }
    var deskRefocus by remember { mutableStateOf(false) }
    var dragEdge by remember { mutableStateOf(0) }
    var dragOriginPage by remember { mutableStateOf(0) }
    val deskSlide = remember { androidx.compose.animation.core.Animatable(0f) }
    // ширина полосы столов в пикселях (сообщает сам Box через onSizeChanged): нужна, чтобы анимированный переход, запущенный не свайпом
    // (цифра, полоса столов, колесо мыши, край сетки пультом), знал, на сколько пикселей «уехать» за экран
    var deskBoxW by remember { mutableStateOf(0f) }
    val shiftHeld = remember { booleanArrayOf(false) }
    val rootFocus = remember { FocusRequester() }
    val reqs = remember { HashMap<String, FocusRequester>() }
    fun reqFor(p: String): FocusRequester = reqs.getOrPut(p) { FocusRequester() }
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val rvTileH = remember { mutableIntStateOf(0) }
    val rvCtl = remember { MenuRvCtl() }   // 16.0: сетка на RecyclerView (MenuRv.kt); при MenuRv.ON = false не используется
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var reload by remember { mutableIntStateOf(0) }
    val seenIconTick = remember { intArrayOf(Cfg.iconTick) }
    LaunchedEffect(tick, Cfg.iconTick, Cfg.listTick, reload) {
        // первый кадр рисуется сразу, список из кэша подставляется из фона, затем настоящая загрузка обновляет его
        if (apps.isEmpty()) {
            // кэш читается с обычным приоритетом: с фоновым на слабой приставке при запуске он ждал 4 с (пока главный поток и остальной запуск занимали процессор),
            // и первые секунды на экране было «0 приложений»; фоновым остаётся только настоящая загрузка ниже
            val cached = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { AppCache.load(ctx) }
            if (cached.isNotEmpty() && apps.isEmpty()) apps = cached
            Startup.mark("список из кэша: ${cached.size}")
        }
        val forced = seenIconTick[0] != Cfg.iconTick
        seenIconTick[0] = Cfg.iconTick
        val before = apps
        // загрузка в фоне с пониженным приоритетом: не мешает кадрам; готовые значки неизменившихся приложений берутся из прежнего списка
        val fresh = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) }
            loadApps(ctx, before, reuse = !forced).also { AppCache.save(ctx, it, force = forced) }
        }
        // при каждом возврате в меню список загружался заново и подменялся целиком: новые объекты и новые картинки перекомпоновывали и
        // перерисовывали все плитки разом (рывок на слабом железе). Если приложения те же (пакет, название, время обновления), остаётся прежний список.
        if (forced || !sameApps(apps, fresh)) {
            // во время установки приложений список не подменяется, пока пультом двигают курсор: ждём 2,5 с тишины (не больше 16 с);
            // плитки закреплены за именем пакета, поэтому после подмены курсор остаётся на том же значке
            var waited = 0
            while (!forced && System.currentTimeMillis() - AppsMem.lastKeyAt < 2500L && waited < 40) { kotlinx.coroutines.delay(400); waited++ }
            apps = fresh
        }
        Startup.mark("свежий список: ${fresh.size}")
        AppsMem.list = apps; AppsMem.stamp = System.currentTimeMillis()
        loadedOnce = true
    }
    LaunchedEffect(Unit) {
        // запоминаем, какие службы спецвозможностей включены (для автоматического восстановления после загрузки)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { AccessSync.sync(ctx) }
            runCatching {
                val cur = ctx.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
                if (cur != null && cur != ctx.packageName && cur != "android" && cur != Cfg.nativeHome) Cfg.changeNativeHome(cur)
            }
        }
        autoConnect(ctx)
        AccessSync.grantPermission(ctx)
        // с root один раз на версию программа компилируется в машинный код (меньше «холодных» рывков при прокрутке и первом показе)
        CompileBoost.runIfNeeded(ctx)
    }

    // выход из настроек: при выключенном меню (открыты с «Дома» пунктом «Настройки программы») - обратно на «Дом», а не в сетку выключенного меню
    val leaveSettings = { if (Cfg.menuOff && ctx is android.app.Activity) openHomeInstead(ctx) else screen = "main" }
    // «Назад»: из настроек - на главную страницу; из выбора - выйти из выбора; как главный экран - остаёмся на месте
    BackHandler(enabled = screen != "main" || asHome || searching || selectMode || (NavReq.fromHome && Cfg.homeModule)) {
        if (moving != null) moving = null
        else if (screen != "main") leaveSettings()
        else if (selectMode) { selectMode = false; selected = emptySet() }
        else if (searching) { searching = false; query = "" }
        else if (asHome) {
            // выход из меню на родной экран: без «Запоминать положение после выхода» следующее открытие начинается с начала
            if (!Cfg.rememberPos) { MenuMemory.clear(ctx); Desks.resetNav(); lastFocus = null; if (MenuRv.ON) rvCtl.view?.scrollToItem(0) else scope.launch { runCatching { if (Cfg.listMode) listState.scrollToItem(0) else gridState.scrollToItem(0) } } }
            runCatching { nativeHomeIntent(ctx)?.let { ctx.startActivity(it) } }
        }
        else if (NavReq.fromHome && Cfg.homeModule) goHome(ctx)
    }
    // зарегистрирован позже основного: при переносе значка «Назад» сначала отменяет перенос
    MoveBackHandler({ moving != null }) { moving = null }

    if (screen != "main") {
        androidx.compose.runtime.SideEffect { Desks.overrideActive = false }
        HalfUi { SettingsScreen(apps.sortedBy { it.label.lowercase() }, onBack = { leaveSettings() }, onFullscreenChanged = onFullscreenChanged) }
        return
    }

    @Suppress("UNUSED_VARIABLE") val dependsOn = Cfg.launchTick
    val items = remember(apps, Cfg.folders, Cfg.iconTick, Cfg.showHidden, Cfg.hidden) { withFolders(ctx, apps) }
    val allShown = remember(items, apps, query, Cfg.sort, Cfg.order, Cfg.showHidden, Cfg.hidden, Cfg.launchTick, Cfg.folders) {
        arrange(if (query.isBlank()) items else apps, query)
    }
    val allShownRef = androidx.compose.runtime.rememberUpdatedState(allShown)
    // «Несколько столов»: без вертикальной прокрутки, значки по страницам-столам (вместимость = столбцы x строки), остаток уходит на следующий стол;
    // поиск и режим списка показывают обычную прокручиваемую сетку
    val pagesMode = Desks.on && query.isBlank() && !Cfg.listMode
    val pagesList = remember(allShown, pagesMode, Desks.list, Desks.pins, Desks.cap, Desks.caps) {
        if (!pagesMode) emptyList() else {
            val tmpl = { n: Int -> ctx.getString(R.string.desk_default, n) }
            DeskLogic.layout(
                allShown.map { it.pkg }, Desks.list.map { it.id }, Desks.pins, if (Desks.cap > 0) Desks.cap else Int.MAX_VALUE / 4, Desks.MAX,
                capOf = if (Desks.cap > 0) ({ i: Int -> Desks.capTotal(i) }) else null,
            ).mapIndexed { i, (id, pk) -> DeskPage(id, tmpl(i + 1), pk, id < 0) }
        }
    }
    val pageIds = pagesList.map { it.id }
    val curPage = if (pagesMode) DeskLogic.indexOfId(pageIds, Desks.curId) else 0
    // номера страниц и признак «настройки стола действуют» для Cfg (столбцы, строки, размер значков стола)
    LaunchedEffect(pageIds) { Desks.pageIds = pageIds }
    androidx.compose.runtime.SideEffect { Desks.overrideActive = pagesMode }
    val shown = remember(allShown, pagesList, curPage, pagesMode, Desks.cfgs) {
        if (!pagesMode || pagesList.isEmpty()) allShown else {
            val set = pagesList[curPage].pkgs.toHashSet()
            val l = allShown.filter { it.pkg in set }
            // свой порядок значков на этом столе, если выбран
            when (Desks.cfgOf(curPage).sort) {
                "name" -> l.sortedBy { it.label.lowercase() }
                "new" -> l.sortedByDescending { it.installed }
                "freq" -> l.sortedWith(compareByDescending<Entry> { Cfg.launches(it.pkg) }.thenBy { it.label.lowercase() })
                "custom" -> { val ix = Cfg.order.withIndex().associate { it.value to it.index }; l.sortedWith(compareBy<Entry> { ix[it.pkg] ?: Int.MAX_VALUE }.thenBy { it.label.lowercase() }) }
                else -> l
            }
        }
    }
    val shownRef = androidx.compose.runtime.rememberUpdatedState(shown)
    val pageIdsRef = androidx.compose.runtime.rememberUpdatedState(pageIds)
    val pagesRef = androidx.compose.runtime.rememberUpdatedState(pagesMode && pagesList.size > 1)
    // текущий стол исчез (удалён, созданный сам при переполнении стал не нужен): первый стол
    LaunchedEffect(pageIds, pagesMode) { if (pagesMode && pageIds.isNotEmpty() && Desks.curId !in pageIds) Desks.switchTo(pageIds[0]) }
    // приложение удалено: его закрепление за столом не нужно
    LaunchedEffect(apps) { if (apps.size > 5) Desks.forget(Desks.pins.keys.filter { !it.startsWith("folder:") && apps.none { a -> a.pkg == it } }) }
    /**
     * Переключение стола по кругу: фокус из сетки возвращается в сетку (на нужную строку у края, если перешли краем).
     * При включённой «Анимации переходов» (Cfg.deskAnim) стол уезжает за экран выбранным стилем, данные меняются в момент, когда он
     * уже не виден, затем новый стол приезжает на место; выключенная анимация переключает без всякой задержки и движения (требование
     * владелицы: мгновенно, а не просто быстро). Анимация идёт с зафиксированным масштабом (DeskFullMotion), независимо от системной
     * настройки «Масштаб анимации» - так переход виден и у владелицы, и у любого пользователя с урезанным системным масштабом.
     */
    fun pageSwitch(dir: Int, target: Pair<Int, Boolean>? = null) {
        val ids = pageIdsRef.value
        if (ids.size < 2) return
        val refocusNow = gridHasFocus || target != null
        if (!Cfg.deskAnim) {
            deskTarget = target; deskRefocus = refocusNow; Desks.switchBy(dir, ids)
            scope.launch { deskSlide.snapTo(0f) }
            return
        }
        scope.launch {
            val w = deskBoxW.coerceAtLeast(1f)
            val sgn = if (dir > 0) -1f else 1f   // как при свайпе пальцем: dir=1 (вперёд) уезжает влево (-w), dir=-1 - вправо (+w)
            val (outMs, inMs) = deskAnimDurations(Cfg.deskAnimStyle)
            kotlinx.coroutines.withContext(DeskFullMotion) {
                deskSlide.animateTo(sgn * w, androidx.compose.animation.core.tween(outMs))
                deskTarget = target; deskRefocus = refocusNow; Desks.switchBy(dir, ids)
                deskSlide.snapTo(-sgn * w * 0.5f)
                deskSlide.animateTo(0f, androidx.compose.animation.core.tween(inMs))
            }
        }
    }
    /** Переключение на определённый стол (цифра 1-9, полоса столов внизу): направление анимации - к какому краю он относительно текущего. */
    fun switchDeskTo(id: Int) {
        if (id == Desks.curId) return
        val ids = pageIdsRef.value
        if (!Cfg.deskAnim || ids.size < 2) {
            Desks.switchTo(id)
            scope.launch { deskSlide.snapTo(0f) }
            return
        }
        val cur = ids.indexOf(Desks.curId).let { if (it < 0) 0 else it }
        val tgt = ids.indexOf(id)
        val dir = if (tgt in 0 until cur) -1 else 1
        scope.launch {
            val w = deskBoxW.coerceAtLeast(1f)
            val sgn = if (dir > 0) -1f else 1f
            val (outMs, inMs) = deskAnimDurations(Cfg.deskAnimStyle)
            kotlinx.coroutines.withContext(DeskFullMotion) {
                deskSlide.animateTo(sgn * w, androidx.compose.animation.core.tween(outMs))
                Desks.switchTo(id)
                deskSlide.snapTo(-sgn * w * 0.5f)
                deskSlide.animateTo(0f, androidx.compose.animation.core.tween(inMs))
            }
        }
    }
    val lite = Lite.on
    // сетка сообщает, сколько столбцов и строк она показывает при «Авто»: шаги счётчиков в настройках идут от этих чисел
    LaunchedEffect(Unit) {
        androidx.compose.runtime.snapshotFlow {
            val info = gridState.layoutInfo
            val vis = info.visibleItemsInfo
            if (vis.isEmpty() || Cfg.listMode || pagesRef.value) 0 to 0
            else {
                val y0 = vis.first().offset.y
                vis.takeWhile { it.offset.y == y0 }.size to vis.filter { it.offset.y + it.size.height <= info.viewportSize.height }.map { it.offset.y }.distinct().size
            }
        }.collect { (c, r) ->
            if (c > 0 && Cfg.columns == 0) Cfg.autoCols = c
            if (r > 0 && Cfg.gridRows == 0) Cfg.autoRows = r
        }
    }
    // на узком экране (телефон в портрете) шапка идёт двумя строками, значки мельче
    val narrow = isNarrow()
    // низкий широкий экран (магнитола 1200x600): отступы шапки меньше, чтобы осталось место под значки
    // две строки шапки только на телефоне в портрете; на всём остальном шапка одна и ужимается под ширину
    val twoRow = narrow && androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 420
    val shortWide = !narrow && androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 640
    val rootView = androidx.compose.ui.platform.LocalView.current
    /** Ставит курсор на запомненный значок (прокручивая к нему), а если его нет - на первый. */
    fun restoreFocus() {
        val list = shownRef.value
        // приложений по запросу нет, но есть карточки каталогов: курсор на первую из них
        if (list.isEmpty() && CatFocus.focusFirst()) return
        // та же плитка; если её уже нет (удалено, скрыто), ближайшая на прежнем месте; без запомненного фокуса первая
        val p = MenuMemoryLogic.focusTarget(list.map { it.pkg }, lastFocus, MenuMemory.focusIndex) ?: return
        val idx = list.indexOfFirst { it.pkg == p }
        if (MenuRv.ON) { rvCtl.view?.focusPkg(p); return }
        scope.launch {
            val visible = if (Cfg.listMode) listState.layoutInfo.visibleItemsInfo.any { it.key == p } else gridState.layoutInfo.visibleItemsInfo.any { it.key == p }
            if (!visible) runCatching { if (Cfg.listMode) listState.scrollToItem(idx) else gridState.scrollToItem(idx) }
            kotlinx.coroutines.delay(80)
            // два кадра: плитка должна быть размещена до фокуса (иначе встроенная прокрутка Compose падает «before parents are placed»)
            runCatching { androidx.compose.runtime.withFrameNanos { }; androidx.compose.runtime.withFrameNanos { } }
            runCatching { reqFor(p).requestFocus() }
        }
    }
    // прокрутка и фокус запоминаются и восстанавливаются при возврате из настроек, диалогов, папки, запущенного приложения и после пересоздания окна
    val scrollRestored = remember { booleanArrayOf(false) }
    LaunchedEffect(Unit) {
        if (MenuRv.ON) return@LaunchedEffect   // у сетки на RecyclerView прокрутка сообщается через MenuRvOps.scrolled
        androidx.compose.runtime.snapshotFlow {
            if (Cfg.listMode) listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
            else gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
        }.collect { (i, o) ->
            if (scrollRestored[0] && query.isBlank()) MenuMemory.setScroll(shownRef.value.getOrNull(i)?.pkg, i, o)
        }
    }
    LaunchedEffect(shown.isNotEmpty()) {
        if (shown.isNotEmpty()) {
            if (query.isBlank() && MenuMemory.hasScroll && !pagesMode) {
                val idx = MenuMemoryLogic.scrollIndex(shownRef.value.map { it.pkg }, MenuMemory.firstPkg, MenuMemory.firstIndex)
                val cur = if (MenuRv.ON) (rvCtl.view?.firstVisible() ?: 0) else if (Cfg.listMode) listState.firstVisibleItemIndex else gridState.firstVisibleItemIndex
                if (MenuMemoryLogic.needsScroll(true, idx, cur)) runCatching {
                    if (MenuRv.ON) rvCtl.view?.scrollToItem(idx, MenuMemory.firstOffset)
                    else if (Cfg.listMode) listState.scrollToItem(idx, MenuMemory.firstOffset) else gridState.scrollToItem(idx, MenuMemory.firstOffset)
                }
            }
            scrollRestored[0] = true
            kotlinx.coroutines.delay(250)
            runCatching { rootView.requestFocus() }
            restoreFocus()
        }
    }
    // после смены стола фокус ставится на плитку: у края (если перешли краем сетки), иначе на запомненную
    val deskSeen = remember { intArrayOf(Desks.curId) }
    LaunchedEffect(Desks.curId) {
        if (deskSeen[0] == Desks.curId) return@LaunchedEffect
        deskSeen[0] = Desks.curId
        lastFocus = MenuMemory.focusPkg
        val tgt = deskTarget
        val refocus = deskRefocus
        deskTarget = null; deskRefocus = false
        if (!refocus) return@LaunchedEffect
        kotlinx.coroutines.delay(120)
        val list = shownRef.value
        if (tgt != null && list.isNotEmpty()) {
            val vis = gridState.layoutInfo.visibleItemsInfo
            val f0 = vis.firstOrNull()
            val cn = if (MenuRv.ON) (rvCtl.view?.cols ?: 1) else if (f0 == null) 1 else vis.takeWhile { it.offset.y == f0.offset.y }.size.coerceAtLeast(1)
            val idx = DeskLogic.targetIndex(tgt.first, cn, list.size, tgt.second)
            val p = list[idx].pkg
            lastFocus = p
            if (MenuRv.ON) rvCtl.view?.focusPkg(p) else runCatching { reqFor(p).requestFocus() }
        } else restoreFocus()
    }
    // без чтения moving: перенос значка пальцем не перекомпонует тело экрана; moving проверяется в момент действия
    val noDialogsBase = menuFor == null && folderOpen == null && folderRename == null && folderAdd == null && versionsFor == null && updatesFor == null && !updatesAll && !confirmDelete
    // закрылось окно (действия, папка, обновления): курсор возвращается на запомненную плитку, если он был
    val dialogWasOpen = remember { booleanArrayOf(false) }
    LaunchedEffect(noDialogsBase) {
        if (noDialogsBase && dialogWasOpen[0] && lastFocus != null) { kotlinx.coroutines.delay(120); restoreFocus() }
        dialogWasOpen[0] = !noDialogsBase
    }
    // фокус потерян (например, значок с курсором ушёл за край при прокрутке): держим его на корне, чтобы первая стрелка вернула курсор на место
    LaunchedEffect(gridHasFocus, headerHasFocus, stripHasFocus, noDialogsBase) {
        if (!gridHasFocus && !headerHasFocus && !stripHasFocus && noDialogsBase && moving == null) {
            kotlinx.coroutines.delay(300)
            runCatching { rootFocus.requestFocus() }
        }
    }

    val selectedApps = apps.filter { it.pkg in selected }
    fun endSelect() { selectMode = false; selected = emptySet() }

    // свой порядок: значок перемещается стрелками пульта или касанием по новому месту
    fun saveOrder(list: List<String>) { Cfg.changeOrder(list + Cfg.order.filter { it !in list }) }
    fun startMove(e: Entry) {
        if (Cfg.sort != "custom") { saveOrder(allShownRef.value.map { it.pkg }); Cfg.changeSort("custom") }
        moving = e.pkg
    }
    fun colsNow(): Int {
        if (Cfg.listMode) return 1
        if (MenuRv.ON) return rvCtl.view?.cols ?: 1
        val vis = gridState.layoutInfo.visibleItemsInfo
        val first = vis.firstOrNull() ?: return 1
        return vis.takeWhile { it.offset.y == first.offset.y }.size.coerceAtLeast(1)
    }
    // «Назад» на пульте: курсор в сетке не в первом столбце своей строки - вернуть на первую плитку строки (просьба пользователя 4PDA, 19.11.2026).
    // Зарегистрирован позже основного «Назад» и потому срабатывает первым; условия исключают перенос, выбор, поиск, окна и режим списка.
    // 15.1 (плавность): условия «Назад» читаются в отдельной области композиции (LiveBackHandler), а не в теле экрана: раньше каждое перемещение курсора
    // (смена lastFocus) перекомпоновывало всё тело экрана «Меню» (на приставке X96 около 16-27 мс на нажатие). Номер плитки для возврата в строку считается
    // в момент нажатия «Назад».
    fun rowBackIdxNow(): Int =
        if (gridHasFocus && !Cfg.listMode && moving == null && !selectMode && !searching && !deskMenu && menuFor == null && folderOpen == null) {
            val lst = shownRef.value; val ci = lst.indexOfFirst { it.pkg == lastFocus }; val cn = colsNow()
            if (ci > 0 && cn > 1 && ci % cn != 0) ci - ci % cn else -1
        } else -1
    // 13.0 (просьба с 4PDA): следующее «Назад» (курсор уже на первой плитке своей строки или режим списка) ставит курсор на первую плитку списка и прокручивает к ней;
    // на самой первой плитке «Назад» работает как прежде. Зарегистрирован до «возврата в строку» и потому уступает ему.
    fun backStartNow(): Boolean {
        val startPkg = shownRef.value.firstOrNull()?.pkg
        return Cfg.backToStart && gridHasFocus && moving == null && !selectMode && !searching && !deskMenu && menuFor == null && folderOpen == null &&
            startPkg != null && lastFocus != null && lastFocus != startPkg && rowBackIdxNow() < 0
    }
    LiveBackHandler({ backStartNow() }) {
        val p = shownRef.value.firstOrNull()?.pkg
        if (p != null && MenuRv.ON) { rvCtl.view?.scrollToItem(0); rvCtl.view?.focusPkg(p) }
        else if (p != null) scope.launch {
            runCatching { if (Cfg.listMode) listState.scrollToItem(0) else gridState.scrollToItem(0) }
            runCatching { androidx.compose.runtime.withFrameNanos { }; androidx.compose.runtime.withFrameNanos { } }
            runCatching { reqFor(p).requestFocus() }
        }
    }
    LiveBackHandler({ rowBackIdxNow() >= 0 }) { shownRef.value.getOrNull(rowBackIdxNow())?.pkg?.let { p -> if (MenuRv.ON) rvCtl.view?.focusPkg(p) else runCatching { reqFor(p).requestFocus() } } }
    /** Плавно показывает плитку, только если она не видна целиком (прежний animateScrollToItem каждый раз выталкивал её к верху экрана: сетка «прыгала»). */
    // зафиксированный масштаб (DeskFullMotion): плавная автопрокрутка к фокусу на «Доме»/в меню не должна зависеть от системной
    // настройки «Масштаб анимации» - тот же приём, что у анимации столов выше (18.11.2026).
    suspend fun ensureVisible(index: Int) = kotlinx.coroutines.withContext(DeskFullMotion) {
        if (MenuRv.ON) { rvCtl.view?.ensureVisible(index); return@withContext }
        if (Cfg.listMode) {
            val info = listState.layoutInfo
            val it = info.visibleItemsInfo.firstOrNull { x -> x.index == index }
            if (it == null) { listState.animateScrollToItem(index); return@withContext }
            val vh = info.viewportSize.height
            val d = if (it.offset < 0) it.offset.toFloat() else if (it.offset + it.size > vh) (it.offset + it.size - vh).toFloat() else 0f
            if (d != 0f) listState.animateScrollBy(d)
        } else {
            val info = gridState.layoutInfo
            val it = info.visibleItemsInfo.firstOrNull { x -> x.index == index }
            if (it == null) { gridState.animateScrollToItem(index); return@withContext }
            val vh = info.viewportSize.height
            val d = if (it.offset.y < 0) it.offset.y.toFloat() else if (it.offset.y + it.size.height > vh) (it.offset.y + it.size.height - vh).toFloat() else 0f
            if (d != 0f) gridState.animateScrollBy(d)
        }
    }
    fun moveTo(pkg: String, newIndex: Int, follow: Boolean = true) {
        val list = shownRef.value.map { it.pkg }.toMutableList()
        val i = list.indexOf(pkg)
        if (i < 0) return
        val j = newIndex.coerceIn(0, list.lastIndex)
        if (i == j) return
        if (pagesRef.value || (Desks.on && !Cfg.listMode && query.isBlank())) {
            // на столах порядок общий: значок встаёт рядом с тем, на чьё место его двигают
            val g = allShownRef.value.map { it.pkg }.toMutableList()
            val target = list[j]
            g.remove(pkg)
            val ti = g.indexOf(target)
            g.add(if (j > i) ti + 1 else ti, pkg)
            saveOrder(g)
        } else {
            list.removeAt(i)
            list.add(j, pkg)
            saveOrder(list)
        }
        if (Cfg.sort != "custom") Cfg.changeSort("custom")
        // стрелки пульта ведут за плиткой, но только если она ушла за край; при перетаскивании пальцем сетка сама не прокручивается
        if (follow) scope.launch { runCatching { ensureVisible(j) } }
    }
    // перетаскивание пальцем или мышью: значок тянут по сетке. Короткая остановка у края плитки переставляет его на её место,
    // более долгая в центре плитки сливает: два значка становятся папкой, значок на папке попадает в неё
    // сортировка «свой порядок» включается при первой настоящей перестановке (в moveTo), а не в момент касания: пересортировка всех плиток в начале жеста давала задержку кадра
    fun dragBegin(e: Entry) { dragOriginPage = Desks.curId; dragEdge = 0; menuFor = null; dragHover = null; mergeReady = null; dragEntry = e; moving = e.pkg; dragging = true }
    /** Над какой плиткой палец (x, y в координатах сетки) и в центре ли она: центр сливает значки в папку, край переставляет. */
    fun hoverAt(pkg: String, x: Float, y: Float) {
        if (MenuRv.ON) {
            val vis = rvCtl.view?.visItems() ?: emptyList()
            val tgt = vis.firstOrNull { it.key != pkg && x >= it.x && x < it.x + it.w && y >= it.y && y < it.y + it.h }
            val nh = tgt?.let {
                val canMerge = shownRef.value.firstOrNull { e -> e.pkg == pkg }?.isFolder == false
                if (Cfg.listMode) it.key to (canMerge && kotlin.math.abs(y - (it.y + it.h / 2f)) < it.h * 0.22f)
                else it.key to (canMerge && kotlin.math.abs(x - (it.x + it.w / 2f)) / it.w < 0.3f)
            }
            if (dragHover != nh) dragHover = nh
        } else if (Cfg.listMode) {
            val info = listState.layoutInfo
            val tgt = info.visibleItemsInfo.firstOrNull { it.key != pkg && y >= it.offset && y < it.offset + it.size }
            val nh = tgt?.let {
                val canMerge = shownRef.value.firstOrNull { e -> e.pkg == pkg }?.isFolder == false
                (it.key as String) to (canMerge && kotlin.math.abs(y - (it.offset + it.size / 2f)) < it.size * 0.22f)
            }
            if (dragHover != nh) dragHover = nh
        } else {
            val info = gridState.layoutInfo
            val tgt = info.visibleItemsInfo.firstOrNull {
                it.key != pkg && x >= it.offset.x && x < it.offset.x + it.size.width && y >= it.offset.y && y < it.offset.y + it.size.height
            }
            val nh = tgt?.let {
                // середина плитки по ширине (значок можно бросить на иконку или подпись) - слияние, левый и правый край - вставка рядом
                val canMerge = shownRef.value.firstOrNull { e -> e.pkg == pkg }?.isFolder == false
                val dx = kotlin.math.abs(x - (it.offset.x + it.size.width / 2f)) / it.size.width
                (it.key as String) to (canMerge && dx < 0.3f)
            }
            if (dragHover != nh) dragHover = nh
        }
    }
    /** win: положение пальца в окне. Плитка, которую тянут, может уйти за экран (автопрокрутка) и не числиться среди видимых: от неё не зависим. */
    fun dragMove(pkg: String, win: androidx.compose.ui.geometry.Offset) {
        val c = gridLc[0]?.takeIf { it.isAttached } ?: return
        val p = c.windowToLocal(win)
        dragXY = p   // читается только в слое значка под пальцем: сетка не перекомпонуется
        if (pagesRef.value) {
            // палец у левого или правого края экрана дольше 0,8 с: переключение стола по кругу, значок остаётся под пальцем
            val ed = (48 * dragDensity).toInt()
            val de = if (p.x < ed) -1 else if (p.x > c.size.width - ed) 1 else 0
            if (de != dragEdge) dragEdge = de
        }
        hoverAt(pkg, p.x, p.y)
    }
    LaunchedEffect(dragEdge, dragging) {
        if (!dragging || dragEdge == 0) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(800)
            Desks.switchBy(dragEdge, pageIdsRef.value)
        }
    }
    // Короткая остановка над краем плитки переставляет значок (180 мс вместо 320: отклик быстрее), в центре через 450 мс сливает в папку.
    // Читается через snapshotFlow: смена плитки под пальцем не перекомпонует весь экран (раньше каждый переход на новую плитку = перерисовка всех плиток).
    LaunchedEffect(Unit) {
        androidx.compose.runtime.snapshotFlow { dragHover }.collectLatest { h ->
            mergeReady = null
            if (h == null) return@collectLatest
            val m = moving ?: return@collectLatest
            if (h.second) {
                kotlinx.coroutines.delay(450)
                mergeReady = h.first
            } else {
                kotlinx.coroutines.delay(180)
                moveTo(m, shownRef.value.indexOfFirst { it.pkg == h.first }, follow = false)
                dragHover = null
            }
        }
    }
    // Плавная автопрокрутка у верхнего и нижнего края: скорость растёт по мере приближения пальца к краю и считается по времени кадра
    // (раньше при каждом движении пальца сетка прыгала на 40 px, а когда палец замирал, останавливалась).
    LaunchedEffect(Unit) {
      androidx.compose.runtime.snapshotFlow { dragging }.collectLatest { on ->
        if (!on) return@collectLatest
        var last = 0L
        while (true) {
            val t = androidx.compose.runtime.withFrameNanos { it }
            val dt = if (last == 0L) 16_666_667L else (t - last).coerceAtMost(50_000_000L)
            last = t
            val h = (if (MenuRv.ON) (rvCtl.view?.viewportHeight ?: 0) else if (Cfg.listMode) listState.layoutInfo.viewportSize.height else gridState.layoutInfo.viewportSize.height).toFloat()
            if (h <= 0f) continue
            val zone = (h * 0.14f).coerceIn(56f * dragDensity / 2f, 240f)
            val y = dragXY.y
            val v = (if (y < zone) -(zone - y) / zone else if (y > h - zone) (y - (h - zone)) / zone else 0f).coerceIn(-1f, 1f)
            if (v != 0f) {
                val px = v * 450f * dragDensity * (dt / 1_000_000_000f)    // до 450 dp/с у самого края
                val moved = if (MenuRv.ON) (rvCtl.view?.scrollByPx(px) ?: 0f) else if (Cfg.listMode) listState.scrollBy(px) else gridState.scrollBy(px)
                // плитки сдвинулись под неподвижным пальцем: цель перестановки пересчитываем без новых касаний
                val mp = moving
                if (moved != 0f && mp != null) hoverAt(mp, dragXY.x, dragXY.y)
            }
        }
      }
    }
    fun mergeInto(src: String, target: String) {
        if (src.startsWith("folder:") || src == target) return
        if (target.startsWith("folder:")) {
            Cfg.addToFolder(target.removePrefix("folder:"), listOf(src))
            Toast.makeText(ctx, ctx.getString(R.string.folder_added, Cfg.folderById(target.removePrefix("folder:"))?.name.orEmpty()), Toast.LENGTH_SHORT).show()
        } else {
            val name = ctx.getString(R.string.folder_default, Cfg.folders.size + 1)
            val id = Cfg.createFolder(name, listOf(target, src), target)
            Toast.makeText(ctx, ctx.getString(R.string.folder_created, name), Toast.LENGTH_SHORT).show()
            folderRename = id
        }
    }
    fun endDrag() {
        val m = moving
        val target = mergeReady
        dragHover = null
        mergeReady = null
        dragging = false
        dragEntry = null
        moving = null
        dragEdge = 0
        // значок брошен на другом столе: закрепляется за ним; нет места, лишнее уходит на следующий стол
        if (m != null && target == null && pagesRef.value && Desks.curId != dragOriginPage) Desks.pin(listOf(m), Desks.curId) { n -> ctx.getString(R.string.desk_default, n) }
        if (m != null && target != null) {
            // папка остаётся на месте плитки, на которую бросили значок: для этого включается «свой порядок» (раньше он включался в начале жеста)
            if (Cfg.sort != "custom") { saveOrder(allShownRef.value.map { it.pkg }); Cfg.changeSort("custom") }
            mergeInto(m, target)
        }
    }
    val host = remember {
        object : HostOps {
            override fun openFolder(id: String) { folderOpen = id }
            override fun renameFolder(id: String) { folderRename = id }
            override fun addToFolder(id: String) { folderAdd = id }
            override fun openVersions(e: Entry) { versionsFor = e }
            override fun openUpdates(e: Entry) { updatesFor = e }
            override fun openDeskPick(e: Entry) { deskPickFor = listOf(e.pkg) }
        }
    }
    fun moveKey(pkg: String, key: androidx.compose.ui.input.key.Key): Boolean {
        val i = shown.indexOfFirst { it.pkg == pkg }
        return when (key) {
            androidx.compose.ui.input.key.Key.DirectionLeft -> { moveTo(pkg, i - 1); true }
            androidx.compose.ui.input.key.Key.DirectionRight -> { moveTo(pkg, i + 1); true }
            androidx.compose.ui.input.key.Key.DirectionUp -> { moveTo(pkg, i - colsNow()); true }
            androidx.compose.ui.input.key.Key.DirectionDown -> { moveTo(pkg, i + colsNow()); true }
            else -> false
        }
    }

    /** Края сетки: влево на первом столбце ведёт на предыдущий стол, вправо на последнем на следующий (по кругу), фокус на ближайшей по строке плитке. */
    fun deskEdgeKey(ev: androidx.compose.ui.input.key.KeyEvent): Boolean {
        if (!pagesRef.value || !Desks.edge || ev.type != KeyEventType.KeyDown || moving != null) return false
        val left = ev.key == Key.DirectionLeft
        if (!left && ev.key != Key.DirectionRight) return false
        val list = shownRef.value
        val i = list.indexOfFirst { it.pkg == lastFocus }
        val cols = colsNow()
        val dir = DeskLogic.edgeDir(i, cols, list.size, left)
        if (dir == 0) return false
        pageSwitch(dir, (i / cols) to (dir > 0))
        return true
    }
    /** Меню столов с пульта: долгое «ОК» на пустом столе, когда фокус нигде. */
    fun deskMenuKey(ev: androidx.compose.ui.input.key.KeyEvent): Boolean {
        if (ev.type != KeyEventType.KeyDown || !noDialogsBase || deskMenu || moving != null || searching || gridHasFocus || headerHasFocus) return false
        val ok = ev.key == Key.DirectionCenter || ev.key == Key.Enter
        if (ok && ev.nativeKeyEvent.repeatCount == 1 && !stripHasFocus && shownRef.value.isEmpty()) { OkGuard.arm(); deskMenu = true; return true }
        return false
    }
    /** Клавиши страниц, каналов и цветные кнопки пульта. */
    fun pageKey(ev: androidx.compose.ui.input.key.KeyEvent): Boolean {
        if (ev.key == Key.ShiftLeft || ev.key == Key.ShiftRight) shiftHeld[0] = ev.type == KeyEventType.KeyDown
        if (!pagesRef.value || ev.type != KeyEventType.KeyDown || !noDialogsBase || moving != null || searching) return false
        val dir = when {
            ev.key == Key.PageUp || ev.key == Key.ChannelUp || ev.key == Key.NavigatePrevious || ev.key == Key.ProgramYellow -> -1
            ev.key == Key.PageDown || ev.key == Key.ChannelDown || ev.key == Key.NavigateNext || ev.key == Key.ProgramBlue ||
                ev.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_FORWARD -> 1
            else -> 0
        }
        if (dir == 0) {
            // цифры 1-9 на пульте и на клавиатуре: стол с этим номером (если есть)
            val digit = when (ev.key) {
                Key.One, Key.NumPad1 -> 1; Key.Two, Key.NumPad2 -> 2; Key.Three, Key.NumPad3 -> 3; Key.Four, Key.NumPad4 -> 4; Key.Five, Key.NumPad5 -> 5
                Key.Six, Key.NumPad6 -> 6; Key.Seven, Key.NumPad7 -> 7; Key.Eight, Key.NumPad8 -> 8; Key.Nine, Key.NumPad9 -> 9
                else -> 0
            }
            val ids = pageIdsRef.value
            if (digit == 0 || digit > ids.size) return false
            if (ids[digit - 1] != Desks.curId) { deskTarget = null; deskRefocus = gridHasFocus; switchDeskTo(ids[digit - 1]) }
            return true
        }
        pageSwitch(dir)
        return true
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalHost provides host) {
    Column(
        Modifier.fillMaxSize().background(if (HomeStore.menuBg.type == "none") t.bg else Color.Transparent)
            .focusRequester(rootFocus).focusable()
            .onPreviewKeyEvent { ev -> deskMenuKey(ev) }
            .onPreviewKeyEvent { ev -> pageKey(ev) }
            .onPreviewKeyEvent { ev ->
                val nav = ev.key == Key.DirectionDown || ev.key == Key.DirectionUp || ev.key == Key.DirectionLeft || ev.key == Key.DirectionRight ||
                    ev.key == Key.DirectionCenter || ev.key == Key.Enter
                if (ev.type == KeyEventType.KeyDown && nav && noDialogsBase && moving == null && !gridHasFocus && !stripHasFocus && !CatFocus.hasFocus &&
                    (!headerHasFocus || ev.key == Key.DirectionDown)
                ) { restoreFocus(); true } else false
            }
            .padding(
                horizontal = if (narrow) 10.dp else if (shortWide) 20.dp else 32.dp,
                vertical = if (narrow) 10.dp else if (shortWide) 6.dp else if (pagesMode) 8.dp else 16.dp,
            ),
    ) {
        Column(Modifier.onFocusChanged { headerHasFocus = it.hasFocus }) {
        HalfUi {
        if (!Integrity.statusOk()) Text(stringResource(R.string.integrity_warn) + " [" + Integrity.why + "]", color = Color(0xFFF87171), fontSize = 13.sp, modifier = Modifier.padding(bottom = 4.dp))
        val leftButtons: @Composable () -> Unit = {
            // долгое нажатие «Дом» - уведомления
            if (Cfg.homeModule) HeaderTextButton(stringResource(R.string.home_btn), onLong = { TopUi.notifs.value = true }) { goHome(ctx) }
            HeaderTextButton(stringResource(R.string.restart)) { restartApp(ctx) }
            HeaderTextButton(stringResource(R.string.reset_icons)) {
                AppCache.clearIcons(ctx)
                Cfg.bumpIcons()
                Toast.makeText(ctx, ctx.getString(R.string.reset_icons_done), Toast.LENGTH_SHORT).show()
            }
            HeaderTextButton(
                stringResource(R.string.mem_clean), icon = HIcons.broom,
                onLong = { Toast.makeText(ctx, ctx.getString(R.string.mem_clean_tip), Toast.LENGTH_LONG).show() },
            ) {
                if (!memBusy) {
                    memBusy = true
                    scope.launch {
                        val r = MemoryCleaner.clean(ctx, false)
                        memBusy = false
                        if (r != null) Toast.makeText(
                            ctx,
                            if (r.count == 0) ctx.getString(R.string.mem_nothing)
                            else ctx.getString(if (r.soft) R.string.mem_done_soft else R.string.mem_done, r.count, r.freedMb),
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }
            }
            if (searching || query.isNotEmpty()) SearchBox(query, wide = !narrow) { query = it }
            else HeaderTextButton(stringResource(R.string.search_hint), icon = Icons.Outlined.Search) { searching = true }      // 20.0: поиск лупой, как просила владелица
        }
        val rightButtons: @Composable () -> Unit = {
            HeaderTextButton(if (Cfg.updFound > 0) stringResource(R.string.upd_badge, Cfg.updFound) else stringResource(R.string.upd_cell)) { updatesAll = true }
            HeaderTextButton(stringResource(R.string.settings), icon = Icons.Outlined.Settings) { screen = "settings" }
        }
        val headerButtons: @Composable () -> Unit = { leftButtons(); rightButtons() }
        if (twoRow) {
            // портрет: сверху «Приложения 128» и справа «Обновления» с шестерёнкой, под ними остальные кнопки в одну строку
            // ShrinkToFit: при трёхзначном счётчике на узком телефоне шестерёнка уезжала за край экрана
            ShrinkToFit(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TitleMenuBox({ deskMenu = true }) { Text(stringResource(R.string.header_title).uppercase(), fontSize = btnSp(19), color = t.sub, maxLines = 1, softWrap = false) }
                    Text(stringResource(R.string.count, allShown.size), fontSize = btnSp(19), color = Color(0xFF4ADE80), maxLines = 1)
                    Spacer(Modifier.weight(1f))
                    rightButtons()
                }
            }
            ShrinkToFit(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { leftButtons() }
            }
        } else {
            ShrinkToFit(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TitleMenuBox({ deskMenu = true }) { Text(stringResource(R.string.header_title).uppercase(), fontSize = btnSp(19), color = t.sub, maxLines = 1, softWrap = false) }
                    Text(if (allShown.isEmpty() && !loadedOnce) "…" else stringResource(R.string.count, allShown.size), fontSize = btnSp(19), color = Color(0xFF4ADE80), maxLines = 1, modifier = Modifier.padding(start = 6.dp))
                        Spacer(Modifier.weight(1f))
                    headerButtons()
                }
            }
        }
        // подсказка про стрелки нужна режиму «Переместить» с пульта; при перетаскивании пальцем она не вставляется над сеткой:
        // иначе вся сетка сдвигалась вниз на несколько строк в момент касания и возвращалась обратно при отпускании (главная причина «дёргания»)
        if (moveHintOn) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.move_hint), color = t.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                Chip(stringResource(R.string.sel_done), true) { moving = null }
            }
        } else if (selectMode) {
            // панель выбора: пакетные действия над отмеченными значками
            // кнопки переносятся на следующую строку: в портрете телефона «Скрыть» и остальные не уходят за край экрана
            androidx.compose.foundation.layout.FlowRow(
                Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.selected_n, selected.size), color = t.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 6.dp))
                Chip(stringResource(R.string.sel_all), false) { selected = shown.map { it.pkg }.toSet() }
                Chip(stringResource(R.string.sel_none), false) { selected = emptySet() }
                Chip(stringResource(R.string.sel_delete, selected.size), false) { if (selected.isNotEmpty()) confirmDelete = true }
                Chip(stringResource(R.string.hide), false) { selectedApps.forEach { if (!Cfg.isHidden(it.pkg)) Cfg.toggleHidden(it.pkg) }; endSelect() }
                if (Desks.on) Chip(stringResource(R.string.desk_to), false) { if (selected.isNotEmpty()) { deskPickFor = selected.toList(); endSelect() } }
                Chip(stringResource(R.string.stop), false) {
                    scope.launch {
                        selectedApps.forEach {
                            if (Adb.isConnected) Actions.forceStop(it.pkg)
                            else runCatching { (ctx.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager).killBackgroundProcesses(it.pkg) }
                        }
                        Toast.makeText(ctx, ctx.getString(R.string.stopped_n, selectedApps.size), Toast.LENGTH_SHORT).show()
                        endSelect()
                    }
                }
                Chip(stringResource(R.string.sel_done), true) { endSelect() }
            }
        } else {
            // строки подсказки под заголовком больше нет: место отдано списку значков
            Spacer(Modifier.height(if (shortWide) 2.dp else 6.dp))
        }
        }
        }
        val openApp: (Entry) -> Unit = openApp@{ e ->
            if (e.isFolder) { folderOpen = e.folderId; return@openApp }
            val go = {
                Cfg.countLaunch(e.pkg)
                val toHome = Cfg.returnTo == "home"
                // «Назад» из запущенной программы ведёт туда, куда выбрано: родной экран кладём под программу
                if (toHome && asHome) runCatching { nativeHomeIntent(ctx)?.let { ctx.startActivity(it) } }
                runCatching { ctx.startActivity(e.launch) }.onFailure {
                    Toast.makeText(ctx, ctx.getString(R.string.cant_open), Toast.LENGTH_SHORT).show()
                }
                if (toHome && !asHome) (ctx as? android.app.Activity)?.let { a ->
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ a.moveTaskToBack(true) }, 300)
                }
            }
            Parental.guard(ctx, e.pkg, e.label, go)
        }
        val toggleSel: (Entry) -> Unit = { e -> if (!e.isFolder) selected = if (e.pkg in selected) selected - e.pkg else selected + e.pkg }
        val startSel: (Entry) -> Unit = { e -> if (!e.isFolder) { selectMode = true; selected = selected + e.pkg } }
        // Обработчики плиток читаются через rememberUpdatedState: их объекты не меняются при перекомпозиции экрана,
        // поэтому плитки не перерисовываются, пока их собственные состояния те же (раньше любая смена состояния перекомпоновывала все видимые плитки).
        val opsRef = androidx.compose.runtime.rememberUpdatedState(TileOps(
            click = { e -> if (moving != null) { if (moving != e.pkg) moveTo(moving!!, shown.indexOfFirst { it.pkg == e.pkg }) else moving = null } else if (selectMode) toggleSel(e) else openApp(e) },
            long = { e -> if (moving != null) { moving = null } else if (selectMode) toggleSel(e) else menuFor = e },
            startSel = { e -> startSel(e) }, startMove = { e -> startMove(e) }, moveKey = { p, k -> moveKey(p, k) },
            dragBegin = { e -> dragBegin(e) }, dragMove = { p, o -> dragMove(p, o) }, dragEnd = { endDrag() },
            closeMenu = { menuFor = null; Conn.refresh() }, focused = { p -> lastFocus = p; MenuMemory.setFocus(p, shownRef.value.indexOfFirst { it.pkg == p }) },
        ))
        // 16.0: сетка на RecyclerView. Состояния выбора, переноса и фокуса читаются в своей маленькой области (MenuRvSync), меню действий плитки
        // показывается здесь (раньше изнутри плитки Compose), события сетки идут через стабильный объект операций.
        val rvOpsCur = androidx.compose.runtime.rememberUpdatedState(MenuRvOps(
            click = { e -> opsRef.value.click(e) }, long = { e -> opsRef.value.long(e) },
            moveKey = { p, code -> opsRef.value.moveKey(p, androidx.compose.ui.input.key.Key(code)) },
            dragBegin = { e -> opsRef.value.dragBegin(e) }, dragMove = { p, o -> opsRef.value.dragMove(p, o) }, dragEnd = { opsRef.value.dragEnd() },
            focused = { p -> opsRef.value.focused(p) },
            gridFocus = { gridHasFocus = it },
            preKey = { nev -> val cev = androidx.compose.ui.input.key.KeyEvent(nev); deskMenuKey(cev) || pageKey(cev) || deskEdgeKey(cev) },
            scrolled = { i, o -> if (scrollRestored[0] && query.isBlank()) MenuMemory.setScroll(shownRef.value.getOrNull(i)?.pkg, i, o) },
            layoutInfo = { c, r, th, _ ->
                if (c > 0 && Cfg.columns == 0) Cfg.autoCols = c
                if (r > 0 && Cfg.gridRows == 0) Cfg.autoRows = r
                if (th > 0) rvTileH.intValue = th
            },
            sound = { v -> ClickSound.play(v) },
        ))
        val rvOps = remember {
            MenuRvOps(
                click = { e -> rvOpsCur.value.click(e) }, long = { e -> rvOpsCur.value.long(e) }, moveKey = { p, c -> rvOpsCur.value.moveKey(p, c) },
                dragBegin = { e -> rvOpsCur.value.dragBegin(e) }, dragMove = { p, o -> rvOpsCur.value.dragMove(p, o) }, dragEnd = { rvOpsCur.value.dragEnd() },
                focused = { p -> rvOpsCur.value.focused(p) }, gridFocus = { b -> rvOpsCur.value.gridFocus(b) }, preKey = { k -> rvOpsCur.value.preKey(k) },
                scrolled = { i, o -> rvOpsCur.value.scrolled(i, o) }, layoutInfo = { a, b, c, d -> rvOpsCur.value.layoutInfo(a, b, c, d) },
                sound = { v -> rvOpsCur.value.sound(v) },
            )
        }
        if (MenuRv.ON) {
            MenuRvSync(rvCtl) { MenuRvSnapshot(selectMode, selected, moving, mergeReady, dragging, if (!gridHasFocus) lastFocus else null) }
            menuFor?.let { e ->
                HalfUi {
                    if (e.isFolder) FolderMenu(e.folderId) { menuFor = null; Conn.refresh() }
                    else AppMenu(
                        e, hidden = Cfg.isHidden(e.pkg), onToggleHide = { Cfg.toggleHidden(e.pkg) },
                        onSelect = { startSel(e) }, onMove = { startMove(e) }, onClose = { menuFor = null; Conn.refresh() },
                    )
                }
            }
        }
        val tileFor: @Composable (Entry, Boolean) -> Unit = { e, listRow ->
            val pkg = e.pkg
            // шесть признаков одним производным состоянием (раньше шесть derivedStateOf на каждую плитку)
            val bits by remember(pkg) {
                derivedStateOf {
                    (if (menuFor?.pkg == pkg) 1 else 0) or (if (pkg in selected) 2 else 0) or (if (moving == pkg) 4 else 0) or
                        (if (mergeReady == pkg) 8 else 0) or (if (dragging && moving == pkg) 16 else 0) or (if (!gridHasFocus && pkg == lastFocus) 32 else 0)   // gridHasFocus первым: пока фокус в сетке, lastFocus не читается и ходьба курсора не пересчитывает признаки всех плиток (15.1)
                }
            }
            val menuOpen = bits and 1 != 0
            val isSel = bits and 2 != 0
            val isMov = bits and 4 != 0
            val isMerge = bits and 8 != 0
            val isGhost = bits and 16 != 0
            val isMarked = bits and 32 != 0
            val cClick = remember(e) { { opsRef.value.click(e) } }
            val cLong = remember(e) { { opsRef.value.long(e) } }
            val cSel = remember(e) { { opsRef.value.startSel(e) } }
            val cMove = remember(e) { { opsRef.value.startMove(e) } }
            val cKey = remember(e) { { k: androidx.compose.ui.input.key.Key -> opsRef.value.moveKey(pkg, k) } }
            val cDragBegin = remember(e) { { opsRef.value.dragBegin(e) } }
            val cDragMove = remember(e) { { o: androidx.compose.ui.geometry.Offset -> opsRef.value.dragMove(pkg, o) } }
            val cDragEnd = remember(e) { { opsRef.value.dragEnd() } }
            val cClose = remember(e) { { opsRef.value.closeMenu() } }
            val cFocused = remember(e) { { opsRef.value.focused(pkg) } }
            AppTile(
                e, listRow, menuOpen, reqFor(pkg),
                selectMode, isSel, isMov,
                cClick, cLong, cSel, cMove, cKey, cDragBegin, cDragMove, cDragEnd, cClose,
                onFocused = cFocused, marked = isMarked, merge = isMerge,
                ghostActive = isGhost,
            )
        }
        folderOpen?.let { id -> HalfUi { FolderDialog(id, apps, menuFor, { menuFor = it }, openApp) { folderOpen = null; menuFor = null } } }
        val searchCat = query.trim().length >= 2
        androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
        // приложений по запросу нет, а каталоги ищутся: пустую полосу не показываем, карточки занимают весь экран
        Box(
            (if (searchCat && shown.isEmpty()) Modifier else Modifier.weight(if (searchCat) 0.36f else 1f))
                .onSizeChanged { deskBoxW = it.width.toFloat() }
                // пять стилей анимации перехода между столами (настройка «Анимация переходов»): один Animatable (deskSlide, в пикселях
                // от -ширины до +ширины) ведёт все стили - во время живого свайпа пальцем он совпадает с положением пальца, поэтому
                // стиль виден уже при перетаскивании, а не только после отпускания. «Сдвиг» и «параллакс» двигают сам стол, у «зума» и
                // «растворения» не двигают, у «куба» лёгкий поворот по Y с перспективой (cameraDistance). Тяжёлых 3D-эффектов нет - все
                // пять дают нагрузку не больше обычного перехода, чтобы не лагать на слабых приставках.
                .graphicsLayer { motionStyle(deskSlide.value, size.width.coerceAtLeast(1f), Cfg.deskAnimStyle) }   // общий набор стилей (ScreenFx.kt)
                .then(if (pagesMode && Desks.cfgOf(curPage).bg != 0L) Modifier.background(Color(Desks.cfgOf(curPage).bg.toInt())) else Modifier)
                .pointerInput(Unit) {
                    // свайп влево и вправо по сетке: стол сдвигается за пальцем и переключается по кругу; вертикальные жесты и перетаскивание значков не трогаем
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        if (!pagesRef.value) return@awaitEachGesture
                        val slop = viewConfiguration.touchSlop
                        var dx = 0f; var dy = 0f; var decided = false; var horizontal = false
                        while (true) {
                            val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) break
                            val d = ch.positionChange()
                            dx += d.x; dy += d.y
                            if (!decided) {
                                if (kotlin.math.abs(dx) > slop && kotlin.math.abs(dx) > 1.5f * kotlin.math.abs(dy)) { decided = true; horizontal = true }
                                else if (kotlin.math.abs(dy) > slop) { decided = true; horizontal = false }
                            }
                            if (decided && !horizontal) break
                            if (horizontal) {
                                if (dragging || moving != null) { horizontal = false; break }
                                ch.consume()
                                val v = dx
                                scope.launch { deskSlide.snapTo(v) }
                            }
                        }
                        if (horizontal) {
                            val w = size.width.toFloat()
                            val th = w * 0.2f
                            val dir = if (dx < -th) 1 else if (dx > th) -1 else 0
                            // жест не дотянул до порога: плавно возвращаем стол пальца на место (не переключение, поэтому не через pageSwitch);
                            // с зафиксированным масштабом - иначе при урезанном системном масштабе стол у владелицы просто «прыгал» бы обратно
                            if (dir == 0) scope.launch { kotlinx.coroutines.withContext(DeskFullMotion) { deskSlide.animateTo(0f, androidx.compose.animation.core.tween(120)) } }
                            // дотянул: ту же анимацию (продолжение уже начатого пальцем сдвига до конца и переключение) делает pageSwitch -
                            // один источник анимации для свайпа, пульта, цифр, полосы столов и колеса мыши
                            else pageSwitch(dir)
                        }
                    }
                }
                .pointerInput(Unit) {
                    // долгий тап на пустом месте (значки забирают свои касания): меню столов
                    detectTapGestures(onLongPress = { if (!dragging && moving == null) deskMenu = true })
                }
                .pointerInput(Unit) {
                    // правая кнопка мыши на пустом месте: меню столов
                    awaitPointerEventScope {
                        while (true) {
                            val ev = awaitPointerEvent()
                            if (ev.type == androidx.compose.ui.input.pointer.PointerEventType.Press && ev.buttons.isSecondaryPressed && ev.changes.all { !it.isConsumed }) {
                                deskMenu = true
                                ev.changes.forEach { it.consume() }
                            }
                        }
                    }
                }
                .pointerInput(Unit) {
                    // мышь: колесо с Shift или горизонтальное колесо переключает столы
                    var last = 0L
                    awaitPointerEventScope {
                        while (true) {
                            val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                            if (ev.type == androidx.compose.ui.input.pointer.PointerEventType.Scroll && pagesRef.value) {
                                val sd = ev.changes.first().scrollDelta
                                val dxs = if (kotlin.math.abs(sd.x) > 0.01f) sd.x else if (shiftHeld[0]) sd.y else 0f
                                if (dxs != 0f) {
                                    val now = android.os.SystemClock.uptimeMillis()
                                    if (now - last > 250) { last = now; pageSwitch(if (dxs > 0) 1 else -1) }
                                    ev.changes.forEach { it.consume() }
                                }
                            }
                        }
                    }
                },
        ) {
        if (shown.isEmpty()) {
            if (!searchCat && (loadedOnce || query.isNotBlank())) Text(stringResource(if (pagesMode && allShown.isNotEmpty()) R.string.desk_empty else R.string.nothing_found), color = t.sub, fontSize = 16.sp, modifier = Modifier.padding(top = 24.dp))
            else if (!searchCat) Text(stringResource(R.string.loading_apps), color = t.sub, fontSize = 16.sp, modifier = Modifier.padding(top = 24.dp))
        } else if (Cfg.listMode) UiScale.GridUnscale {
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().onGloballyPositioned { gridLc[0] = it }) {
            if (MenuRv.ON) MenuRvArea(shown, true, narrow, pagesMode, 10f, ScrollbarMath.RESERVE_DP, null, null, null, true, rvOps, rvCtl)
            else LazyColumn(Modifier.fillMaxSize().verticalScrollbar(listState).onFocusChanged { gridHasFocus = it.hasFocus }, state = listState, contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 8.dp, end = 8.dp + ScrollbarMath.RESERVE_DP.dp, top = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // 18.11.2026: animateItem - встроенная анимация LazyList, своего withContext не принимает (вызов animateTo внутри неё не наш),
                // переписывать перестановку плиток вручную рискованно (центральный механизм списка/сетки) - полагаемся на AnimScale.forceFull() (Desks.kt)
                items(shown, key = { it.pkg }) { e -> Box(if (lite) Modifier else Modifier.animateItem(fadeInSpec = null, placementSpec = spring(stiffness = Spring.StiffnessMedium, visibilityThreshold = IntOffset.VisibilityThreshold), fadeOutSpec = null)) { tileFor(e, true) } }
            }
            DragGhostHost({ dragging }, { dragEntry }) { dragXY }
            }
        } else UiScale.GridUnscale { androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { gridLc[0] = it }) {
            // Правила сетки (все настройки работают вместе и не отменяют друг друга):
            //  • «Размер значков» и «Масштаб» задают размер значка (размер x масштаб) и ширину ячейки при авто-столбцах;
            //  • «Столбцы» задают число столбцов, значок при этом не шире своей ячейки;
            //  • «Строки» задают число строк, значок такой, чтобы все строки поместились по высоте;
            //  • «Плотность» меняет только отступы и зазоры.
            // на столах поля сетки сверху и снизу меньше: строка значков лишней не пропадает
            val vPad = if (pagesMode) 3f else 10f
            val h = maxHeight.value - 2 * vPad
            // на столах прокрутки нет: места под полосу прокрутки справа не оставляем
            val reserve = if (pagesMode) 0f else ScrollbarMath.RESERVE_DP
            val fs = androidx.compose.ui.platform.LocalDensity.current.fontScale
            val lbEst = gridLabelSp(narrow)
            // высота плитки без значка: поля + зазор + две строки подписи
            val over = 2 * tilePad() + (if (Cfg.showLabels) (if (Cfg.gridGap == 0 || Cfg.iconSize == 3) 2f else 6f) + 2 * lbEst * fs * 1.32f else 0f)
            val gv = tileGap(narrow)
            val padH = if (narrow) 2f else 8f
            val capRows: Float? = if (Cfg.gridRows > 0) ((h - (Cfg.gridRows - 1) * gv) / Cfg.gridRows - over).coerceAtLeast(20f) else null
            val capCols: Float? = if (Cfg.columns > 0) (((ScrollbarMath.contentWidth(maxWidth.value, padH, reserve) - (Cfg.columns - 1) * gv) / Cfg.columns) - 2 * tilePad()).coerceAtLeast(20f) else null
            val cap: Dp? = listOfNotNull(capRows, capCols).minOrNull()?.dp
            val minCell: Dp = if (narrow) narrowCell().dp
                else ((if (Cfg.iconSize == 3) 76f else if (Cfg.iconSize == 0) 110f else if (Cfg.iconSize == 2) 190f else 150f) * Cfg.iconScale / 100f).coerceAtLeast(34f).dp
            // параметры подписи под значком (в px): ширина ячейки считается так же, как у сетки (Fixed или Adaptive). Подписи раскладываются заранее в фоне
            // (LabelCache), плитка только рисует готовую раскладку: Compose Text в плитке измерял текст прямо в кадре (стеки 60-165 мс в журнале магнитолы)
            val dn = androidx.compose.ui.platform.LocalDensity.current
            val dm = androidx.compose.ui.platform.LocalContext.current.resources.displayMetrics
            val denseOn = DenseGrid.on
            // плотная сетка (магнитолы): столбцы и строки считаются из размера экрана (7% ширины x 19,6% высоты), см. GridMetrics
            val sizeFactor = (when (Cfg.iconSize) { 3 -> 34f; 0 -> 52f; 2 -> 96f; else -> 72f } / 72f) * Cfg.iconScale / 100f
            val dense: GridMetrics.Dense? = if (!denseOn) null else with(dn) {
                val availPx = (maxWidth.roundToPx() - 2 * (if (narrow) 2.dp else 8.dp).roundToPx() - reserve.dp.roundToPx()).toFloat()
                GridMetrics.dense(
                    dm.widthPixels.toFloat(), dm.heightPixels.toFloat(), availPx, (maxHeight.toPx() - (2 * vPad).dp.toPx()), dn.density,
                    gridLabelSp(narrow).sp.toPx(), if (Cfg.iconSize == 3) 1 else 2, sizeFactor, Cfg.columns, Cfg.gridRows, 2.dp.toPx(), GridMetrics.gapFactor(Cfg.gridGap), GridMetrics.minGapDp(Cfg.gridGap) * dn.density,
                )
            }
            val denseSpec: DenseSpec? = dense?.let { with(dn) { DenseSpec(it.platePx.toDp(), it.iconPx.toDp(), it.labelGapPx.toDp(), 2.dp) } }
            val labelSpec = remember(maxWidth, maxHeight, Cfg.columns, Cfg.gridRows, Cfg.iconSize, Cfg.iconScale, Cfg.gridGap, narrow, dn.density, dn.fontScale, Lite.mode, denseOn) {
                with(dn) {
                    if (dense != null) LabelSpec(gridLabelSp(narrow).sp.toPx(), dense.cellPx, 2.dp.toPx(), if (Cfg.iconSize == 3) 1 else 2, dense.cols)
                    else {
                        val avail = (maxWidth.roundToPx() - 2 * (if (narrow) 2.dp else 8.dp).roundToPx() - reserve.dp.roundToPx())
                        val gap = tileGap(narrow).dp.roundToPx()
                        val cnt = if (Cfg.columns > 0) Cfg.columns else if (narrow && Cfg.iconSize == 3) 5 else maxOf((avail + gap) / (minCell.roundToPx() + gap), 1)
                        val slot = (avail - gap * (cnt - 1)) / cnt
                        LabelSpec(gridLabelSp(narrow).sp.toPx(), slot.toFloat(), tilePad().dp.toPx(), if (Cfg.iconSize == 3) 1 else 2, cnt)
                    }
                }
            }
            // после списка приложений раскладка всех подписей готовится в фоне с пониженным приоритетом
            LaunchedEffect(labelSpec, shown, Cfg.showLabels, dense) {
                if (!Cfg.showLabels) return@LaunchedEffect
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) }
                    val t0 = System.nanoTime()
                    for (e in shown) LabelCache.get(e.label, labelSpec)
                    // выступ в зазор получают только подписи, которым соседи в строке оставляют место (между подписями соседей всегда есть зазор)
                    val fresh = LabelCache.solveAll(shown.map { it.label }, labelSpec)
                    for ((k, v) in fresh) LabelCache.getWith(k.removeSuffix("|" + labelSpec.key), labelSpec, v)
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { LabelCache.publish(labelSpec, fresh) }
                }
            }
            // высота плитки берётся из настоящей раскладки сетки
            var measuredTileH by remember { mutableIntStateOf(0) }
            val tileHNow = if (MenuRv.ON) rvTileH.intValue else measuredTileH
            LaunchedEffect(Unit) {
                androidx.compose.runtime.snapshotFlow { gridState.layoutInfo.visibleItemsInfo.firstOrNull()?.size?.height ?: 0 }.collect { if (it > 0) measuredTileH = it }
            }
            val gapPx = if (dense != null) dense.gapYPx else with(dn) { tileGap(narrow).dp.toPx() }
            val colsN = labelSpec.cols.coerceAtLeast(1)
            if (pagesMode) {
                // вместимость стола = столбцы x строки; строк при «Авто» столько, сколько помещается по высоте
                val availPx = with(dn) { maxHeight.toPx() - (2 * vPad).dp.toPx() }
                val rowsN = if (Cfg.gridRows > 0) Cfg.gridRows
                else if (tileHNow > 0) kotlin.math.floor(((availPx + gapPx) / (tileHNow + gapPx)).toDouble()).toInt().coerceAtLeast(1)
                else if (dense != null) dense.rows else {
                    val slotDp = labelSpec.slotPx / dn.density
                    val iconEst = minOf(cap?.value ?: iconDp().value, slotDp - 2 * tilePad()).coerceAtLeast(20f)
                    kotlin.math.floor(((h + gv) / (iconEst + over + gv)).toDouble()).toInt().coerceAtLeast(1)
                }
                val capNow = colsN * rowsN
                LaunchedEffect(capNow, curPage) { Desks.updateCap(curPage, capNow) }
            }
            CompositionLocalProvider(LocalIconCap provides cap, LocalLabelSpec provides labelSpec, LocalDense provides denseSpec) {
            if (MenuRv.ON) MenuRvArea(
                shown, false, narrow, pagesMode, vPad, reserve, labelSpec, dense, cap,
                !pagesMode || (curPage == pagesList.lastIndex && Desks.cap > 0 && shown.size > Desks.cap), rvOps, rvCtl,
            )
            else LazyVerticalGrid(
                columns = if (dense != null) GridCells.Fixed(dense.cols) else if (Cfg.columns > 0) GridCells.Fixed(Cfg.columns) else if (narrow && Cfg.iconSize == 3) GridCells.Fixed(5) else GridCells.Adaptive(minCell),
                modifier = Modifier.fillMaxSize().then(if (pagesMode) Modifier else Modifier.verticalScrollbar(gridState)).onFocusChanged { gridHasFocus = it.hasFocus }.onPreviewKeyEvent { ev -> deskEdgeKey(ev) },
                state = gridState,
                userScrollEnabled = !pagesMode || (curPage == pagesList.lastIndex && Desks.cap > 0 && shown.size > Desks.cap),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = if (narrow) 2.dp else 8.dp, end = (if (narrow) 2.dp else 8.dp) + reserve.dp, top = vPad.dp, bottom = vPad.dp),
                horizontalArrangement = Arrangement.spacedBy(if (dense != null) 0.dp else tileGap(narrow).dp),
                verticalArrangement = Arrangement.spacedBy(if (dense != null) with(dn) { dense.gapYPx.toDp() } else tileGap(narrow).dp),
            ) {
                // 18.11.2026: то же самое, что в LazyColumn выше - полагаемся на AnimScale.forceFull() (Desks.kt)
                items(shown, key = { it.pkg }) { e -> Box(if (lite) Modifier else Modifier.animateItem(fadeInSpec = null, placementSpec = spring(stiffness = Spring.StiffnessMedium, visibilityThreshold = IntOffset.VisibilityThreshold), fadeOutSpec = null)) { tileFor(e, false) } }
            }
            DragGhostHost({ dragging }, { dragEntry }) { dragXY }
            }
        } }
        }
        // полоса столов внизу под сеткой (только когда столов больше одного); на телефоне над системной навигацией
        if (pagesMode && pagesList.size > 1) HalfUi {
            DeskStrip(
                pagesList, curPage, onSelect = { i -> pageIdsRef.value.getOrNull(i)?.let { switchDeskTo(it) } }, onStep = { pageSwitch(it) }, onFocus = { stripHasFocus = it },
                modifier = if (narrow) Modifier.navigationBarsPadding() else Modifier,
            )
        }
        if (searchCat) CatalogResults(query, Modifier.weight(0.64f).fillMaxWidth())
        }
    }
    }

    val topOnScreen = rememberOnScreen()
    if (topOnScreen && TopUi.notifs.value) NotificationsDialog { TopUi.notifs.value = false }
    if (topOnScreen && TopUi.hdmi.value) HdmiDialog { TopUi.hdmi.value = false }
    TopUi.appAct.value?.let { p -> if (topOnScreen) AppActionDialog(p) { TopUi.appAct.value = null } }
    ParentalHost()
    if (topOnScreen && TopUi.recents.value) RecentsDialog(apps, { e -> Parental.guard(ctx, e.pkg, e.label) { Cfg.countLaunch(e.pkg); runCatching { ctx.startActivity(e.launch) } } }) { TopUi.recents.value = false }
    if (deskMenu) HalfUi {
        DeskMenuDialog(
            pagesList.ifEmpty { Desks.list.map { DeskPage(it.id, "", emptyList(), false) } },
            DeskMenuActions(find = { searching = true }, settings = { screen = "settings" }),
        ) { deskMenu = false }
    }
    deskPickFor?.let { pk -> HalfUi { DeskPickDialog(pk, pagesList.ifEmpty { Desks.list.map { DeskPage(it.id, it.name, emptyList(), false) } }) { deskPickFor = null } } }
    folderRename?.let { HalfUi { RenameFolderDialog(it) { folderRename = null } } }
    folderAdd?.let { HalfUi { AddToFolderDialog(it, apps) { folderAdd = null } } }
    versionsFor?.let { e -> HalfUi { VersionsDialog(e.pkg, e.label) { versionsFor = null } } }
    updatesFor?.let { e -> HalfUi { UpdatesDialog(e.pkg, e.label) { updatesFor = null } } }
    if (updatesAll) HalfUi { UpdatesAllDialog { updatesAll = false } }

    if (confirmDelete) {
        val removable = selectedApps.filter { !it.system }
        val skipped = selectedApps.size - removable.size
        val noFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { noFocus.requestFocus() } }
        HDialog(onDismissRequest = { confirmDelete = false }) {
            Column(
                Modifier.clip(RoundedCornerShape(20.dp)).background(t.tile).border(1.dp, t.border, RoundedCornerShape(20.dp)).padding(20.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(stringResource(R.string.del_title, removable.size), color = t.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(removable.take(8).joinToString("\n") { "• " + it.label } + if (removable.size > 8) "\n…" else "", color = t.sub, fontSize = 14.sp)
                if (skipped > 0) Text(stringResource(R.string.del_skipped, skipped), color = t.hint, fontSize = 12.sp)
                Text(stringResource(if (Adb.isConnected) R.string.del_silent else R.string.del_dialogs), color = t.hint, fontSize = 12.sp)
                // копия APK перед удалением: то же значение, что в настройках («Обновления и копии»)
                Chip(stringResource(R.string.bk_del_row) + ": " + stringResource(if (Cfg.backupOnDelete) R.string.on else R.string.off), Cfg.backupOnDelete) { Cfg.changeBackupOnDelete(!Cfg.backupOnDelete) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Chip(stringResource(R.string.cancel), false, Modifier.focusRequester(noFocus)) { confirmDelete = false }
                    Chip(stringResource(R.string.del_yes), true) {
                        confirmDelete = false
                        val pkgs = removable.map { it.pkg }
                        if (pkgs.isNotEmpty()) {
                            // сначала копии APK (если включено), потом удаление
                            AppBackups.saveThen(ctx, pkgs) {
                                if (Adb.isConnected) {
                                    scope.launch {
                                        val (ok, bad) = Batch.uninstallViaAdb(pkgs)
                                        Toast.makeText(ctx, ctx.getString(R.string.del_result, ok, bad), Toast.LENGTH_LONG).show()
                                        reload++
                                    }
                                } else {
                                    Pending.uninstalls.addAll(pkgs)
                                    Pending.next(ctx)
                                }
                            }
                        }
                        endSelect()
                    }
                }
            }
        }
    }
    SelfUpdBannerHost()
}

/** Признак «вернулись с другого экрана»: поле поиска меню берёт фокус без показа клавиатуры. */
object SearchKb { @Volatile var suppressNext = false }

@Composable
private fun SearchBox(value: String, wide: Boolean = true, onChange: (String) -> Unit) {
    val t = LocalTh.current
    val fr = remember { FocusRequester() }
    val kb = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        val quiet = SearchKb.suppressNext; SearchKb.suppressNext = false
        runCatching { fr.requestFocus() }
        if (quiet) { kotlinx.coroutines.delay(120); kb?.hide(); kotlinx.coroutines.delay(300); kb?.hide() }
    }
    // 19.11.2026 (замечание st0p0r на ТВ TCL: «текст убежал вниз», введённая буква стояла на нижнем краю поля и обрезалась): готовое поле Material
    // (OutlinedTextField) при высоте 52 dp оставляет под строку текста 20 dp за вычетом своих отступов 16+16 dp; на ТВ с другим шрифтом и масштабом строка
    // не помещалась, сдвигалась вниз и обрезалась. Здесь свой вид поля: высота не меньше 52 dp и растёт вместе с текстом, строка текста с явной высотой
    // стоит по центру по вертикали (вместе с курсором), шрифт приложения (на ТВ встроенный Roboto, у него предсказуемые размеры), значок и рамка как были.
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(4.dp)
    val style = androidx.compose.ui.text.TextStyle(
        color = t.text, fontSize = 15.sp, fontFamily = AppFont.family, lineHeight = 22.sp, letterSpacing = 0.sp,
        lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
            alignment = androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center, trim = androidx.compose.ui.text.style.LineHeightStyle.Trim.None,
        ),
    )
    androidx.compose.foundation.text.BasicTextField(
        value, onChange,
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        textStyle = style,
        cursorBrush = androidx.compose.ui.graphics.SolidColor(t.accent),
        modifier = (if (wide) Modifier.fillMaxWidth(0.3f) else Modifier.width(360.dp)).defaultMinSize(minWidth = 280.dp, minHeight = 52.dp)
            .focusRequester(fr).onFocusChanged { focused = it.isFocused }
            .focusBorder({ focused }, 2.dp, 1.dp, t.accent, t.border, shape),
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Outlined.Search, null, tint = t.sub)
                Box(Modifier.weight(1f).heightIn(min = 52.dp), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(
                        stringResource(R.string.search_hint), color = t.hint, fontSize = 13.sp, fontFamily = AppFont.family, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    inner()
                }
                // 15.0: микрофон в поле поиска; без программы распознавания речи на устройстве кнопки нет
                val vctx = LocalContext.current
                if (Voice.available(vctx)) {
                    var mf by remember { mutableStateOf(false) }
                    val (mhm, mHover) = rememberHover()
                    val vtip = stringResource(R.string.home_voice)
                    // подсказка при наведении и фокусе есть у каждой кнопки (правило 11)
                    Box {
                        Icon(
                            HIcons.mic, vtip, tint = if (mf || mHover) t.accent else t.sub,
                            modifier = Modifier.size(34.dp).then(mhm).onFocusChanged { mf = it.isFocused }.clip(RoundedCornerShape(8.dp))
                                .border(if (mf) 2.dp else 0.dp, if (mf) t.accent else Color.Transparent, RoundedCornerShape(8.dp))
                                .clickable { Voice.request() }.padding(5.dp),
                        )
                        if (mf || mHover) IconTip(vtip)
                    }
                }
            }
        },
    )
}

/** Кнопка шапки: со словом или значком без подписи (подпись значка видна в подсказке при наведении и фокусе, а также читается как описание). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HeaderTextButton(text: String, onLong: (() -> Unit)? = null, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit) {
    val t = LocalTh.current
    var focused by remember { mutableStateOf(false) }
    val (hm, hover) = rememberHover()
    val small = false // размеры задаёт HalfUi
    Box(
        Modifier.heightIn(min = 56.dp)
            .then(hm)
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(12.dp))
            .drawBehind { drawRect(if (focused || hover) t.tileFocus else t.tile) }
            .focusBorder({ focused }, 3.dp, 1.dp, t.accent, t.border, RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLong)
            .padding(horizontal = if (isNarrow()) 11.dp else 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) {
            androidx.compose.material3.Icon(icon, contentDescription = text, tint = t.text, modifier = Modifier.size(if (isNarrow()) 64.dp else 46.dp))      // 20.0: значки на кнопках шапки крупнее
            if (focused || hover) IconTip(text)
        }
        else Text(text, fontSize = btnSp(16), color = t.text, maxLines = 1)
    }
}

/** Подпись под кнопкой без текста: появляется при наведении мыши и при фокусе пульта. */
@Composable
private fun IconTip(text: String) {
    val t = LocalTh.current
    val provider = remember {
        object : androidx.compose.ui.window.PopupPositionProvider {
            override fun calculatePosition(anchorBounds: androidx.compose.ui.unit.IntRect, windowSize: androidx.compose.ui.unit.IntSize, layoutDirection: androidx.compose.ui.unit.LayoutDirection, popupContentSize: androidx.compose.ui.unit.IntSize): IntOffset {
                val x = (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(4, (windowSize.width - popupContentSize.width - 4).coerceAtLeast(4))
                val y = (anchorBounds.bottom + 6).coerceAtMost((windowSize.height - popupContentSize.height - 4).coerceAtLeast(0))
                return IntOffset(x, y)
            }
        }
    }
    androidx.compose.ui.window.Popup(popupPositionProvider = provider) {
        Text(
            text, color = t.text, fontSize = 13.sp, maxLines = 1,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(t.tile).border(1.dp, t.border, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

/** Размеры плашки и значка плотной сетки. */
internal class DenseSpec(val plate: Dp, val icon: Dp, val labelGap: Dp, val pad: Dp)
internal val LocalDense = androidx.compose.runtime.compositionLocalOf<DenseSpec?> { null }

private val NoHover: Pair<Modifier, Boolean> = Modifier to false
private val NoTextLayout: (androidx.compose.ui.text.TextLayoutResult) -> Unit = {}

/** Обработчики плиток одним объектом: берутся через rememberUpdatedState, чтобы лямбды плиток не менялись при перекомпозиции экрана. */
private class TileOps(
    val click: (Entry) -> Unit, val long: (Entry) -> Unit, val startSel: (Entry) -> Unit, val startMove: (Entry) -> Unit,
    val moveKey: (String, androidx.compose.ui.input.key.Key) -> Boolean,
    val dragBegin: (Entry) -> Unit, val dragMove: (String, androidx.compose.ui.geometry.Offset) -> Unit, val dragEnd: () -> Unit,
    val closeMenu: () -> Unit, val focused: (String) -> Unit,
)

/** «Назад» с условием, которое читается в своей области композиции: смена условия не перекомпоновывает тело экрана (15.1). */
@Composable
internal fun LiveBackHandler(enabled: () -> Boolean, onBack: () -> Unit) {
    // производное состояние: область перекомпонуется только когда условие действительно изменилось, а не при каждой смене lastFocus
    val en by androidx.compose.runtime.rememberUpdatedState(enabled)
    val on by remember { androidx.compose.runtime.derivedStateOf { en() } }
    BackHandler(enabled = on, onBack = onBack)
}

/** «Назад» во время переноса значка: своя область композиции, чтобы начало и конец переноса не перекомпоновывали тело экрана. */
@Composable
private fun MoveBackHandler(active: () -> Boolean, onBack: () -> Unit) {
    val on = active()
    BackHandler(enabled = on, onBack = onBack)
}

/** Значок под пальцем: active и entry читаются здесь, в своей области. */
@Composable
private fun DragGhostHost(active: () -> Boolean, entry: () -> Entry?, pos: () -> androidx.compose.ui.geometry.Offset) {
    DragGhost(active(), entry(), pos)
}

/** Значок, который «летит» под пальцем при перетаскивании. Положение читается только в слое отрисовки: сетка из-за движения пальца не перекомпонуется. */
@Composable
private fun DragGhost(active: Boolean, e: Entry?, pos: () -> androidx.compose.ui.geometry.Offset) {
    if (!active || e == null) return
    val bmp = remember(e.pkg, e.icon, e.bmp) { e.bmp ?: e.icon.toBitmap(128, 128).asImageBitmap() }
    val cap = LocalIconCap.current
    val base = if (isNarrow()) iconDp().coerceAtMost((narrowCell() - 2 * tilePad()).coerceAtLeast(24f).dp) else iconDp()
    val dnsp = LocalDense.current
    val size = if (dnsp != null) dnsp.plate * 1.1f else (if (cap != null) base.coerceAtMost(cap) else base) * 1.18f
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { size.toPx() }
    Image(bmp, null, Modifier.size(size).graphicsLayer {
        val p = pos()
        translationX = p.x - px / 2f
        translationY = p.y - px * 0.75f   // чуть выше пальца, чтобы палец не закрывал значок
        alpha = 0.95f
        compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha   // без отдельного буфера под прозрачность
        shadowElevation = 14f * density
        shape = RoundedCornerShape(18.dp)
        clip = false
    })
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AppTile(
    e: Entry, listRow: Boolean, menuOpen: Boolean, focusReq: FocusRequester?,
    selectMode: Boolean, isSelected: Boolean, isMoving: Boolean,
    onOpen: () -> Unit, onMenu: () -> Unit, onStartSelect: () -> Unit, onStartMove: () -> Unit,
    onMoveKey: (androidx.compose.ui.input.key.Key) -> Boolean,
    onDragBegin: () -> Unit, onDragMove: (androidx.compose.ui.geometry.Offset) -> Unit, onDragEnd: () -> Unit,
    onCloseMenu: () -> Unit,
    onFocused: () -> Unit = {}, marked: Boolean = false, merge: Boolean = false,
    /** Мелкий значок для окна папки. */
    compact: Boolean = false,
    /** Значок этой плитки сейчас «летит» под пальцем отдельным слоем: на месте плитка бледнеет. */
    ghostActive: Boolean = false,
) {
    val iconCap = LocalIconCap.current
    val dense = if (compact) null else LocalDense.current
    val baseIc = if (isNarrow()) iconDp().coerceAtMost((narrowCell() - 2 * tilePad()).coerceAtLeast(24f).dp) else iconDp()
    val icSize = if (compact) 44.dp else if (iconCap != null) baseIc.coerceAtMost(iconCap) else baseIc
    val narrowScreen = isNarrow()
    // подпись крупнее прежнего: на магнитоле (узкий по dp экран) было 9 sp и текст читался плохо
    val lbSp = if (compact) 11 else gridLabelSp(narrowScreen)
    val dragBegin by androidx.compose.runtime.rememberUpdatedState(onDragBegin)
    val dragMove by androidx.compose.runtime.rememberUpdatedState(onDragMove)
    val dragEnd by androidx.compose.runtime.rememberUpdatedState(onDragEnd)
    val t = LocalTh.current
    // 15.1 (плавность): состояние фокуса читается только при рисовании (рамка, фон), поэтому перемещение курсора не перекомпоновывает плитки
    // (раньше две плитки на каждое нажатие стрелки: около 8-10 мс на приставке X96); при включённом «Увеличении при выделении» читается и в композиции
    val focusedS = remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf(false) }
    var downAt by remember { mutableStateOf(0L) }
    val okScope = androidx.compose.runtime.rememberCoroutineScope()
    val snd = rememberClickSound()
    val dragFlag = remember { booleanArrayOf(false) }   // палец уже потянул значок: меню действий открывать не надо
    val tileLc = remember { arrayOfNulls<LayoutCoordinates>(1) }
    // пока значок тянут, плитка закреплена в ленивой сетке: уйдя за край при автопрокрутке, она не разрушается и жест не обрывается
    val pinContainer = LocalPinnableContainer.current
    if (ghostActive) DisposableEffect(Unit) {
        val handle = pinContainer?.pin()
        onDispose { handle?.release() }
    }
    // облегчённый режим (магнитолы): без наведения мыши (отдельный источник событий и корутина на каждую плитку) и без анимации масштаба
    val lite = Lite.on
    val (hm, hover) = if (lite) NoHover else rememberHover()
    // увеличения при наведении и выборе нет (оно налезало на нижний значок): выделение только рамкой; 1,12 остаётся при слиянии в папку
    // 15.0: настройка «Увеличение при выделении» (по умолчанию 0: как раньше, выделение только рамкой)
    val zoomed = !merge && Cfg.focusZoom > 0 && (focusedS.value || hover)
    val scaleTarget = if (merge) 1.12f else if (zoomed) 1f + Cfg.focusZoom / 100f else 1f
    // 18.11.2026: fixedAnimateFloatAsState вместо animateFloatAsState - фиксированный масштаб (Desks.kt)
    val scale = if (lite) scaleTarget else fixedAnimateFloatAsState(scaleTarget, label = "scale").value
    val bmp = remember(e.pkg, e.icon, e.bmp) { e.bmp ?: e.icon.toBitmap(128, 128).asImageBitmap() }
    val ringC = Cfg.ringOr(t.accent)
    val hiddenMark = Cfg.isHidden(e.pkg)
    val tileAlpha = if (ghostActive) 0.28f else if (hiddenMark) 0.5f else 1f
    Box(if (zoomed) Modifier.zIndex(1f) else Modifier) {
        val base = Modifier
            // один слой вместо двух (scale и alpha были отдельными слоями); без слоя, если плитка в покое
            .then(if (scale != 1f || tileAlpha != 1f) Modifier.graphicsLayer { scaleX = scale; scaleY = scale; alpha = tileAlpha } else Modifier)
            .then(hm)
            .then(if (focusReq != null) Modifier.focusRequester(focusReq) else Modifier)
            // пульт: короткое «ОК» запускает, долгое «ОК» или кнопка «Меню» открывают список действий
            .onPreviewKeyEvent { ev ->
                if (isMoving) {
                    // в режиме перемещения стрелки двигают значок, «ОК» заканчивает
                    return@onPreviewKeyEvent when (ev.key) {
                        Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown ->
                            if (ev.type == KeyEventType.KeyDown) onMoveKey(ev.key) else true
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { if (ev.type == KeyEventType.KeyUp) onOpen(); true }
                        else -> false
                    }
                }
                when (ev.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        when (ev.type) {
                            KeyEventType.KeyDown -> {
                                val rc = ev.nativeKeyEvent.repeatCount
                                if (rc == 0) {
                                    pending = true
                                    downAt = android.os.SystemClock.uptimeMillis()
                                    // у части пультов при удержании нет повторов: долгое нажатие определяем по времени
                                    okScope.launch {
                                        kotlinx.coroutines.delay(LONG_OK_MS)
                                        if (pending) { pending = false; OkGuard.arm(); onMenu() }
                                    }
                                } else if (pending) {
                                    pending = false; OkGuard.arm(); onMenu()
                                }
                            }
                            KeyEventType.KeyUp -> if (pending) {
                                pending = false
                                if (android.os.SystemClock.uptimeMillis() - downAt >= LONG_OK_MS) onMenu() else onOpen()
                            }
                            else -> {}
                        }
                        true
                    }
                    Key.Menu, Key.Info -> { if (ev.type == KeyEventType.KeyDown) onMenu(); true }
                    else -> false
                }
            }
            .onFocusChanged { focusedS.value = it.isFocused; if (it.isFocused) onFocused() }
            // рамка только когда она нужна; рисуется в слое отрисовки и читает фокус там же (без перекомпозиции плитки при смене фокуса).
            // Геометрия та же, что у Modifier.border(…, RoundedCornerShape(14.dp)): штрих внутри границ плитки, поверх содержимого.
            .drawWithContent {
                drawContent()
                val f = focusedS.value
                if (merge || f || isSelected || isMoving || marked || hover) {
                    val w = (if (merge) 4.dp else if (f || isSelected || isMoving) 3.dp else if (marked) 2.dp else 1.dp).toPx()
                    val c = if (merge || isMoving) Color(0xFFF59E0B) else if (isSelected) ringC else if (f || hover) ringC else ringC.copy(alpha = 0.55f)
                    val half = w / 2f
                    drawRoundRect(
                        c, topLeft = androidx.compose.ui.geometry.Offset(half, half),
                        size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(14.dp.toPx() - half), style = androidx.compose.ui.graphics.drawscope.Stroke(w),
                    )
                }
            }
            .drawBehind {
                val col = if (isSelected) t.chipSel else if (focusedS.value || hover || merge) t.tileFocus else if (Cfg.plates || Cfg.transparentTiles || (dense != null && !listRow)) Color.Transparent else t.tile
                if (col != Color.Transparent) drawRoundRect(col, cornerRadius = androidx.compose.ui.geometry.CornerRadius(14.dp.toPx()))
            }
            .clip(RoundedCornerShape(14.dp))   // волна и подсветка нажатия по скруглённой форме плитки (раньше углы выходили квадратом за рамку)
            // правая кнопка мыши (и аэромыши) открывает те же действия, что долгое касание
            .mouseSecondary(onMenu)
            // долгое нажатие открывает меню, но с короткой задержкой: если палец сразу потянул (перетаскивание), меню не успевает мигнуть
            .then(
                // в облегчённом режиме явный вариант без волны нажатия и без composed-модификатора (дешевле в создании)
                if (lite) Modifier.combinedClickable(
                    interactionSource = null, indication = null, onClick = { snd(); onOpen() },
                    onLongClick = { dragFlag[0] = false; okScope.launch { kotlinx.coroutines.delay(170); if (!dragFlag[0]) onMenu() } },
                )
                else Modifier.combinedClickable(onClick = { snd(); onOpen() }, onLongClick = {
                    dragFlag[0] = false
                    okScope.launch { kotlinx.coroutines.delay(170); if (!dragFlag[0]) onMenu() }
                })
            )
            // долгое нажатие открывает меню, а если после него потянуть - значок перетаскивается (как у Samsung)
            .onGloballyPositioned { tileLc[0] = it }
            .pointerInput(e.pkg) {
                var origin = androidx.compose.ui.geometry.Offset.Zero
                var started = false
                detectDragGesturesAfterLongPress(
                    onDragStart = { origin = it; started = false; dragFlag[0] = false },
                    onDrag = { change, _ ->
                        change.consume()
                        if (!started && (change.position - origin).getDistance() > viewConfiguration.touchSlop) { started = true; dragFlag[0] = true; dragBegin() }
                        if (started) tileLc[0]?.takeIf { it.isAttached }?.let { dragMove(it.localToWindow(change.position)) }
                    },
                    onDragEnd = { if (started) dragEnd(); dragFlag[0] = false },
                    onDragCancel = { if (started) dragEnd(); dragFlag[0] = false },
                )
            }
            .padding(if (dense != null && !listRow) dense.pad else tilePad().dp)
        if (listRow) {
            Row(base.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                iconDp().coerceAtMost(64.dp).let { s -> IconPlate(s, s * 0.75f, s, bmp) }
                Column(Modifier.weight(1f)) {
                    if (Cfg.showLabels) Text(e.label, fontSize = (labelSp() + 2).sp, color = t.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(e.pkg, fontSize = 11.sp, color = t.hint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        } else {
            Column(base, horizontalAlignment = Alignment.CenterHorizontally) {
                if (dense != null) {
                    // плотная сетка: общая подложка значка (как у системного лаунчера магнитолы), подпись снаружи
                    IconPlate(dense.plate, dense.icon, dense.icon, bmp)
                    Spacer(Modifier.height(dense.labelGap))
                } else IconPlate(icSize, icSize * 0.75f, icSize, bmp)   // обычная сетка: тот же вид подложки
                if (Cfg.showLabels) {
                    if (dense == null) Spacer(Modifier.height(if (Cfg.gridGap == 0 || Cfg.iconSize == 3) 2.dp else 6.dp))
                    // две строки всегда: иначе плитка с длинным названием выше соседних и фон ряда «ломается»
                    // сетка: готовая раскладка из LabelCache (слова не рвутся, длинное слово выступает в зазор, шрифт сужается только у этой подписи);
                    // запасной путь на Text остаётся для списка и окна папки, где ширина заранее не известна
                    val spec = LocalLabelSpec.current
                    if (spec != null) {
                        val ll = LabelCache.get(e.label, spec)
                        val textColor = t.text.toArgb()
                        val hDp = with(androidx.compose.ui.platform.LocalDensity.current) { ll.heightPx.toDp() }
                        Spacer(
                            Modifier.fillMaxWidth().height(hDp).semantics { contentDescription = e.label }.drawBehind {
                                drawIntoCanvas { c ->
                                    val nc = c.nativeCanvas
                                    nc.save()
                                    nc.translate((size.width - ll.widthPx) / 2f, ll.offsetY)
                                    ll.layout.paint.color = textColor
                                    ll.layout.draw(nc)
                                    nc.restore()
                                }
                            },
                        )
                    } else {
                    val lf = LocalLabelFit.current
                    val dens = androidx.compose.ui.platform.LocalDensity.current
                    val baseStyle = androidx.compose.material3.LocalTextStyle.current.merge(androidx.compose.ui.text.TextStyle(textAlign = TextAlign.Center))
                    val lblLines = if (Cfg.iconSize == 3) 1 else 2
                    var lblSize by remember(e.label, lbSp, lf?.widthPx) {
                        mutableStateOf(if (lf != null) LabelSizes.fit(lf, e.label, lbSp.toFloat(), baseStyle, dens, lblLines) else lbSp.toFloat())
                    }
                    androidx.compose.material3.Text(
                        e.label, fontSize = lblSize.sp, lineHeight = (lblSize * 1.32f).sp, color = t.text, minLines = lblLines, maxLines = lblLines,
                        overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                        onTextLayout = if (lf != null) NoTextLayout else ({ r: androidx.compose.ui.text.TextLayoutResult ->
                            if (LabelSizes.cutsWord(r, e.label) && lblSize > lbSp * 0.6f) lblSize -= 0.5f
                        }),
                    )
                    }
                }
            }
        }
        if (selectMode && !e.isFolder) {
            // отметка выбора в углу значка
            Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp).clip(CircleShape)
                    .background(if (isSelected) t.accent else Color(0x66000000))
                    .border(2.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) { if (isSelected) Icon(Icons.Outlined.Check, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
        }
        if (menuOpen) {
            HalfUi {
                if (e.isFolder) FolderMenu(e.folderId, onCloseMenu)
                else AppMenu(
                    e, hidden = hiddenMark, onToggleHide = { Cfg.toggleHidden(e.pkg) },
                    onSelect = onStartSelect, onMove = onStartMove, onClose = onCloseMenu,
                )
            }
        }
    }
}


/** Возврат на экран «Дом»: он живёт в своей задаче, поэтому открывается сразу. */
/** Меню выключено, а запрос не про настройки и не про поиск: нужен «Дом». */
/** Запуск значком программы (не из «Дома», не по особой просьбе) при включённой настройке «Открывать "Дом" при запуске». */
internal fun startHomeRedirect(i: Intent?): Boolean =
    Cfg.startHome && Cfg.homeModule && i?.categories?.let { Intent.CATEGORY_LAUNCHER in it || Intent.CATEGORY_LEANBACK_LAUNCHER in it } == true &&
        i.getStringExtra("screen").isNullOrEmpty() && i.getStringExtra("q").isNullOrEmpty() && !i.getBooleanExtra("open_search", false) && !i.getBooleanExtra("from_home", false)

internal fun menuOffRedirect(i: Intent?): Boolean =
    Cfg.menuOff && i?.getStringExtra("screen").isNullOrEmpty() && i?.getStringExtra("q").isNullOrEmpty() && i?.getBooleanExtra("open_search", false) != true

/** Открывает «Дом» вместо меню и закрывает окно меню. */
internal fun openHomeInstead(a: android.app.Activity) {
    runCatching { a.startActivity(Intent(a, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    a.overridePendingTransition(0, 0)
    a.finish()
}

internal fun goHome(ctx: android.content.Context) {
    HomeNav.fromMenu = true
    // меню уезжает вправо, «Дом» приезжает слева (при выключенной анимации и в лёгком режиме сразу)
    leaveVia(ctx, -1) {
        runCatching { ctx.startActivity(Intent(ctx, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        (ctx as? android.app.Activity)?.overridePendingTransition(0, 0)
    }
}

/** Перезапуск программы: новый запуск назначается через будильник, затем текущий процесс завершается. Любой сбой системных вызовов пишется в журнал TVApps. */
private fun restartApp(ctx: android.content.Context) {
    val pm = ctx.packageManager
    // запускаем обычную точку входа программы (лаунчерный intent); при её отсутствии - меню напрямую
    val intent = (runCatching { pm.getLaunchIntentForPackage(ctx.packageName) }.getOrNull() ?: Intent(ctx, MainActivity::class.java))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    var scheduled = false
    runCatching {
        val flags = android.app.PendingIntent.FLAG_CANCEL_CURRENT or (if (android.os.Build.VERSION.SDK_INT >= 23) android.app.PendingIntent.FLAG_IMMUTABLE else 0)
        val pi = android.app.PendingIntent.getActivity(ctx, 77, intent, flags)
        (ctx.getSystemService(android.content.Context.ALARM_SERVICE) as android.app.AlarmManager).set(android.app.AlarmManager.RTC, System.currentTimeMillis() + 400, pi)
        scheduled = true
    }.onFailure { android.util.Log.w("TVApps", "перезапуск: будильник не поставлен: ${it.javaClass.simpleName}: ${it.message}") }
    runCatching { Toast.makeText(ctx, ctx.getString(R.string.restarting), Toast.LENGTH_SHORT).show() }
    if (!scheduled) {
        // запасной вариант без убийства процесса: просто открыть программу заново
        runCatching { ctx.startActivity(intent) }.onFailure { android.util.Log.w("TVApps", "перезапуск: запуск не вышел: ${it.message}") }
        return
    }
    android.util.Log.i("TVApps", "перезапуск: будильник через 400 мс, процесс завершается")
    android.os.Process.killProcess(android.os.Process.myPid())
}


/** Родные главные экраны устройства (кроме этой программы). */
internal fun nativeHomes(ctx: android.content.Context): List<android.content.pm.ResolveInfo> =
    ctx.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
        .filter { it.activityInfo.packageName != ctx.packageName }
        // служебная заставка загрузки Android без названия не годится как главный экран
        .filter { !it.activityInfo.name.endsWith("FallbackHome") && it.loadLabel(ctx.packageManager).toString().isNotBlank() }

/** Запуск родного главного экрана: выбранного в настройках или первого найденного. */
internal fun nativeHomeIntent(ctx: android.content.Context): Intent? {
    val list = nativeHomes(ctx)
    val ri = list.firstOrNull { it.activityInfo.packageName == Cfg.nativeHome } ?: list.firstOrNull() ?: return null
    return Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        .setClassName(ri.activityInfo.packageName, ri.activityInfo.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

/**
 * 16.0: сетка или список значков на RecyclerView (MenuRv.kt). Размеры берутся теми же правилами, что у прежней сетки (iconDp, tilePad, tileGap, GridMetrics.Dense, LabelSpec),
 * только в пикселях; плитка рисуется готовой раскладкой подписи из LabelCache.
 */
@Composable
private fun MenuRvArea(
    shown: List<Entry>, listMode: Boolean, narrow: Boolean, pagesMode: Boolean, vPad: Float, reserve: Float,
    labelSpec: LabelSpec?, dense: GridMetrics.Dense?, cap: Dp?, userScroll: Boolean, ops: MenuRvOps, ctl: MenuRvCtl,
) {
    val dn = androidx.compose.ui.platform.LocalDensity.current
    val t = LocalTh.current
    val d = dn.density
    val k = Cfg.iconFill / 75f
    val padH = if (listMode) 8f else if (narrow) 2f else 8f
    val pad = if (listMode) tilePad() else if (dense != null) 2f else tilePad()
    val plate: Float; val iconOn: Float; val iconOff: Float
    if (listMode) {
        val sd = iconDp().value.coerceAtMost(64f)
        plate = (sd * d).roundToInt().toFloat(); iconOn = (sd * 0.75f * k * d).roundToInt().toFloat().coerceAtMost(plate); iconOff = (sd * k * d).roundToInt().toFloat().coerceAtMost(plate)
    } else if (dense != null) {
        plate = dense.platePx.roundToInt().toFloat(); iconOn = (dense.iconPx * k).roundToInt().toFloat().coerceAtMost(plate); iconOff = iconOn
    } else {
        val base = if (narrow) iconDp().value.coerceAtMost((narrowCell() - 2 * tilePad()).coerceAtLeast(24f)) else iconDp().value
        val icd = if (cap != null) base.coerceAtMost(cap.value) else base
        plate = (icd * d).roundToInt().toFloat()
        iconOn = (icd * 0.75f * k * d).roundToInt().toFloat().coerceAtMost(plate); iconOff = (icd * k * d).roundToInt().toFloat().coerceAtMost(plate)
    }
    val params = MenuRvParams(
        listMode = listMode, cols = if (listMode) 1 else (labelSpec?.cols ?: 1).coerceAtLeast(1), dense = dense != null,
        padL = (padH * d).roundToInt(), padT = ((if (listMode) 8f else vPad) * d).roundToInt(), padR = ((padH + reserve) * d).roundToInt(), padB = ((if (listMode) 8f else vPad) * d).roundToInt(),
        gapX = if (listMode || dense != null) 0 else (tileGap(narrow) * d).roundToInt(),
        gapY = if (listMode) (6f * d).roundToInt() else if (dense != null) dense.gapYPx.roundToInt() else (tileGap(narrow) * d).roundToInt(),
        tilePad = (pad * d).roundToInt().toFloat(), plate = plate, iconOn = iconOn, iconOff = iconOff,
        labelGap = if (listMode) 0f else if (dense != null) dense.labelGapPx.roundToInt().toFloat() else ((if (Cfg.gridGap == 0 || Cfg.iconSize == 3) 2f else 6f) * d).roundToInt().toFloat(),
        showLabels = Cfg.showLabels, labelSpec = labelSpec, plates = Cfg.plates, transparentTiles = Cfg.transparentTiles,
        cOverlay = androidx.compose.material3.LocalContentColor.current.toArgb(),
        cTile = t.tile.toArgb(), cTileFocus = t.tileFocus.toArgb(), cChipSel = t.chipSel.toArgb(), cText = t.text.toArgb(), cHint = t.hint.toArgb(),
        cBorder = t.border.toArgb(), cAccent = t.accent.toArgb(), cRing = Cfg.ringOr(t.accent).toArgb(),
        density = d, fontScale = dn.fontScale, focusZoom = Cfg.focusZoom,
        listIcon = plate, listLabelSp = (labelSp() + 2).toFloat(),
        hiddenKey = Cfg.hidden.hashCode(), iconTick = Cfg.iconTick, userScroll = userScroll,
    )
    val scr = remember(ctl) { RvScrollable(ctl) }
    MenuRvGrid(
        shown, params, ops, ctl,
        Modifier.fillMaxSize().then(if (pagesMode) Modifier else Modifier.scrollbar(scr) { _ -> ctl.view?.metrics() }),
    )
}
