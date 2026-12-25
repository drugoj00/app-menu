package app.tvapps

import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Список приложений, общий для «Дома» и меню: второй экран открывается мгновенно, без повторной загрузки. */
internal object AppsMem {
    @Volatile var list: List<Entry> = emptyList()
    @Volatile var stamp = 0L
    /** Номер последовательности изменений пакетов (PackageManager.getChangedPackages), запомненный после последней полной загрузки списка.
     * -1 - ещё не было ни одной (быстрая проверка по нему пропускается). См. loadAppsImpl в MainActivity.kt. */
    @Volatile var pkgSeq = -1
    /** Идёт пакетная установка: события «пакет добавлен» не перечитывают список после каждого файла, один общий пересчёт в конце. */
    @Volatile var holdReload = false
    /** Когда пультом или мышью последний раз нажимали: пока человек двигает курсор, список приложений не подменяется (установка приложений идёт в этот момент). */
    @Volatile var lastKeyAt = 0L
    val loadLock = Any()
}

/**
 * Главный экран «Дом»: отдельный экран, не часть меню приложений. Устройство экрана (верхняя полоска и строки)
 * хранит [HomeStore]; всё меняется долгим нажатием «ОК» на элементе. Меню всех приложений открывается значком «Все приложения».
 * Включается как главный экран через настройки (HomeAlias указывает сюда).
 */
/** Нажатия «Домой» на самом «Доме» (передаются экрану). */
internal object HomeNav {
    val press = mutableIntStateOf(0)
    /** меню на экране; когда оно ушло с экрана (миг назад); «Назад» из меню просит вернуть на «Дом»: тогда это не «Домой на Доме» */
    @Volatile var menuOn = false
    @Volatile var menuPausedAt = 0L
    @Volatile var fromMenu = false
}

class HomeActivity : ComponentActivity(), HasFx {
    override val fx = ScreenFx()
    private var homeShown = false
    private val resumeTick = mutableIntStateOf(0)
    private val againTick = mutableIntStateOf(0)

    // кнопка микрофона на пульте или аэромыши (клавиши «Поиск», «Голосовой ассистент», «Ассистент»)
    override fun dispatchKeyEvent(ev: android.view.KeyEvent): Boolean {
        if (ev.action == android.view.KeyEvent.ACTION_DOWN) AppsMem.lastKeyAt = System.currentTimeMillis()
        HoverGate.onKey(ev)
        // 24.11.2026: «Назад» отменяет окно «Установить через…» и закрывает окно «Установка…», даже если окно потеряло фокус
        if (ev.keyCode == android.view.KeyEvent.KEYCODE_BACK && ev.action == android.view.KeyEvent.ACTION_UP && (InstallerPick.cancelPending() || SelfUpd.closeIfInstalling())) return true
        // 19.1: MENU/INFO на значке дока открывает его меню (убрать из дока, настройки дока) даже если событие не дошло до Compose
        if (ev.action == android.view.KeyEvent.ACTION_DOWN && ev.repeatCount == 0 && (ev.keyCode == android.view.KeyEvent.KEYCODE_MENU || ev.keyCode == android.view.KeyEvent.KEYCODE_INFO)
            && HomeDock.hasFocus && HomeDock.moving.value == null) { HomeDock.menuReq.value = HomeDock.focusedPkgs.firstOrNull(); return true }
        return HomeDock.moveKey(this, ev) || HomeDock.onKey(this, ev) || Voice.onKey(this, ev) || QuickActions.onKey(this, ev) || super.dispatchKeyEvent(ev)
    }

    // клавиша «Меню» (или «Инфо») на пульте, когда элемент не выбран и никто её не обработал: меню пустого места («Добавить строку», настройки)
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean {
        if ((keyCode == android.view.KeyEvent.KEYCODE_MENU || keyCode == android.view.KeyEvent.KEYCODE_INFO) && event.repeatCount == 0) { TopUi.emptyMenu.value = true; return true }
        return super.onKeyDown(keyCode, event)
    }

    // события установки приходят пачкой (по одному на каждое приложение): список перечитывается один раз через 2 с после последнего,
    // а во время пакетной установки не перечитывается совсем (иначе десятки одновременных загрузок значков съедали память слабой приставки)
    private val pkgHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val pkgRefresh = Runnable { AppsMem.stamp = 0L; resumeTick.intValue++ }
    private val pkgReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: Intent) {
            // плитка удалённого приложения исчезает сразу
            val pk = i.data?.schemeSpecificPart
            if (pk != null) {
                if (i.action == Intent.ACTION_PACKAGE_REMOVED && !i.getBooleanExtra(Intent.EXTRA_REPLACING, false)) GonePkgs.add(pk)
                else if (i.action == Intent.ACTION_PACKAGE_ADDED) GonePkgs.remove(pk)
            }
            AppsMem.stamp = 0L
            if (AppsMem.holdReload) return
            pkgHandler.removeCallbacks(pkgRefresh); pkgHandler.postDelayed(pkgRefresh, 2000L)
        }
    }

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Cfg.init(this)
        Thread { runCatching { Alarms.rearmAll(this) } }.start()      // будильники заново при каждом запуске «Дома» (после остановки программы система их снимает)
        // запуск по кнопке «Домой» (категория HOME): тихая очистка памяти, если включена
        if (intent?.categories?.contains(Intent.CATEGORY_HOME) == true) MemoryCleaner.onHome(this)
        // модуль «Дом» выключен: открываем меню и закрываем этот экран
        if (!Cfg.homeModule) {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
            return
        }
        HomeStore.init(this)
        // холодный запуск: список и значки из кэша читаются сразу, не дожидаясь первого кадра (иначе ряды «Дома» пустые, пока он не нарисуется)
        if (AppsMem.list.isEmpty()) applicationContext.let { app -> Thread { runCatching { AppCache.first(app) } }.start() }
        // запасной путь автозапуска: «Дом» стартовал вскоре после включения, а приёмник загрузки запуск не выполнил (одна загрузка = один запуск)
        if (android.os.SystemClock.elapsedRealtime() < 240_000L) runCatching { Autostart.onBoot(this, "home") }
        WallNet.autoRefresh(this)
        val c = WindowInsetsControllerCompat(window, window.decorView)
        SysBars.apply(this)       // по умолчанию скрыты на ТВ/приставке и видны на телефоне; переключатель в настройках
        MouseAsTouch.install(window)
        setContent {
            UiScaleRoot {
            val tc = currentTC()
            MaterialTheme(colorScheme = (if (tc.dark) darkColorScheme() else lightColorScheme()).copy(primary = tc.accent, onPrimary = androidx.compose.ui.graphics.Color.White, secondary = tc.accent, tertiary = tc.accent, primaryContainer = tc.accent.copy(alpha = 0.28f), secondaryContainer = tc.accent.copy(alpha = 0.28f)), typography = AppFont.typography) {
                CompositionLocalProvider(LocalTh provides tc) { FixedFont { androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().screenFx(fx)) { HomeScreen(resumeTick.intValue, againTick.intValue) }; SelfUpdHost(); ReceiveHost(); HomeDockHost(); SelfUpdBannerHost() } }
            }
                    }
        }
    }

    override fun onStart() {
        super.onStart()
        val appCtx0 = applicationContext
        Thread { HomeControl.notePinned(appCtx0); runCatching { kotlinx.coroutines.runBlocking { HomeControl.restoreDefault(appCtx0) } } }.start()
        val f = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REMOVED); addAction(Intent.ACTION_PACKAGE_CHANGED); addDataScheme("package")
        }
        runCatching { registerReceiver(pkgReceiver, f) }
        if (Cfg.homeModule) runCatching { AppWidgets.host(this).startListening() }
    }

    override fun onResume() {
        super.onResume()
        fx.onResume()
        // язык сменили в настройках, пока «Дом» стоял позади: пересоздаём, чтобы все подписи, даты и погода стали на новом языке
        if (AppLoc.changedSince(langAtStart, sysAtStart)) { recreate(); return }
        homeShown = true
        HomeControl.noteVisible(this, true)
        SysBars.apply(this)
        // 26.11.2026: пока «Дом» был позади (приложение удалили или поставили из меню), он не слышал об этом, а список обновляется не чаще раза в 30 с:
        // баннер удалённого приложения оставался. Быстрая проверка по номеру изменений пакетов: изменилось - список перечитывается сразу.
        if (android.os.Build.VERSION.SDK_INT >= 26) Thread {
            runCatching {
                val seq = AppsMem.pkgSeq
                val ch = if (seq >= 0) packageManager.getChangedPackages(seq)?.packageNames.orEmpty() else emptyList()
                if (ch.isNotEmpty()) {
                    ch.forEach { p -> GonePkgs.check(this, p) }      // удалённые прячутся сразу, до перечитывания списка
                    AppsMem.stamp = 0L; runOnUiThread { resumeTick.intValue++ }
                }
            }
        }.start()
        // 12.0: доступ к уведомлениям выдан, а служба не подключена (колокольчик остался бы без числа): просим систему подключить её заново
        NotifService.rebindIfNeeded(this)
        resumeTick.intValue++
        // очередь системных окон (удаление и установка без ADB) продолжается и когда окно установки было открыто на «Доме»
        Pending.next(this)
    }

    override fun onPause() {
        super.onPause()
        fx.onPause()
        HomeControl.noteVisible(this, false)
    }

    // Android 7-10 возвращает системные панели после окон и системных всплывашек: прячем снова, когда окно получило фокус
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) SysBars.apply(this)
    }

    override fun dispatchGenericMotionEvent(ev: android.view.MotionEvent): Boolean {
        HoverGate.onMotion(ev)
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // проверка сигнала часов с компьютера: adb shell am start -n app.tvapps/.HomeActivity --ei test_signal N
        // N: 1 кукушка на циферблате, 5 кукушка на цифровых часах, 3 куранты на цифровых, 2 голосом. Включает «Часы по центру» и нужный режим сам.
        intent.getIntExtra("test_signal", 0).takeIf { it > 0 }?.let { n ->
            val mode = if (n == 5) 1 else n
            HomeStore.updateStatus("cclock") { it.copy(visible = true, opt = HourSignal.withMode(if (n == 1) it.opt or 32 else it.opt and 32.inv(), mode)) }
            HomeStore.updateTop { it.copy(search = it.search) }
            window.decorView.postDelayed({ HourSignal.fire(this, mode, java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY), bird = true) }, 1200)
        }
        if (intent.hasExtra("test_signal")) return      // проверка сигнала: на «Доме» ничего больше не трогать (иначе откроется панель «Все приложения»)
        if (intent.categories?.contains(Intent.CATEGORY_HOME) == true) MemoryCleaner.onHome(this)
        if (intent.categories?.contains(Intent.CATEGORY_HOME) == true) { InstallerPick.cancelPending(); SelfUpd.closeIfInstalling() }      // 24.11.2026: «Домой» снимает зависшие окна установки
        // «Домой» из другой программы: на «Дом», в начало и курсор на первый элемент;
        // «Домой» на самом «Доме» (мы уже здесь): в начало, а если уже в начале, то открывается меню приложений
        // «Домой на Доме» (мы уже на «Доме», меню поверх нет и «Назад» из меню не нажимали): открывается меню; иначе просто вернулись на «Дом»
        val covered = HomeNav.menuOn || HomeNav.fromMenu || android.os.SystemClock.elapsedRealtime() - HomeNav.menuPausedAt < 1500L
        HomeNav.fromMenu = false
        if (homeShown && !covered) HomeNav.press.intValue++ else againTick.intValue++
    }

    override fun onDestroy() {
        super.onDestroy()
        fx.destroy()
    }

    override fun onStop() {
        super.onStop()
        HomeStore.flush(); Cfg.flush()
        homeShown = false
        runCatching { unregisterReceiver(pkgReceiver) }
        runCatching { AppWidgets.host(this).stopListening() }
        if (HomeStore.dirty) {
            HomeStore.dirty = false
            val app = applicationContext
            Thread { Backup.autoSave(app) }.start()
            BkEngine.runAutoAsync(app)
        }
    }
}

@Composable
private fun HomeScreen(tick: Int, again: Int) {
    val ctx = LocalContext.current
    val t = LocalTh.current
    val narrow = isNarrow()
    var apps by remember { mutableStateOf(AppsMem.list) }
    var versionsFor by remember { mutableStateOf<Entry?>(null) }
    var updatesFor by remember { mutableStateOf<Entry?>(null) }
    var updatesAll by remember { mutableStateOf(false) }
    var dlg by remember { mutableStateOf<Dlg?>(null) }
    var movingItem by remember { mutableStateOf<String?>(null) }
    var movingStatus by remember { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var statusTick by remember { mutableIntStateOf(0) }
    var pickFor by remember { mutableStateOf<String?>(null) }
    var ownTilePick by remember { mutableStateOf<String?>(null) }
    val menuReq = remember { FocusRequester() }
    val bgScope = androidx.compose.runtime.rememberCoroutineScope()
    var flow by remember { mutableStateOf<WidgetFlow?>(null) }
    fun finishWidget(f: WidgetFlow) {
        // прежний Android-виджет в этой ячейке (замена одного виджета другим) освобождается, а у нового записывается компонент для восстановления из копии
        val old = HomeStore.row(f.rowId)?.slots?.getOrNull(f.slot)
        if (old?.type == "appwidget" && old.ref != f.id.toString()) AppWidgets.release(ctx, old.ref)
        HomeStore.updateSlot(f.rowId, f.slot) { it.copy(type = "appwidget", ref = f.id.toString(), n = 0, prov = f.info.provider.flattenToString()) }
        flow = null
    }
    fun dropWidget(f: WidgetFlow) { runCatching { AppWidgets.host(ctx).deleteAppWidgetId(f.id) }; flow = null }
    val cfgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val f = flow
        if (f != null) { if (r.resultCode == android.app.Activity.RESULT_OK) finishWidget(f) else dropWidget(f) }
    }
    fun afterBind(f: WidgetFlow) {
        val cfg = f.info.configure
        if (cfg == null) finishWidget(f)
        else {
            flow = f
            runCatching {
                cfgLauncher.launch(Intent(android.appwidget.AppWidgetManager.ACTION_APPWIDGET_CONFIGURE).setComponent(cfg).putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, f.id))
            }.onFailure { finishWidget(f) }
        }
    }
    val bindLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val f = flow
        if (f != null) {
            if (r.resultCode == android.app.Activity.RESULT_OK) afterBind(f)
            else { dropWidget(f); Toast.makeText(ctx, ctx.getString(R.string.wg_bind_fail), Toast.LENGTH_LONG).show() }
        }
    }
    // настройка уже стоящего виджета идёт своим запуском: его результат не должен попадать в обработчик добавления (там по недозавершённому
    // добавлению мог заменяться или удаляться чужой виджет), раскладка при этом не меняется
    val cfgExistingLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { _ -> }
    // «Настройка виджета» (долгое нажатие на виджет): открывает экран настройки самого Android-виджета (если у него есть)
    val configureWidget: (String) -> Boolean = cw@{ ref ->
        val id = ref.toIntOrNull() ?: return@cw false
        val cfg = runCatching { android.appwidget.AppWidgetManager.getInstance(ctx).getAppWidgetInfo(id)?.configure }.getOrNull() ?: return@cw false
        runCatching {
            cfgExistingLauncher.launch(Intent(android.appwidget.AppWidgetManager.ACTION_APPWIDGET_CONFIGURE).setComponent(cfg).putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        }.isSuccess
    }
    val addAppWidget: (String, Int, android.appwidget.AppWidgetProviderInfo) -> Unit = { rowId, slot, info ->
        bgScope.launch {
            val host = AppWidgets.host(ctx)
            val mgr = android.appwidget.AppWidgetManager.getInstance(ctx)
            val id = host.allocateAppWidgetId()
            var ok = runCatching { mgr.bindAppWidgetIdIfAllowed(id, info.provider) }.getOrDefault(false)
            // без системного разрешения привязку разрешает ADB или root: appops BIND_APPWIDGET
            if (!ok && Adb.controlAvailable) {
                // Android 12 и новее: «appops BIND_APPWIDGET» может не действовать, там привязку разрешает «cmd appwidget grantbind»;
                // пробуем способы по очереди, после каждого повторяем привязку; результат пишем в журнал TVApps
                for (cmd in listOf(
                    "cmd appwidget grantbind --package ${ctx.packageName} --user 0",
                    "appwidget grantbind --package ${ctx.packageName} --user 0",
                    "appops set ${ctx.packageName} BIND_APPWIDGET allow",
                )) {
                    val out = withContext(Dispatchers.IO) { runCatching { Adb.shellWidgetGrant(cmd, ctx.packageName) }.getOrNull().orEmpty() }
                    android.util.Log.i("TVApps", "виджет: «" + cmd.take(40) + "» -> " + out.trim().take(80))
                    ok = runCatching { mgr.bindAppWidgetIdIfAllowed(id, info.provider) }.getOrDefault(false)
                    if (ok) break
                }
                android.util.Log.i("TVApps", "виджет: привязка " + info.provider + if (ok) " разрешена" else " отказ")
            }
            val f = WidgetFlow(rowId, slot, id, info)
            if (ok) afterBind(f)
            else {
                flow = f
                runCatching {
                    bindLauncher.launch(
                        Intent(android.appwidget.AppWidgetManager.ACTION_APPWIDGET_BIND)
                            .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                            .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider),
                    )
                }.onFailure { dropWidget(f); Toast.makeText(ctx, ctx.getString(R.string.wg_bind_fail), Toast.LENGTH_LONG).show() }
            }
        }
    }
    val firstReq = remember { FocusRequester() }
    val scroll = rememberScrollState()
    val layout = HomeStore.layout

    // список приложений: сначала то, что уже есть в памяти или в кэше, затем свежая загрузка (не чаще раза в полминуты)
    val seenIcon = remember { intArrayOf(Cfg.iconTick) }
    LaunchedEffect(tick, Cfg.iconTick, Cfg.listTick) {
        if (apps.isEmpty()) {
            val cached = withContext(Dispatchers.Default) { AppCache.first(ctx) }
            if (cached.isNotEmpty() && apps.isEmpty()) apps = cached
        }
        // значки заново для всех приложений только один раз после смены значков (раньше после первой же смены так шла каждая перезагрузка списка)
        val forced = seenIcon[0] != Cfg.iconTick
        seenIcon[0] = Cfg.iconTick
        if (forced || System.currentTimeMillis() - AppsMem.stamp > 30_000L || apps.isEmpty()) {
            val before = apps
            // «Дом» тоже пишет кэш: раньше его писали только меню и включение устройства, и после обновления программы у того, кто живёт
            // на «Доме», каждый холодный запуск начинался с пустых рядов на всё время перебора приложений (жалоба с 4PDA, 25.12.2026)
            val fresh = withContext(Dispatchers.Default) { loadApps(ctx, before, reuse = !forced).also { if (it !== before) AppCache.saveLater(ctx, it, forced) } }
            if (forced || !sameApps(apps, fresh)) {
                // пока курсор двигают, ждём тишины 2,5 с: плитки не перестраиваются под пальцами, фокус остаётся на своём значке
                var waited = 0
                while (!forced && System.currentTimeMillis() - AppsMem.lastKeyAt < 2500L && waited < 40) { delay(400); waited++ }
                apps = fresh
            }
            AppsMem.list = apps; AppsMem.stamp = System.currentTimeMillis()
        }
    }
    // тяжёлое подключение ADB и первичная расстановка каналов - после первого кадра
    LaunchedEffect(Unit) {
        delay(1200)
        autoConnect(ctx)
        CompileBoost.runIfNeeded(ctx)
    }
    LaunchedEffect(apps.isNotEmpty()) {
        if (apps.isEmpty()) return@LaunchedEffect
        delay(900)
        val seeded = withContext(Dispatchers.IO) {
            val (ch, ins) = Channels.load(ctx) to TvInputs.list(ctx)
            // приложения для стартовых строк: свои (не системные), сначала те, у кого есть баннер
            val own = apps.filter { !it.system && it.pkg != ctx.packageName && !Cfg.isHidden(it.pkg) }.sortedBy { it.label.lowercase() }.distinctBy { it.label.lowercase() }
            val withBanner = own.filter { Banners.load(ctx, it) != null }.take(14)
            val rest = own.filter { a -> withBanner.none { it.pkg == a.pkg } }.take(14)
            val yt = listOf("com.google.android.youtube.tv", "com.google.android.youtube").firstOrNull { p -> apps.any { it.pkg == p } }
            arrayOf<Any?>(ch, ins, withBanner.map { it.pkg }, rest.map { it.pkg }, yt)
        }
        @Suppress("UNCHECKED_CAST")
        HomeStore.seed(ctx, seeded[0] as List<ChRow>, seeded[1] as List<TvIn>, seeded[2] as List<String>, seeded[3] as List<String>, seeded[4] as String?)
    }
    // новые установленные приложения сами попадают на «Дом» (настройка «Новые приложения»), берём только свежий список
    LaunchedEffect(apps, Cfg.homeAutoAdd) {
        if (apps.isEmpty() || AppsMem.stamp == 0L) return@LaunchedEffect
        delay(2000)
        withContext(Dispatchers.IO) {
            val own = apps.filter { !it.system && it.pkg != ctx.packageName && !Cfg.isHidden(it.pkg) }.map { it.pkg }
            runCatching { HomeStore.addNewApps(ctx, own, Cfg.homeAutoAdd) }
        }
    }
    // у приложения на «Доме» нет баннера (новое или без своего): один раз предлагаем создать красивый
    LaunchedEffect(apps.size, layout.rows.sumOf { it.items.size }, tick) {
        if (apps.isEmpty()) return@LaunchedEffect
        delay(2500)
        if (dlg != null || movingItem != null) return@LaunchedEffect
        val miss = withContext(Dispatchers.IO) { BannerGen.missing(ctx, apps) }
        if (miss.isNotEmpty() && dlg == null) {
            BannerGen.markOffered(ctx, miss.map { it.second.ref })
            dlg = Dlg.BannerOffer(miss.map { it.first to it.second.id })
        }
    }
    // состояние значков (Bluetooth, сеть, накопитель) читается заново каждые несколько секунд
    LaunchedEffect(Unit) { while (true) { delay(3000); statusTick++ } }
    // курсор на первый элемент: пульт сразу работает; «Домой» ещё раз возвращает в начало
    LaunchedEffect(again) {
        if (again > 0) scroll.scrollTo(0)
        var n = 0
        while (n++ < 12) {
            delay(150)
            if (runCatching { firstReq.requestFocus() }.isSuccess) break
        }
    }

    // кнопка микрофона (значок и клавиша пульта): выбор программы распознавания при первом нажатии, дальше она же
    VoiceHost { txt ->
        leaveVia(ctx, 1) { ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("from_home", true).putExtra("q", txt)) }
    }
    QuickActionsHost()
    val startVoice = { Voice.request() }
    val imgPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val id = pickFor
        pickFor = null
        if (uri != null && id != null) {
            val ok = HomeImg.save(ctx, id, uri)
            val row = HomeStore.rowOfItem(id)
            if (ok && row != null) HomeStore.updateItem(row.id, id) { it.copy(img = true) }
            if (!ok) Toast.makeText(ctx, ctx.getString(R.string.failed), Toast.LENGTH_SHORT).show()
        }
    }
    val openApp: (Entry) -> Unit = { e -> Parental.guard(ctx, e.pkg, e.label) {
        Cfg.countLaunch(e.pkg)
        runCatching { ctx.startActivity(e.launch) }.onFailure { Toast.makeText(ctx, ctx.getString(R.string.cant_open), Toast.LENGTH_SHORT).show() }
        if (AllPanel.focusInside || System.currentTimeMillis() - HomeDock.allOpenedAt < 120_000) HomeDock.afterLaunch(ctx)   // запуск из панели «Все приложения»: док по настройке закрывается
    } }
    val openMenu = {
        if (!Cfg.menuOff) {
        // «Дом» уезжает влево, меню приезжает справа (при выключенной анимации и в лёгком режиме сразу)
        leaveVia(ctx, 1) {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("from_home", true))
        (ctx as? android.app.Activity)?.overridePendingTransition(0, 0)
        }
        }
    }
    // «Домой» на «Доме»: если страница прокручена, в начало; если уже в начале, открывается меню приложений
    // реагируем только на НОВОЕ нажатие (прежнее значение при пересоздании экрана игнорируется, иначе меню открывалось бы снова и снова)
    val seenPress = remember { intArrayOf(HomeNav.press.intValue) }
    LaunchedEffect(HomeNav.press.intValue) {
        val v = HomeNav.press.intValue
        if (v != seenPress[0]) {
            seenPress[0] = v
            if (scroll.value > 0) { scroll.scrollTo(0); runCatching { firstReq.requestFocus() } } else openMenu()
        }
    }
    // когда закрывается любое окно, курсор пульта возвращается на плитку, где он был (а не прыгает наверх)
    val overlaysOpen = dlg != null || TopUi.recents.value || TopUi.notifs.value || TopUi.hdmi.value || versionsFor != null || updatesFor != null || updatesAll ||
        Voice.picking.value || Voice.capturing.value || Parental.pending != null
    val wasOpen = remember { booleanArrayOf(false) }
    LaunchedEffect(overlaysOpen) {
        if (!overlaysOpen && wasOpen[0]) {
            delay(150)
            val r = TileFocus.reqs[TileFocus.last]
            if (r != null) runCatching { r.requestFocus() }
        }
        wasOpen[0] = overlaysOpen
    }
    // «Назад» на главном экране ничего не делает; в режиме перемещения заканчивает перемещение
    BackHandler {
        if (HomeDock.hasFocus) { HomeDock.focusedPkgs.clear(); runCatching { firstReq.requestFocus() }; if (HomeDock.closeAfter(ctx)) HomeDock.setOn(ctx, false) }      // из дока «Назад» возвращает на «Дом»
        else if (movingItem != null || movingStatus != null) { movingItem = null; movingStatus = null }
        else if (AllPanel.query.isNotEmpty()) AllPanel.query = ""      // в панели «Все приложения»: первое «Назад» сбрасывает поиск, следующее возвращает наверх «Дома»
        else if (RowBack.tryBack()) { }   // курсор в строке не на первой карточке: «Назад» возвращает на первую карточку строки
        // 13.0 (просьба с 4PDA): следующее «Назад» (карточка строки уже первая) ставит курсор на первую карточку первой строки после виджетов
        else if (Cfg.backToStart && RowBack.goStart()) { }
        // зафиксированный масштаб (DeskFullMotion): прокрутка «Дома» наверх не должна зависеть от системной настройки «Масштаб анимации» (18.11.2026)
        else bgScope.launch { kotlinx.coroutines.withContext(DeskFullMotion) { scroll.animateScrollTo(0) }; runCatching { menuReq.requestFocus() } }
    }
    var folderRename by remember { mutableStateOf<String?>(null) }
    var folderAdd by remember { mutableStateOf<String?>(null) }
    // 28.0: переход между экранами «Дома»
    val screenId = Screens.current
    val screenShown = remember { arrayOf(screenId) }
    val screenAnim = remember { androidx.compose.animation.core.Animatable(1f) }
    LaunchedEffect(screenId) {
        if (screenShown[0] == screenId) return@LaunchedEffect
        screenShown[0] = screenId
        screenAnim.snapTo(0f)
        scroll.scrollTo(0)
        kotlinx.coroutines.withContext(DeskFullMotion) { screenAnim.animateTo(1f, androidx.compose.animation.core.tween(320)) }
        runCatching { firstReq.requestFocus() }
    }
    val host = remember {
        object : HostOps {
            override fun openFolder(id: String) { dlg = Dlg.OpenFolder(id) }
            override fun renameFolder(id: String) { folderRename = id }
            override fun addToFolder(id: String) { folderAdd = id }
            override fun openVersions(e: Entry) { versionsFor = e }
            override fun openUpdates(e: Entry) { updatesFor = e }
            override fun openDeskPick(e: Entry) {}
        }
    }
    CompositionLocalProvider(LocalHost provides host, LocalTh provides adaptTheme(t, layout.bg), LocalBaseTh provides t) {
        // 28.0: обои системы (в том числе живые) за «Домом»: окно становится прозрачным
        val sysWall = layout.bg.type == "system"
        val softDown by remember { androidx.compose.runtime.derivedStateOf { scroll.value > 40 } }
        SystemWallpaperWindow(sysWall)
        Box(Modifier.fillMaxSize().background(if (sysWall) androidx.compose.ui.graphics.Color.Transparent else t.bg).onPreviewKeyEvent { e ->
            // кнопки «канал вверх/вниз» (и PageUp/PageDown клавиатуры) листают экраны «Дома»
            val c = e.nativeKeyEvent.keyCode
            val d = when (c) { android.view.KeyEvent.KEYCODE_CHANNEL_UP, android.view.KeyEvent.KEYCODE_PAGE_UP -> -1; android.view.KeyEvent.KEYCODE_CHANNEL_DOWN, android.view.KeyEvent.KEYCODE_PAGE_DOWN -> 1; else -> 0 }
            if (d == 0 || Screens.list().size < 2) false else { if (e.nativeKeyEvent.action == android.view.KeyEvent.ACTION_DOWN && e.nativeKeyEvent.repeatCount == 0) Screens.step(d); true }
        }.pointerInput(Unit) {
            // долгое нажатие пальцем или мышью на пустом месте: «Добавить строку» и настройки (элементы забирают своё долгое нажатие сами)
            detectTapGestures(onLongPress = { if (dlg == null) dlg = Dlg.Empty })
        }) {
            HomeBackground(layout.bg, scrolled = { softDown })
            LiveFlyersOverlay(layout.bg)
            Column(Modifier.fillMaxSize().padding(Overscan.pad()).padding(horizontal = if (narrow) 10.dp else 32.dp, vertical = if (narrow) 10.dp else 16.dp)) {
                run {
                    Column(Modifier.fillMaxSize()) {
                        if (!Integrity.statusOk()) androidx.compose.material3.Text(androidx.compose.ui.res.stringResource(R.string.integrity_warn) + " [" + Integrity.why + "]", color = androidx.compose.ui.graphics.Color(0xFFF87171), fontSize = androidx.compose.ui.unit.TextUnit(13f, androidx.compose.ui.unit.TextUnitType.Sp))
                        // на телефоне и планшете полоска не нужна (есть системная); на ТВ и приставках показывается всегда
                        if (TopMode.visible(ctx) || TopUi.tick.intValue < 0) {
                        HomeTopBar(
                            layout.top, { statusTick + tick }, movingStatus, menuReq,   // лямбда: тик читается внутри верхней полосы, а не в теле экрана «Дом» (15.1)
                            onMenu = { openMenu() }, onVoice = { startVoice() },
                            onSearch = { q ->
                                // панель «Все приложения» включена: поиск ведёт в неё (показывает подходящие, курсор на первой плитке)
                                if (Cfg.homeAllPanel) AllPanel.search(q) else {
                                leaveVia(ctx, 1) {
                                ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("from_home", true).putExtra("q", q).putExtra("open_search", q.isBlank()))
                                (ctx as? android.app.Activity)?.overridePendingTransition(0, 0)
                                }
                                }
                            },
                            onTopLong = { dlg = Dlg.Top },      // 25.0: долгое нажатие на пустое место строки открывает одно общее окно верхней строки
                            onStatusLong = { if (it == "bt") openBluetoothSettings(ctx) else if (it in TopOrder.BUTTONS) dlg = Dlg.TopItem(it) else dlg = Dlg.Status(it) },
                            onStatusMoveKey = { id, k ->
                                when (k) {
                                    Key.DirectionLeft -> { HomeStore.moveStatus(id, -1); true }
                                    Key.DirectionRight -> { HomeStore.moveStatus(id, 1); true }
                                    else -> true
                                }
                            },
                            onStatusStep = { id, d -> dlg = null; HomeStore.moveStatus(id, d) },
                            onStatusMoveEnd = { movingStatus = null },
                        )
                        }
                        val screens = Screens.list()
                        if (screens.size > 1) androidx.compose.foundation.lazy.LazyRow(
                            Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.CenterHorizontally),
                        ) {
                            items(screens.size) { i ->
                                val s = screens[i]
                                // открытый экран: нажатие открывает окно экранов (название, переход, порядок)
                                Chip(Screens.title(ctx, s, i), s.id == screenId) { if (s.id == screenId) dlg = Dlg.Screens else Screens.switch(s.id) }
                            }
                        }
                        // на телефоне и планшете: свайп вверх по экрану открывает меню приложений (прокручивать больше нечего - «лишнее» движение уходит сюда)
                        val swipeMenu = remember {
                            object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
                                var acc = 0f
                                override fun onPreScroll(available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource) = androidx.compose.ui.geometry.Offset.Zero
                                override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                                    if (source == androidx.compose.ui.input.nestedscroll.NestedScrollSource.Drag) {
                                        acc = if (available.y < 0) acc + available.y else 0f
                                        if (acc < -140f && !TopMode.isTv(ctx)) { acc = 0f; openMenu() }
                                    }
                                    return androidx.compose.ui.geometry.Offset.Zero
                                }
                                override suspend fun onPostFling(consumed: androidx.compose.ui.unit.Velocity, available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity { acc = 0f; return androidx.compose.ui.unit.Velocity.Zero }
                            }
                        }
                        // видимая высота области «Дома» нужна панели «Все приложения»: она занимает её целиком (сетка прокручивается внутри)
                        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f)) {
                        // док занимает нижнюю полосу: область прокрутки заканчивается над ним, плитки нижней строки не прячутся под док
                        @Suppress("UNUSED_VARIABLE") val dockRev0 = HomeDock.rev.intValue
                        HomeDock.uiCfg = androidx.compose.ui.platform.LocalConfiguration.current     // ширина дока в тех же dp, что и экран
                        // «Оставлять» (по умолчанию): под док зарезервировано место, ряды сдвинуты (зазоры между рядами уменьшены на высоту дока) и док их не перекрывает;
                        // «Закрывать после запуска»: док появляется поверх рядов, места под него нет
                        val dockKeep = HomeDock.on(ctx) && !HomeDock.closeAfter(ctx)
                        val dockPad = if (dockKeep) HomeDock.heightDp(ctx).dp else 0.dp
                        val layoutShown0 = if (dockKeep && layout.rows.size > 1) layout.copy(rowGap = (layout.rowGap - HomeDock.heightDp(ctx) / (layout.rows.size - 1)).coerceAtLeast(6)) else layout
                        val gapCut = remember { androidx.compose.runtime.mutableIntStateOf(0) }
                        val layoutShown = if (layoutShown0.rows.size > 1 && gapCut.intValue > 0) layoutShown0.copy(rowGap = (layoutShown0.rowGap - gapCut.intValue).coerceAtLeast(2)) else layoutShown0
                        val viewH = maxHeight - dockPad
                        Column(Modifier.fillMaxSize().padding(bottom = dockPad).nestedScroll(swipeMenu).verticalScroll(scroll)) {
                            // поля сверху и снизу: выбранный элемент увеличивается и не должен обрезаться краем прокручиваемой области
                            @Suppress("UNUSED_VARIABLE") val dockRev = HomeDock.rev.intValue
                            FitGap(viewH, layoutShown0.rowGap, layoutShown.rowGap, (layoutShown.rows.size - 1).coerceAtLeast(0), gapCut) { FitHeight(viewH, dockKeep) {      // 26.11.2026: не помещается по высоте: сначала сжимается зазор между строками (а не масштаб)
                            val kind = screens.firstOrNull { it.id == screenId }?.anim ?: 0
                            Column(Modifier.padding(top = 10.dp, bottom = 10.dp).graphicsLayer {
                                val p = screenAnim.value
                                if (p < 1f) when (kind) {
                                    0 -> alpha = p
                                    1 -> { translationX = (1f - p) * size.width * 0.4f; alpha = p }
                                    2 -> { scaleX = 0.85f + 0.15f * p; scaleY = scaleX; alpha = p }
                                }
                            }) {
                                HomeRowsView(
                                    layoutShown, apps, tick, refreshTick, movingItem, firstReq,
                                    openApp = openApp, openMenu = { openMenu() }, onDlg = { dlg = it }, onMoveEnd = { movingItem = null }, onMoveStart = { dlg = null; movingItem = it },
                                    panelH = (viewH - 40.dp).coerceAtLeast(260.dp),
                                )
                            }
                            } }
                        }
                        }
                    }
                }
            }
            TileDragOverlay(scroll)
            val topOnScreen = rememberOnScreen()
            (dlg as? Dlg.OpenFolder)?.let { d -> FolderDialog(d.id, apps, null, { e -> if (e != null) dlg = Dlg.AppActions(e.pkg) }, openApp) { dlg = null } }
            folderRename?.let { RenameFolderDialog(it) { folderRename = null } }
            folderAdd?.let { AddToFolderDialog(it, apps) { folderAdd = null } }
            if (topOnScreen && TopUi.recents.value) RecentsDialog(apps, openApp) { TopUi.recents.value = false }
            if (topOnScreen && TopUi.notifs.value) NotificationsDialog { TopUi.notifs.value = false }
            TopUi.appAct.value?.let { p -> if (topOnScreen) AppActionDialog(p) { TopUi.appAct.value = null } }
            if (topOnScreen && TopUi.hdmi.value) HdmiDialog { TopUi.hdmi.value = false }
            // 25.0: из «Настроек программы» (Главный экран, Верхняя строка) сразу открывается окно верхней строки
            LaunchedEffect(TopUi.openTop.value) { if (TopUi.openTop.value) { TopUi.openTop.value = false; dlg = Dlg.Top } }
            LaunchedEffect(TopUi.emptyMenu.value) { if (TopUi.emptyMenu.value) { TopUi.emptyMenu.value = false; if (dlg == null) dlg = Dlg.Empty } }
            ownTilePick?.let { tid ->
                FilePickDialog("image", onPick = { uri ->
                    ownTilePick = null; pickFor = null
                    val ok = HomeImg.save(ctx, tid, uri)
                    val row = HomeStore.rowOfItem(tid)
                    if (ok && row != null) HomeStore.updateItem(row.id, tid) { it.copy(img = true) }
                    if (!ok) Toast.makeText(ctx, ctx.getString(R.string.failed), Toast.LENGTH_SHORT).show()
                }, onSystem = {
                    ownTilePick = null
                    runCatching { imgPicker.launch("image/*") }.onFailure { pickFor = null; Toast.makeText(ctx, ctx.getString(R.string.icon_no_picker), Toast.LENGTH_LONG).show() }
                }, onClose = { ownTilePick = null; pickFor = null })
            }
            // 26.11.2026 (владелица): плашка-подсказка режима перемещения внизу убрана, как и тосты об успехе
            // 28.0: замок «Дома»: вместо окна изменения спрашивается код (или говорится, что изменения запрещены)
            var lockRev by remember { mutableStateOf(0) }
            if (lockRev >= 0 && HomeLock.locked && HomeLock.guards(dlg)) HomeLockGate({ lockRev++ }, { dlg = null }) else HomeDialogs(
                dlg, apps, { dlg = it },
                startMove = { movingItem = it }, startMoveStatus = { movingStatus = it },
                pickImage = { id ->
                    // свой выбор из папок wallpaper, DCIM, Pictures, Download; системное окно остаётся запасным (кнопка в окне выбора)
                    pickFor = id
                    dlg = null
                    ownTilePick = id
                },
                refreshWeather = { refreshTick++ },
                addAppWidget = addAppWidget,
                configureWidget = configureWidget,
                openUpdates = { updatesAll = true },
                disableHome = {
                    bgScope.launch {
                        val r = HomeModule.disable(ctx)
                        if (r.isEmpty()) {
                            ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            (ctx as? android.app.Activity)?.finish()
                        } else Toast.makeText(ctx, ctx.getString(if (r == HomeModule.NEED_MENU) R.string.home_module_need_menu else R.string.home_module_off_fail), Toast.LENGTH_LONG).show()
                    }
                },
            )
        }
        ParentalHost()
        versionsFor?.let { e -> HalfUi { VersionsDialog(e.pkg, e.label) { versionsFor = null } } }
        updatesFor?.let { e -> HalfUi { UpdatesDialog(e.pkg, e.label) { updatesFor = null } } }
        if (updatesAll) HalfUi { UpdatesAllDialog { updatesAll = false } }
    }
}
