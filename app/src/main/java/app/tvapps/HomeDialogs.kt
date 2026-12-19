package app.tvapps

import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun onOff(b: Boolean, on: String, off: String) = if (b) on else off

/** Образец цвета для окон: круг с тонким тёмным ободком (белый и светлые цвета видны и на светлом окне). */
private fun colorDot(argb: Int): androidx.compose.ui.graphics.ImageBitmap {
    val sz = 64
    val bm = android.graphics.Bitmap.createBitmap(sz, sz, android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bm)
    val pt = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    pt.style = android.graphics.Paint.Style.FILL; pt.color = argb
    c.drawCircle(sz / 2f, sz / 2f, sz / 2f - 4f, pt)
    pt.style = android.graphics.Paint.Style.STROKE; pt.strokeWidth = 4f; pt.color = 0xFF64748B.toInt()
    c.drawCircle(sz / 2f, sz / 2f, sz / 2f - 4f, pt)
    return bm.asImageBitmap()
}

/** Цвета обводки плитки: 0 - цвет программы (акцент темы), дальше готовые цвета. */
private val BORDER_COLORS = listOf(0L, 0xFFFFFFFFL, 0xFF000000L, 0xFFEF4444L, 0xFFF97316L, 0xFFFACC15L, 0xFF22C55EL, 0xFF06B6D4L, 0xFF3B82F6L, 0xFFA855F7L, 0xFFEC4899L)
private val BORDER_NAMES = listOf(
    R.string.bd_c0, R.string.bd_c1, R.string.bd_c2, R.string.bd_c3, R.string.bd_c4, R.string.bd_c5,
    R.string.bd_c6, R.string.bd_c7, R.string.bd_c8, R.string.bd_c9, R.string.bd_c10,
)

/** Всё, что нужно ветвям окон «Дома»: ветви вынесены в отдельные функции, чтобы одна функция не превышала лимит компилятора ART. */
private class HdEnv(
    val ctx: android.content.Context, val scope: kotlinx.coroutines.CoroutineScope, val apps: List<Entry>, val setDlg: (Dlg?) -> Unit, val close: () -> Unit,
    val updatesFooter: Opt, val openAppSettings: () -> Unit, val on: String, val off: String,
    val startMove: (String) -> Unit, val startMoveStatus: (String) -> Unit, val pickImage: (String) -> Unit, val refreshWeather: () -> Unit,
    val addAppWidget: (String, Int, android.appwidget.AppWidgetProviderInfo) -> Unit, val disableHome: () -> Unit,
    val openUpdates: () -> Unit, val configureWidget: (String) -> Boolean,
    val lookAllS: androidx.compose.runtime.MutableState<Boolean>, val wgAllS: androidx.compose.runtime.MutableState<Boolean>,
)

/** Все окна настроек «Дома»: открывается нужное по [dlg]. Изменения сразу пишутся в [HomeStore]. */
@Composable
internal fun HomeDialogs(
    dlg: Dlg?, apps: List<Entry>, setDlg: (Dlg?) -> Unit,
    startMove: (String) -> Unit, startMoveStatus: (String) -> Unit, pickImage: (String) -> Unit, refreshWeather: () -> Unit,
    addAppWidget: (String, Int, android.appwidget.AppWidgetProviderInfo) -> Unit, disableHome: () -> Unit,
    openUpdates: () -> Unit = {},
    configureWidget: (String) -> Boolean = { false },
) {
    val ctx = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // «Оформление»: менять только этот значок или все значки строки
    val lookAllS = remember { mutableStateOf(false) }
    val wgAllS = remember { mutableStateOf(false) }
    val close = { setDlg(null) }
    // строка «Обновления» внизу начальных окон: проверка обновлений приложений даже при выключенном меню (кнопка есть только в меню)
    val updatesFooter = Opt(stringResource(R.string.upd_cell)) { close(); openUpdates() }
    // «Настройки программы»: открывают настройки меню (тема, резервная копия, ADB, переключатели модулей); работают и при выключенном меню
    val openAppSettings = {
        close()
        leaveVia(ctx, 1) { ctx.startActivity(android.content.Intent(ctx, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("from_home", true).putExtra("screen", "settings")) }
    }
    val on = stringResource(R.string.on)
    val off = stringResource(R.string.off)
    val e = HdEnv(ctx, scope, apps, setDlg, close, updatesFooter, openAppSettings, on, off, startMove, startMoveStatus, pickImage, refreshWeather, addAppWidget, disableHome, openUpdates, configureWidget, lookAllS, wgAllS)
    when (dlg) {
        null -> {}
        is Dlg.ItemD -> HdItemD(dlg, e)
        is Dlg.IconEdit -> IconEditDialog(dlg, pickImage, setDlg, close)
        is Dlg.Look -> HdLook(dlg, e)
        is Dlg.Label -> HdLabel(dlg, e)
        is Dlg.RowD -> HdRowD(dlg, e)
        is Dlg.AddRow -> HdAddRow(dlg, e)
        is Dlg.AddItem -> HdAddItem(dlg, e)
        is Dlg.PickApps -> HdPickApps(dlg, e)
        is Dlg.PickHdmi -> HdPickHdmi(dlg, e)
        is Dlg.CardSource -> HdCardSource(dlg, e)
        is Dlg.CatQuery -> HdCatQuery(dlg, e)
        is Dlg.Rename -> HdRename(dlg, e)
        is Dlg.WidgetD -> HdWidgetD(dlg, e)
        is Dlg.WidgetEdge -> HdWidgetEdge(dlg, e)
        is Dlg.WidgetStyle -> WidgetStyleDialog(dlg, setDlg)
        is Dlg.WidgetType -> HdWidgetType(dlg, e)
        is Dlg.WidgetRestore -> HdWidgetRestore(dlg, e)
        is Dlg.AppWidgetPick -> HdAppWidgetPick(dlg, e)
        Dlg.Empty -> HdEmpty(e)
        is Dlg.PickFolder -> {
            val opts = Cfg.folders.map { f -> Opt(f.name) { HomeStore.addItem(dlg.rowId, HItem(HomeStore.newId("i"), "folder", f.id, mode = HomeStore.row(dlg.rowId)?.itemMode ?: "banner")); close() } } +
                Opt(stringResource(R.string.folder_new_home)) { setDlg(Dlg.NewFolder(dlg.rowId)) }
            ListDialog(stringResource(R.string.add_folder), opts, close)
        }
        is Dlg.NewFolder -> NewHomeFolderDialog(apps, { id -> HomeStore.addItem(dlg.rowId, HItem(HomeStore.newId("i"), "folder", id, mode = HomeStore.row(dlg.rowId)?.itemMode ?: "banner")); close() }, close)
        is Dlg.OpenFolder -> {}
        is Dlg.RowTemplates -> RowTemplatesDialog(dlg.rowId) { setDlg(Dlg.RowD(dlg.rowId)) }
        Dlg.Screens -> ScreensDialog(apps, close)
        Dlg.LookShare -> LookShareDialog(close)
        is Dlg.Shortcut -> ShortcutDialog(dlg.rowId, apps, close)
        is Dlg.WidgetQr -> WidgetQrDialog(HomeStore.row(dlg.rowId)?.slots?.getOrNull(dlg.slot)?.ref.orEmpty(), { v -> HomeStore.updateSlot(dlg.rowId, dlg.slot) { it.copy(ref = v) }; close() }, close)
        Dlg.Screen -> HomeScreenDialog(setDlg, close, disableHome)
        is Dlg.MoveToRow -> HdMoveToRow(dlg, e)
        is Dlg.WidgetCity -> HdWidgetCity(dlg, e)
        is Dlg.Status -> HdStatus(dlg, e)
        Dlg.Top -> HdTop(e)
        Dlg.PickTopApp -> HdPickTopApp(e)
        Dlg.Order -> HdOrder(e)
        Dlg.Alarms -> AlarmsDialog(setDlg) { setDlg(Dlg.Order) }
        is Dlg.AlarmEdit -> AlarmEditDialog(dlg.id, setDlg)
        is Dlg.TopItem -> HdTopItem(dlg, e)
        is Dlg.Bg -> BgDialogHost(false) { setDlg(dlg.back) }      // «Назад» ведёт туда, откуда открыли
        is Dlg.AppActions -> HdAppActions(dlg, e)
        is Dlg.BannerStyle -> HdBannerStyle(dlg, e)
        is Dlg.BannerOffer -> HdBannerOffer(dlg, e)
    }
}

@Composable
private fun HdItemD(dlg: Dlg.ItemD, e: HdEnv) {
    val ctx = e.ctx; val scope = e.scope; val apps = e.apps; val setDlg = e.setDlg; val close = e.close; val updatesFooter = e.updatesFooter
    val openAppSettings = e.openAppSettings; val on = e.on; val off = e.off; val startMove = e.startMove; val startMoveStatus = e.startMoveStatus
    val pickImage = e.pickImage; val refreshWeather = e.refreshWeather; val addAppWidget = e.addAppWidget; val disableHome = e.disableHome
    val openUpdates = e.openUpdates; val configureWidget = e.configureWidget
    var lookAll by e.lookAllS
    var wgAll by e.wgAllS
            val row = HomeStore.row(dlg.rowId)
            val item = row?.items?.firstOrNull { it.id == dlg.itemId }
            val auto = item == null
            val ref = item?.ref ?: dlg.itemId.removePrefix("a:")
            val entry = apps.firstOrNull { it.pkg == ref }
            val name = item?.label?.ifBlank { null } ?: entry?.label ?: when (item?.kind) {
                "menu" -> stringResource(R.string.home_all_btn); "settings" -> stringResource(R.string.settings); else -> ref
            }
            val opts = buildList {
                add(Opt(stringResource(R.string.d_program_settings)) { openAppSettings() })      // настройки программы - первой строкой
                add(Opt(stringResource(R.string.d_screen)) { setDlg(Dlg.Screen) })      // настройки «Дома» - второй
                if (!auto) {
                    add(Opt(stringResource(R.string.d_move)) { close(); startMove(dlg.itemId) })
                    add(Opt(stringResource(R.string.d_to_row)) { setDlg(Dlg.MoveToRow(dlg.itemId)) })
                    add(Opt(stringResource(R.string.icon_edit)) { setDlg(Dlg.IconEdit(dlg.rowId, dlg.itemId)) })
                    add(Opt(stringResource(R.string.d_look)) { setDlg(Dlg.Look(dlg.rowId, dlg.itemId)) })
                }
                if (entry != null) add(Opt(stringResource(if (Cfg.isFavorite(entry.pkg)) R.string.d_unfav else R.string.d_fav)) { Cfg.toggleFavorite(entry.pkg); close() })
                if (entry != null) add(Opt(stringResource(R.string.d_actions)) { setDlg(Dlg.AppActions(entry.pkg)) })
                if (entry != null) add(Opt(stringResource(R.string.d_info)) {
                    close()
                    runCatching {
                        ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + entry.pkg)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    }.onFailure { Toast.makeText(ctx, ctx.getString(R.string.no_settings_page), Toast.LENGTH_SHORT).show() }
                })
                if (!auto) add(Opt(stringResource(R.string.d_remove), danger = true) { HomeStore.removeItem(dlg.rowId, dlg.itemId); close() })
                add(Opt(stringResource(R.string.d_add_here)) { setDlg(Dlg.AddItem(dlg.rowId)) })
                add(Opt(stringResource(R.string.row_add_below)) { setDlg(Dlg.AddRow(dlg.rowId)) })
                add(Opt(stringResource(R.string.d_row_settings)) { setDlg(Dlg.RowD(dlg.rowId)) })
                add(Opt(stringResource(R.string.wifi_title) + "…") { close(); WifiReceive.open = true })
                add(Opt(stringResource(R.string.d_android)) { close(); openSys(ctx, android.provider.Settings.ACTION_SETTINGS) })
            }
            ListDialog(name, opts, close, footer = updatesFooter)
}

@Composable
private fun HdLook(dlg: Dlg.Look, e: HdEnv) {
    val ctx = e.ctx; val scope = e.scope; val apps = e.apps; val setDlg = e.setDlg; val close = e.close; val updatesFooter = e.updatesFooter
    val openAppSettings = e.openAppSettings; val on = e.on; val off = e.off; val startMove = e.startMove; val startMoveStatus = e.startMoveStatus
    val pickImage = e.pickImage; val refreshWeather = e.refreshWeather; val addAppWidget = e.addAppWidget; val disableHome = e.disableHome
    val openUpdates = e.openUpdates; val configureWidget = e.configureWidget
    var lookAll by e.lookAllS
    var wgAll by e.wgAllS
            val row = HomeStore.row(dlg.rowId)
            val item = row?.items?.firstOrNull { it.id == dlg.itemId }
            if (item == null) { close(); return }
            val set = { f: (HItem) -> HItem ->
                if (lookAll) HomeStore.updateRow(dlg.rowId) { r -> r.copy(items = r.items.map(f)) } else HomeStore.updateItem(dlg.rowId, dlg.itemId, f)
            }
            // режим «все значки строки»: оформление всех значков сразу выравнивается по значку, на котором открыто окно (чтобы подписи не врали)
            LaunchedEffect(dlg.itemId, lookAll) {
                if (lookAll) HomeStore.updateRow(dlg.rowId) { r ->
                    r.copy(items = r.items.map { it.copy(radius = item.radius, bg = item.bg, shadow = item.shadow, borderW = item.borderW, borderC = item.borderC, borderHover = item.borderHover) })
                }
            }
            val accent = LocalTh.current.accent
            val ci = BORDER_COLORS.indexOf(item.borderC).coerceAtLeast(0)
            val swatch = remember(ci, accent) {
                colorDot(if (ci == 0) accent.toArgb() else BORDER_COLORS[ci].toInt())
            }
            val opts = listOf(
                Opt(stringResource(R.string.look_scope), if (lookAll) stringResource(R.string.look_scope_all) else stringResource(R.string.look_scope_one), onClick = { lookAll = !lookAll }),
                Opt(stringResource(R.string.look_view), if (item.mode == "banner") stringResource(R.string.look_banner) else stringResource(R.string.look_icon), onClick = {
                    val m = if (item.mode == "banner") "icon" else "banner"
                    set { it.copy(mode = m) }
                }),
                Opt(stringResource(R.string.look_img), onOff(item.img, stringResource(R.string.look_img_set), stringResource(R.string.look_img_none)), onClick = { pickImage(item.id) }),
                Opt(stringResource(R.string.bn_make), onClick = { setDlg(Dlg.BannerStyle(dlg.rowId, dlg.itemId)) }),
                Opt(stringResource(R.string.look_img_clear), onClick = { HomeImg.delete(item.id); set { it.copy(img = false) } }),
                Opt(stringResource(R.string.look_radius), "${item.radius}", { val v = (item.radius - 1).coerceAtLeast(0); set { it.copy(radius = v) } }, { val v = (item.radius + 1).coerceAtMost(48); set { it.copy(radius = v) } }),
                Opt(
                    stringResource(R.string.look_bg),
                    when (item.bg) { 1 -> stringResource(R.string.look_bg_clear); 2 -> stringResource(R.string.look_bg_card); else -> stringResource(R.string.look_bg_auto) },
                    onClick = { val v = (item.bg + 1) % 3; set { it.copy(bg = v) } },
                ),
                Opt(stringResource(R.string.look_shadow), onOff(item.shadow, on, off), onClick = { val v = !item.shadow; set { it.copy(shadow = v) } }),
                Opt(
                    stringResource(R.string.bd_width), if (item.borderW == 0) off else "${item.borderW}",
                    { val v = (item.borderW - 1).coerceAtLeast(0); set { it.copy(borderW = v) } }, { val v = (item.borderW + 1).coerceAtMost(12); set { it.copy(borderW = v) } },
                ),
                Opt(stringResource(R.string.bd_when), onOff(item.borderHover, stringResource(R.string.bd_hover), stringResource(R.string.bd_always)), onClick = { val v = !item.borderHover; set { it.copy(borderHover = v) } }),
                Opt(
                    stringResource(R.string.bd_color), stringResource(BORDER_NAMES[ci]),
                    { val v = BORDER_COLORS[(ci + BORDER_COLORS.size - 1) % BORDER_COLORS.size]; set { it.copy(borderC = v) } },
                    { val v = BORDER_COLORS[(ci + 1) % BORDER_COLORS.size]; set { it.copy(borderC = v) } },
                    icon = swatch,
                ),
                Opt(stringResource(R.string.look_name), item.label, onClick = { setDlg(Dlg.Label(dlg.rowId, dlg.itemId)) }),
            )
            ListDialog(stringResource(R.string.look_title), opts, { setDlg(Dlg.ItemD(dlg.rowId, dlg.itemId)) })
}

@Composable
private fun HdLabel(dlg: Dlg.Label, e: HdEnv) {
    val ctx = e.ctx; val scope = e.scope; val apps = e.apps; val setDlg = e.setDlg; val close = e.close; val updatesFooter = e.updatesFooter
    val openAppSettings = e.openAppSettings; val on = e.on; val off = e.off; val startMove = e.startMove; val startMoveStatus = e.startMoveStatus
    val pickImage = e.pickImage; val refreshWeather = e.refreshWeather; val addAppWidget = e.addAppWidget; val disableHome = e.disableHome
    val openUpdates = e.openUpdates; val configureWidget = e.configureWidget
    var lookAll by e.lookAllS
    var wgAll by e.wgAllS
            val item = HomeStore.row(dlg.rowId)?.items?.firstOrNull { it.id == dlg.itemId }
            TextDialog(stringResource(R.string.look_name), item?.label.orEmpty(), stringResource(R.string.look_name_hint), { v ->
                HomeStore.updateItem(dlg.rowId, dlg.itemId) { it.copy(label = v) }
                setDlg(Dlg.Look(dlg.rowId, dlg.itemId))
            }, { setDlg(Dlg.Look(dlg.rowId, dlg.itemId)) })
}

@Composable
private fun HdRowD(dlg: Dlg.RowD, e: HdEnv) {
    val ctx = e.ctx; val scope = e.scope; val apps = e.apps; val setDlg = e.setDlg; val close = e.close; val updatesFooter = e.updatesFooter
    val openAppSettings = e.openAppSettings; val on = e.on; val off = e.off; val startMove = e.startMove; val startMoveStatus = e.startMoveStatus
    val pickImage = e.pickImage; val refreshWeather = e.refreshWeather; val addAppWidget = e.addAppWidget; val disableHome = e.disableHome
    val openUpdates = e.openUpdates; val configureWidget = e.configureWidget
    var lookAll by e.lookAllS
    var wgAll by e.wgAllS
            val row = HomeStore.row(dlg.rowId)
            if (row == null) { close(); return }
            var sure by remember(dlg.rowId) { mutableStateOf(false) }
            val upd = { f: (HRow) -> HRow -> HomeStore.updateRow(row.id, f) }
            val autoNames = listOf("" to stringResource(R.string.auto_none), "fav" to stringResource(R.string.auto_fav), "recent" to stringResource(R.string.auto_recent), "hdmi" to stringResource(R.string.auto_hdmi), "new" to stringResource(R.string.auto_new))
            val opts = buildList {
                add(Opt(stringResource(R.string.d_program_settings)) { openAppSettings() })      // настройки программы - первой строкой
                add(Opt(stringResource(R.string.d_screen)) { setDlg(Dlg.Screen) })      // настройки «Дома» - второй
                add(Opt(stringResource(R.string.row_title), row.title, onClick = { setDlg(Dlg.Rename(row.id)) }))
                add(Opt(stringResource(R.string.row_title_visible), onOff(row.showTitle, on, off), onClick = { upd { it.copy(showTitle = !it.showTitle) } }))
                when (row.kind) {
                    "apps" -> {
                        add(Opt(stringResource(R.string.row_size_icons), "${row.size}", { upd { it.copy(size = (it.size - 1).coerceAtLeast(32)) } }, { upd { it.copy(size = (it.size + 1).coerceAtMost(180)) } }, range = 32..180))
                        add(Opt(stringResource(R.string.row_fit), onOff(row.fit, on, off), onClick = { upd { it.copy(fit = !it.fit) } }))
                        add(Opt(stringResource(R.string.align_stretch), if (row.align == 0) "✓" else "", onClick = { upd { it.copy(align = 0) } }))
                        add(Opt(stringResource(R.string.align_keep), choices = ChoiceSpec(listOf(stringResource(R.string.align_left), stringResource(R.string.align_center), stringResource(R.string.align_right)), if (row.align in 1..3) row.align - 1 else -1) { i -> upd { it.copy(align = i + 1) } }))
                        if (row.fit) add(Opt(stringResource(R.string.row_perline), if (row.perLine == 0) stringResource(R.string.perline_auto) else "${row.perLine}", { upd { it.copy(perLine = (it.perLine - 1).coerceAtLeast(0)) } }, { upd { it.copy(perLine = (it.perLine + 1).coerceAtMost(40)) } }, range = 0..40))
                        add(Opt(stringResource(R.string.row_wrap), onOff(row.wrap, on, off), onClick = { upd { it.copy(wrap = !it.wrap) } }))
                        add(Opt(stringResource(R.string.row_inherit), onOff(row.inherit, on, off), onClick = { upd { it.copy(inherit = !it.inherit) } }))
                        add(Opt(stringResource(R.string.row_itemmode), if (row.itemMode == "banner") stringResource(R.string.look_banner) else stringResource(R.string.look_icon), onClick = {
                            val m = if (row.itemMode == "banner") "icon" else "banner"
                            upd { r -> r.copy(itemMode = m, items = r.items.map { i -> i.copy(mode = m, showLabel = m == "icon") }) }
                        }))
                        add(Opt(stringResource(R.string.row_labels), onOff(row.labels, on, off), onClick = { upd { it.copy(labels = !it.labels) } }))
                        add(Opt(stringResource(R.string.row_add_item), onClick = { setDlg(Dlg.AddItem(row.id)) }))
                        add(Opt(stringResource(R.string.row_auto), autoNames.firstOrNull { it.first == row.auto }?.second.orEmpty(), onClick = {
                            val i = autoNames.indexOfFirst { it.first == row.auto }
                            upd { it.copy(auto = autoNames[(i + 1) % autoNames.size].first) }
                        }))
                        if (row.auto.isNotEmpty()) add(Opt(stringResource(R.string.row_count), "${row.count}", { upd { it.copy(count = (it.count - 1).coerceAtLeast(1)) } }, { upd { it.copy(count = (it.count + 1).coerceAtMost(40)) } }, range = 1..40))
                    }
                    "cards" -> {
                        add(Opt(stringResource(R.string.row_size_cards), "${row.size}", { upd { it.copy(size = (it.size - 1).coerceAtLeast(50)) } }, { upd { it.copy(size = (it.size + 1).coerceAtMost(260)) } }, range = 50..260))
                        add(Opt(stringResource(R.string.row_fit), onOff(row.fit, on, off), onClick = { upd { it.copy(fit = !it.fit) } }))
                        add(Opt(stringResource(R.string.align_stretch), if (row.align == 0) "✓" else "", onClick = { upd { it.copy(align = 0) } }))
                        add(Opt(stringResource(R.string.align_keep), choices = ChoiceSpec(listOf(stringResource(R.string.align_left), stringResource(R.string.align_center), stringResource(R.string.align_right)), if (row.align in 1..3) row.align - 1 else -1) { i -> upd { it.copy(align = i + 1) } }))
                        if (row.fit) add(Opt(stringResource(R.string.row_perline), if (row.perLine == 0) stringResource(R.string.perline_auto) else "${row.perLine}", { upd { it.copy(perLine = (it.perLine - 1).coerceAtLeast(0)) } }, { upd { it.copy(perLine = (it.perLine + 1).coerceAtMost(40)) } }, range = 0..40))
                        add(Opt(stringResource(R.string.row_source), onClick = { setDlg(Dlg.CardSource(row.id)) }, value = sourceName(ctx, row.auto)))
                        if (row.auto.startsWith("cat:")) add(Opt(stringResource(R.string.cq_menu), row.auto.substringAfter('|', ""), onClick = { setDlg(Dlg.CatQuery(row.id, row.auto.removePrefix("cat:").substringBefore('|'))) }))
                        add(Opt(stringResource(R.string.row_count), "${row.count}", { upd { it.copy(count = (it.count - 1).coerceAtLeast(1)) } }, { upd { it.copy(count = (it.count + 1).coerceAtMost(60)) } }, range = 1..60))
                        add(Opt(stringResource(R.string.row_aspect), row.aspect, onClick = {
                            val l = listOf("16:9", "1:1", "2:3")
                            upd { it.copy(aspect = l[(l.indexOf(it.aspect) + 1) % l.size]) }
                        }))
                    }
                    else -> {
                        add(Opt(stringResource(R.string.row_slots), "${row.slots.size}", { HomeStore.setSlotCount(row.id, row.slots.size - 1) }, { HomeStore.setSlotCount(row.id, row.slots.size + 1) }))
                        add(Opt(stringResource(R.string.row_size_widgets), "${row.size}", { HomeStore.updateRow(row.id) { it.copy(size = (it.size - 1).coerceAtLeast(60)) } }, { HomeStore.updateRow(row.id) { it.copy(size = (it.size + 1).coerceAtMost(320)) } }, range = 60..320))
                        // оформление виджетов прямо в настройках строки (всем виджетам строки сразу); по одному: долгое нажатие на виджет
                        val w0 = row.slots.firstOrNull()
                        if (w0 != null) {
                            val allW = { f: (HWidget) -> HWidget -> upd { r -> r.copy(slots = r.slots.map(f)) } }
                            val rci = BORDER_COLORS.indexOf(w0.borderC).coerceAtLeast(0)
                            val rAccent = LocalTh.current.accent
                            val rsw = remember(rci, rAccent) {
                                colorDot(if (rci == 0) rAccent.toArgb() else BORDER_COLORS[rci].toInt())
                            }
                            add(Opt(stringResource(R.string.look_radius), "${w0.radius}", { val v = (w0.radius - 1).coerceAtLeast(0); allW { it.copy(radius = v) } }, { val v = (w0.radius + 1).coerceAtMost(60); allW { it.copy(radius = v) } }, range = 0..60))
                            add(Opt(stringResource(R.string.bd_width), if (w0.borderW == 0) off else "${w0.borderW}", { val v = (w0.borderW - 1).coerceAtLeast(0); allW { it.copy(borderW = v) } }, { val v = (w0.borderW + 1).coerceAtMost(12); allW { it.copy(borderW = v) } }, range = 0..12))
                            add(Opt(stringResource(R.string.bd_when), onOff(w0.borderHover, stringResource(R.string.bd_hover), stringResource(R.string.bd_always)), onClick = { val v = !w0.borderHover; allW { it.copy(borderHover = v) } }))
                            add(Opt(stringResource(R.string.bd_color), stringResource(BORDER_NAMES[rci]),
                                { val v = BORDER_COLORS[(rci + BORDER_COLORS.size - 1) % BORDER_COLORS.size]; allW { it.copy(borderC = v) } },
                                { val v = BORDER_COLORS[(rci + 1) % BORDER_COLORS.size]; allW { it.copy(borderC = v) } }, icon = rsw))
                        }
                    }
                }
                if (row.kind == "apps" || row.kind == "cards") add(Opt(stringResource(R.string.row_big), onOff(row.big, on, off), onClick = { upd { it.copy(big = !it.big) } }))
                if (row.kind == "apps") {
                    val packs = remember { listOf("" to "") + IconPacks.installed(ctx) }
                    val pi = packs.indexOfFirst { it.first == row.pack }.coerceAtLeast(0)
                    fun go(n: Int) { upd { it.copy(pack = packs[(pi + n + packs.size) % packs.size].first) } }
                    if (packs.size > 1) add(Opt(stringResource(R.string.row_pack), if (pi == 0) stringResource(R.string.row_pack_same) else packs[pi].second, { go(-1) }, { go(1) }, onClick = { go(1) }))
                }
                add(Opt(stringResource(R.string.row_top), "${row.top}", { upd { it.copy(top = (it.top - 10).coerceAtLeast(0)) } }, { upd { it.copy(top = (it.top + 10).coerceAtMost(600)) } }, range = 0..600))
                add(Opt(stringResource(R.string.row_look_all)) { RowLook.toAll(row.id); Toast.makeText(ctx, ctx.getString(R.string.row_look_all_ok), Toast.LENGTH_SHORT).show() })
                add(Opt(stringResource(R.string.tpl_title) + "…") { setDlg(Dlg.RowTemplates(row.id)) })
                // фон строки как у дока (просьба владелицы 26.11.2026): нет, стекло прозрачное, стекло матовое, тёмный
                val bgNames = listOf(R.string.row_bg_0, R.string.row_bg_1, R.string.row_bg_2, R.string.row_bg_3).map { stringResource(it) }
                add(Opt(stringResource(R.string.row_bg), bgNames[row.bgMode.coerceIn(0, 3)], onClick = { upd { it.copy(bgMode = (it.bgMode + 1) % 4) } }))
                // обводка этой строки: толщина, цвет, скругление (просьба с 4PDA)
                val oci = BORDER_COLORS.indexOf(row.outC).coerceAtLeast(0)
                add(Opt(stringResource(R.string.row_outline), if (row.outW == 0) stringResource(R.string.off) else "${row.outW}",
                    { upd { it.copy(outW = (it.outW - 1).coerceAtLeast(0)) } }, { upd { it.copy(outW = (it.outW + 1).coerceAtMost(8)) } },
                    onClick = { upd { it.copy(outW = if (it.outW == 0) 2 else if (it.outW >= 8) 0 else it.outW + 1) } }, range = 0..8))
                if (row.outW > 0 || row.bgMode > 0) add(Opt(stringResource(R.string.row_outline_r), "${row.outR}", { upd { it.copy(outR = (it.outR - 2).coerceAtLeast(0)) } }, { upd { it.copy(outR = (it.outR + 2).coerceAtMost(40)) } }, range = 0..40))
                if (row.outW > 0) {
                    add(Opt(stringResource(R.string.bd_color), stringResource(BORDER_NAMES[oci]),
                        { val v = BORDER_COLORS[(oci + BORDER_COLORS.size - 1) % BORDER_COLORS.size]; upd { it.copy(outC = v) } },
                        { val v = BORDER_COLORS[(oci + 1) % BORDER_COLORS.size]; upd { it.copy(outC = v) } }))
                }
                add(Opt(stringResource(R.string.screen_row_gap), "${HomeStore.layout.rowGap}", { HomeStore.set(HomeStore.layout.copy(rowGap = (HomeStore.layout.rowGap - 1).coerceAtLeast(0))) }, { HomeStore.set(HomeStore.layout.copy(rowGap = (HomeStore.layout.rowGap + 1).coerceAtMost(60))) }, range = 0..60))
                add(Opt(stringResource(R.string.row_gap), "${row.gap}", { upd { it.copy(gap = (it.gap - 1).coerceAtLeast(0)) } }, { upd { it.copy(gap = (it.gap + 1).coerceAtMost(60)) } }, range = 0..60))
                add(Opt(stringResource(R.string.row_up)) { HomeStore.moveRow(row.id, -1) })
                add(Opt(stringResource(R.string.row_down)) { HomeStore.moveRow(row.id, 1) })
                add(Opt(stringResource(R.string.row_add_below)) { setDlg(Dlg.AddRow(row.id)) })
                add(Opt(if (sure) stringResource(R.string.row_delete_sure) else stringResource(R.string.row_delete), danger = true) {
                    if (sure) { HomeStore.removeRow(row.id); close() } else sure = true
                })
            }
            ListDialog(row.title.ifBlank { stringResource(R.string.row_noname) }, opts, close, footer = updatesFooter)
}

@Composable
private fun HdAddRow(dlg: Dlg.AddRow, e: HdEnv) {
    val ctx = e.ctx; val scope = e.scope; val apps = e.apps; val setDlg = e.setDlg; val close = e.close; val updatesFooter = e.updatesFooter
    val openAppSettings = e.openAppSettings; val on = e.on; val off = e.off; val startMove = e.startMove; val startMoveStatus = e.startMoveStatus
    val pickImage = e.pickImage; val refreshWeather = e.refreshWeather; val addAppWidget = e.addAppWidget; val disableHome = e.disableHome
    val openUpdates = e.openUpdates; val configureWidget = e.configureWidget
    var lookAll by e.lookAllS
    var wgAll by e.wgAllS
            fun make(kind: String) {
                val id = HomeStore.newId("r")
                val r = when (kind) {
                    "cards" -> HRow(id, "", true, "cards", size = 100, count = 20)
                    "widgets" -> HRow(id, "", true, "widgets", size = 120, slots = listOf(HWidget("weather")))
                    "bigclock" -> HRow(id, "", true, "widgets", size = 300, slots = listOf(HWidget("bigclock", n = 75, flag = true)))
                    "hdmi" -> HRow(id, ctx.getString(R.string.home_inputs), true, "apps", emptyList(), "hdmi", 8, 72)
                    else -> HRow(id, "", true, "apps", size = 72)
                }
                HomeStore.addRow(r, dlg.afterId)
                if (kind == "bigclock") close() else setDlg(when (kind) { "cards" -> Dlg.CardSource(id); "widgets", "hdmi" -> Dlg.RowD(id); else -> Dlg.PickApps(id) })
            }
            ListDialog(
                stringResource(R.string.add_what),
                listOf(
                    Opt(stringResource(R.string.add_icons)) { make("apps") },
                    Opt(stringResource(R.string.add_cards)) { make("cards") },
                    Opt(stringResource(R.string.add_widgets)) { make("widgets") },
                    Opt(stringResource(R.string.add_bigclock)) { make("bigclock") },
                    Opt(stringResource(R.string.add_hdmi_row)) { make("hdmi") },
                ),
                close,
            )
}

@Composable
private fun HdAddItem(dlg: Dlg.AddItem, e: HdEnv) {
    val ctx = e.ctx; val scope = e.scope; val apps = e.apps; val setDlg = e.setDlg; val close = e.close; val updatesFooter = e.updatesFooter
    val openAppSettings = e.openAppSettings; val on = e.on; val off = e.off; val startMove = e.startMove; val startMoveStatus = e.startMoveStatus
    val pickImage = e.pickImage; val refreshWeather = e.refreshWeather; val addAppWidget = e.addAppWidget; val disableHome = e.disableHome
    val openUpdates = e.openUpdates; val configureWidget = e.configureWidget
    var lookAll by e.lookAllS
    var wgAll by e.wgAllS
        ListDialog(
            stringResource(R.string.add_item_title),
            listOf(
                Opt(stringResource(R.string.add_app)) { setDlg(Dlg.PickApps(dlg.rowId)) },
                Opt(stringResource(R.string.add_folder)) { setDlg(Dlg.PickFolder(dlg.rowId)) },
                Opt(stringResource(R.string.add_shortcut)) { setDlg(Dlg.Shortcut(dlg.rowId)) },
                Opt(stringResource(R.string.add_hdmi)) { setDlg(Dlg.PickHdmi(dlg.rowId)) },
                Opt(stringResource(R.string.home_all_btn)) { HomeStore.addItem(dlg.rowId, HItem(HomeStore.newId("i"), "menu")); close() },
                Opt(stringResource(R.string.settings)) { HomeStore.addItem(dlg.rowId, HItem(HomeStore.newId("i"), "settings")); close() },
            ),
            close,
        )
}

@Composable
private fun HdPickApps(dlg: Dlg.PickApps, e: HdEnv) {
    val ctx = e.ctx; val scope = e.scope; val apps = e.apps; val setDlg = e.setDlg; val close = e.close; val updatesFooter = e.updatesFooter
    val openAppSettings = e.openAppSettings; val on = e.on; val off = e.off; val startMove = e.startMove; val startMoveStatus = e.startMoveStatus
    val pickImage = e.pickImage; val refreshWeather = e.refreshWeather; val addAppWidget = e.addAppWidget; val disableHome = e.disableHome
    val openUpdates = e.openUpdates; val configureWidget = e.configureWidget
    var lookAll by e.lookAllS
    var wgAll by e.wgAllS
            val row = HomeStore.row(dlg.rowId)
            val have = row?.items?.filter { it.kind == "app" }?.associateBy { it.ref }.orEmpty()
            val opts = apps.sortedBy { it.label.lowercase() }.map { e ->
                Opt(e.label, if (e.pkg in have) "✓" else "", icon = e.bmp ?: runCatching { e.icon.toBitmap(64, 64).asImageBitmap() }.getOrNull(), onClick = {
                    val h = have[e.pkg]
                    if (h != null) HomeStore.removeItem(dlg.rowId, h.id)
                    else HomeStore.addItem(dlg.rowId, HItem(HomeStore.newId("i"), "app", e.pkg, mode = row?.itemMode ?: "banner", showLabel = row?.itemMode == "icon"))
                })
            }
            ListDialog(stringResource(R.string.pick_apps), opts, close)
}

@Composable
private fun HdPickHdmi(dlg: Dlg.PickHdmi, e: HdEnv) {
    val ctx = e.ctx; val scope = e.scope; val apps = e.apps; val setDlg = e.setDlg; val close = e.close; val updatesFooter = e.updatesFooter
    val openAppSettings = e.openAppSettings; val on = e.on; val off = e.off; val startMove = e.startMove; val startMoveStatus = e.startMoveStatus
    val pickImage = e.pickImage; val refreshWeather = e.refreshWeather; val addAppWidget = e.addAppWidget; val disableHome = e.disableHome
    val openUpdates = e.openUpdates; val configureWidget = e.configureWidget
    var lookAll by e.lookAllS
    var wgAll by e.wgAllS
            val inputs by produceState(emptyList<TvIn>()) { value = withContext(Dispatchers.IO) { TvInputs.list(ctx) } }
            val row = HomeStore.row(dlg.rowId)
            val have = row?.items?.filter { it.kind == "hdmi" }?.associateBy { it.ref }.orEmpty()
            val opts = if (inputs.isEmpty()) listOf(Opt(stringResource(R.string.pick_none_hdmi)) { close() })
            else inputs.map { i ->
                Opt(i.label, if (i.id in have) "✓" else "", onClick = {
                    val h = have[i.id]
                    if (h != null) HomeStore.removeItem(dlg.rowId, h.id)
                    else HomeStore.addItem(dlg.rowId, HItem(HomeStore.newId("i"), "hdmi", i.id, i.label, mode = row?.itemMode ?: "banner", showLabel = row?.itemMode == "icon"))
                })
            }
            ListDialog(stringResource(R.string.pick_hdmi), opts, close)
}

@Composable
private fun HdCardSource(dlg: Dlg.CardSource, e: HdEnv) {
    val ctx = e.ctx; val scope = e.scope; val apps = e.apps; val setDlg = e.setDlg; val close = e.close; val updatesFooter = e.updatesFooter
    val openAppSettings = e.openAppSettings; val on = e.on; val off = e.off; val startMove = e.startMove; val startMoveStatus = e.startMoveStatus
    val pickImage = e.pickImage; val refreshWeather = e.refreshWeather; val addAppWidget = e.addAppWidget; val disableHome = e.disableHome
    val openUpdates = e.openUpdates; val configureWidget = e.configureWidget
    var lookAll by e.lookAllS
    var wgAll by e.wgAllS
            val channels by produceState<List<ChRow>?>(null) { value = withContext(Dispatchers.IO) { Channels.load(ctx) } }
            val ch = channels
            val label = { pkg: String -> runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg) }
            val catApps by produceState(emptyList<Pair<String, String>>()) { value = withContext(Dispatchers.IO) { Catalogs.providerApps(ctx) } }
            fun pick(auto: String, title: String) {
                HomeStore.updateRow(dlg.rowId) { it.copy(auto = auto, title = it.title.ifBlank { title }) }
                setDlg(Dlg.RowD(dlg.rowId))
            }
            val opts = buildList {
                // свои списки: избранное (выбранные вручную) и что смотрел; в них карточки попадают из любых программ
                add(Opt(stringResource(R.string.mine_src_fav)) { pick("mine:fav", ctx.getString(R.string.mine_src_fav)) })
                add(Opt(stringResource(R.string.mine_src_seen)) { pick("mine:seen", ctx.getString(R.string.mine_src_seen)) })
                if (ch == null) add(Opt(stringResource(R.string.working)) {})
                else {
                    if (!Channels.granted(ctx)) add(Opt(stringResource(R.string.home_channels_on)) {
                        Toast.makeText(ctx, ctx.getString(R.string.home_channels_hint), Toast.LENGTH_LONG).show()
                    })
                    if (ch.any { it.key == "watch_next" }) add(Opt(stringResource(R.string.home_watch_next)) { pick("watch_next", ctx.getString(R.string.home_watch_next)) })
                    val real = ch.filter { it.key != "watch_next" }
                    for (pkg in real.map { it.pkg }.distinct()) add(Opt(stringResource(R.string.src_app, label(pkg))) { pick("pkg:$pkg", label(pkg)) })
                    for (c in real) add(Opt(label(c.pkg) + " · " + c.title, "${c.items.size}") { pick("ch:" + c.key, c.title.ifBlank { label(c.pkg) }) })
                    // карточки из каталога любой программы с поиском (не только тех, что публикуют каналы)
                    for ((pkg, name) in catApps) add(Opt(stringResource(R.string.src_catalog, name)) { setDlg(Dlg.CatQuery(dlg.rowId, pkg)) })
                    if (isEmpty()) add(Opt(stringResource(R.string.src_none)) { close() })
                }
            }
            ListDialog(stringResource(R.string.src_title), opts, { setDlg(Dlg.RowD(dlg.rowId)) })
}

@Composable
private fun HdCatQuery(dlg: Dlg.CatQuery, e: HdEnv) {
    val ctx = e.ctx; val scope = e.scope; val apps = e.apps; val setDlg = e.setDlg; val close = e.close; val updatesFooter = e.updatesFooter
    val openAppSettings = e.openAppSettings; val on = e.on; val off = e.off; val startMove = e.startMove; val startMoveStatus = e.startMoveStatus
    val pickImage = e.pickImage; val refreshWeather = e.refreshWeather; val addAppWidget = e.addAppWidget; val disableHome = e.disableHome
    val openUpdates = e.openUpdates; val configureWidget = e.configureWidget
    var lookAll by e.lookAllS
    var wgAll by e.wgAllS
            val row = HomeStore.row(dlg.rowId)
            val name = runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(dlg.pkg, 0)).toString() }.getOrDefault(dlg.pkg)
            val cur = row?.auto?.takeIf { it.startsWith("cat:" + dlg.pkg + "|") }?.substringAfter('|').orEmpty()
            TextDialog(stringResource(R.string.cq_title, name), cur, stringResource(R.string.cq_hint), { v ->
                if (v.isNotBlank()) {
                    HomeStore.updateRow(dlg.rowId) { it.copy(auto = "cat:" + dlg.pkg + "|" + v.trim(), title = it.title.ifBlank { name }) }
                    setDlg(Dlg.RowD(dlg.rowId))
                }
            }, { setDlg(Dlg.CardSource(dlg.rowId)) })
}

@Composable
private fun HdRename(dlg: Dlg.Rename, e: HdEnv) {
    val ctx = e.ctx; val scope = e.scope; val apps = e.apps; val setDlg = e.setDlg; val close = e.close; val updatesFooter = e.updatesFooter
    val openAppSettings = e.openAppSettings; val on = e.on; val off = e.off; val startMove = e.startMove; val startMoveStatus = e.startMoveStatus
    val pickImage = e.pickImage; val refreshWeather = e.refreshWeather; val addAppWidget = e.addAppWidget; val disableHome = e.disableHome
    val openUpdates = e.openUpdates; val configureWidget = e.configureWidget
    var lookAll by e.lookAllS
    var wgAll by e.wgAllS
            val row = HomeStore.row(dlg.rowId)
            TextDialog(stringResource(R.string.row_title), row?.title.orEmpty(), stringResource(R.string.rename_hint), { v ->
                HomeStore.updateRow(dlg.rowId) { it.copy(title = v) }
                setDlg(Dlg.RowD(dlg.rowId))
            }, { setDlg(Dlg.RowD(dlg.rowId)) })
}

@Composable
private fun HdWidgetD(dlg: Dlg.WidgetD, e: HdEnv) {
    val ctx = e.ctx; val scope = e.scope; val apps = e.apps; val setDlg = e.setDlg; val close = e.close; val updatesFooter = e.updatesFooter
    val openAppSettings = e.openAppSettings; val on = e.on; val off = e.off; val startMove = e.startMove; val startMoveStatus = e.startMoveStatus
    val pickImage = e.pickImage; val refreshWeather = e.refreshWeather; val addAppWidget = e.addAppWidget; val disableHome = e.disableHome
    val openUpdates = e.openUpdates; val configureWidget = e.configureWidget
    var lookAll by e.lookAllS
    var wgAll by e.wgAllS
            val row = HomeStore.row(dlg.rowId)
            val w = row?.slots?.getOrNull(dlg.slot)
            if (row == null || w == null) { close(); return }
            val upd = { f: (HWidget) -> HWidget -> HomeStore.updateSlot(row.id, dlg.slot, f) }
            // «Менять: только этот виджет / все виджеты строки»: новое значение считается один раз и ставится всем одинаковое
            var sureWgDel by remember(dlg.rowId, dlg.slot) { mutableStateOf(false) }
            var sizeFine by remember(dlg.rowId, dlg.slot) { mutableStateOf(false) }
            val updLook = { f: (HWidget) -> HWidget -> if (wgAll) HomeStore.updateRow(row.id) { r -> r.copy(slots = r.slots.map(f)) } else upd(f) }
            LaunchedEffect(dlg.rowId, dlg.slot, wgAll) {
                if (wgAll) HomeStore.updateRow(row.id) { r -> r.copy(slots = r.slots.map { it.copy(radius = w.radius, borderW = w.borderW, borderC = w.borderC, borderHover = w.borderHover) }) }
            }
            val wci = BORDER_COLORS.indexOf(w.borderC).coerceAtLeast(0)
            val wAccent = LocalTh.current.accent
            val wsw = remember(wci, wAccent) {
                colorDot(if (wci == 0) wAccent.toArgb() else BORDER_COLORS[wci].toInt())
            }
            val opts = buildList {
                add(Opt(stringResource(R.string.d_program_settings)) { openAppSettings() })      // настройки программы - первой строкой
                add(Opt(stringResource(R.string.d_screen)) { setDlg(Dlg.Screen) })      // настройки «Дома» - второй
                add(Opt(stringResource(R.string.wg_type), widgetName(w.type), onClick = { setDlg(Dlg.WidgetType(row.id, dlg.slot)) }))
                // 16.11.2026: размер сразу под «Видом виджета» (был в конце списка и не виден без прокрутки). 15.11.2026: один понятный выбор размера (Маленький / Средний / Большой) вместо россыпи «высота строки», «масштаб шрифта», «ширина»: пресет задаёт
                // высоту строки и масштаб шрифта всех виджетов строки разом; прежние значения не меняются, если не нажимать (если числа не совпали с пресетом, написано «Свой»);
                // точные числа спрятаны в «Точной настройке размера»
                val sizeP = listOf(90 to 80, 120 to 100, 170 to 130)
                val sizeN = listOf(R.string.wg_size_s, R.string.wg_size_m, R.string.wg_size_l)
                val curSz = sizeP.indexOfFirst { it.first == row.size && row.slots.all { s -> s.fs == it.second } }
                val nearSz = sizeP.indices.minByOrNull { Math.abs(sizeP[it].first - row.size) } ?: 1
                val setSz = { i: Int -> val p = sizeP[i.coerceIn(0, 2)]; HomeStore.updateRow(row.id) { r -> r.copy(size = p.first, slots = r.slots.map { s -> s.copy(fs = p.second) }) } }
                add(Opt(stringResource(R.string.wg_size), if (curSz >= 0) stringResource(sizeN[curSz]) else stringResource(R.string.wg_size_custom),
                    { setSz(if (curSz >= 0) curSz - 1 else nearSz) }, { setSz(if (curSz >= 0) curSz + 1 else nearSz) }, onClick = { setSz(if (curSz >= 0) (curSz + 1) % 3 else nearSz) }))
                // 12.0 (просьба владелицы с 02.11.2026: «оконтовку виджета не нашла»): отдельный заметный пункт сразу под выбором размера (виден без прокрутки); в значении видно,
                // включена ли обводка. Те же настройки (скругление, толщина, показ, цвет) остаются и ниже в этом меню, и в настройках строки виджетов
                add(Opt(stringResource(R.string.wg_edge), if (w.borderW == 0) off else "${w.borderW}, " + stringResource(BORDER_NAMES[wci]), onClick = { setDlg(Dlg.WidgetEdge(row.id, dlg.slot)) }))
                add(Opt(stringResource(R.string.row_size_widgets), "${row.size}", { HomeStore.updateRow(row.id) { it.copy(size = (it.size - 1).coerceAtLeast(60)) } }, { HomeStore.updateRow(row.id) { it.copy(size = (it.size + 1).coerceAtMost(320)) } }, range = 60..320))
                add(Opt(stringResource(R.string.wg_size_fine), if (sizeFine) "▴" else "▾", onClick = { sizeFine = !sizeFine }))
                if (sizeFine) {
                    add(Opt(stringResource(R.string.wg_font), "${w.fs}%", { upd { it.copy(fs = (it.fs - 1).coerceAtLeast(50)) } }, { upd { it.copy(fs = (it.fs + 1).coerceAtMost(250)) } }, range = 50..250))
                    if (row.slots.size > 1) add(Opt(stringResource(R.string.wg_width), "${HomeStore.widgetShare(row, dlg.slot)}%", { HomeStore.setWidgetShare(row.id, dlg.slot, HomeStore.widgetShare(row, dlg.slot) - 1) }, { HomeStore.setWidgetShare(row.id, dlg.slot, HomeStore.widgetShare(row, dlg.slot) + 1) }))
                }
                // настройка самого Android-виджета (его собственный экран настроек), сразу после вида виджета
                if (w.type == "appwidget") add(Opt(stringResource(R.string.wg_configure)) {
                    if (configureWidget(w.ref)) close()
                    else android.widget.Toast.makeText(ctx, ctx.getString(R.string.wg_no_config), android.widget.Toast.LENGTH_LONG).show()
                })
                // «Вид часов и погоды»: размеры, цвета, формат, цифры, прогноз, единицы, фон; быстрый вход к настройкам стиля прямо с виджета
                if (w.type == "clock" || w.type == "weather") add(Opt(stringResource(R.string.ws_look)) { setDlg(Dlg.WidgetStyle(row.id, dlg.slot)) })
                when (w.type) {
                    "weather" -> {
                        add(Opt(stringResource(R.string.wg_city), w.city.ifBlank { stringResource(R.string.wg_city_auto) }, onClick = { setDlg(Dlg.WidgetCity(row.id, dlg.slot)) }))
                        add(Opt(stringResource(R.string.wg_days), "${w.n}", { upd { it.copy(n = (it.n - 1).coerceAtLeast(0)) } }, { upd { it.copy(n = (it.n + 1).coerceAtMost(5)) } }, range = 0..5))
                        add(Opt(stringResource(R.string.wg_refresh)) { refreshWeather(); close() })
                    }
                    "bigclock" -> {
                        add(Opt(stringResource(R.string.bc_front), onOff(w.flag, on, off), onClick = { upd { it.copy(flag = !it.flag) } }))
                        val op = if (w.n in 20..100) w.n else 75
                        add(Opt(stringResource(R.string.bc_alpha), "$op%", { upd { it.copy(n = (op - 5).coerceAtLeast(20)) } }, { upd { it.copy(n = (op + 5).coerceAtMost(100)) } }, onClick = { upd { it.copy(n = if (op >= 100) 40 else (op + 5).coerceAtMost(100)) } }, range = 20..100))
                        val h12 = BigClockOpt.h12(w.ref); val dr = BigClockOpt.drop(w.ref)
                        val cv = BigClockOpt.cover(w.ref)
                        val mv = BigClockOpt.live(w.ref)
                        if (w.flag) {
                            add(Opt(stringResource(R.string.bc_cover), "$cv%",
                                { upd { it.copy(ref = BigClockOpt.make(h12, dr, cv - 5, mv)) } }, { upd { it.copy(ref = BigClockOpt.make(h12, dr, cv + 5, mv)) } },
                                onClick = { upd { it.copy(ref = BigClockOpt.make(h12, dr, if (cv >= 40) 5 else cv + 5, mv)) } }, range = 5..40))
                        }
                        if (w.flag && DepthCut.supported) {
                            val nnCtx = androidx.compose.ui.platform.LocalContext.current
                            val has = remember(DepthCut.ver) { DepthCut.ready(nnCtx) }
                            val pr = DepthCut.progress
                            add(Opt(stringResource(R.string.bc_nn), when {
                                pr >= 0 -> "$pr%"
                                has -> stringResource(R.string.bc_nn_ready)
                                DepthCut.error.isNotEmpty() -> stringResource(R.string.bc_nn_retry, DepthCut.error)
                                else -> stringResource(R.string.bc_nn_get)
                            }, onClick = { if (has) DepthCut.remove(nnCtx) else DepthCut.download(nnCtx) }))
                            if (has) add(Opt(stringResource(R.string.bc_motion), onOff(mv, on, off), onClick = { upd { it.copy(ref = BigClockOpt.make(h12, dr, cv, !mv)) } }))
                            if (has && mv) {
                                val wind = HomeStore.layout.bg
                                add(Opt(stringResource(R.string.fly_title), onOff(wind.flyOn, on, off), onClick = { HomeStore.layout.bg.let { HomeStore.setBg(it.copy(flyOn = !it.flyOn)) } }))
                                if (wind.flyOn) add(Opt(stringResource(R.string.fly_what), stringResource(flyName(wind.fly)), onClick = { HomeStore.layout.bg.let { HomeStore.setBg(it.copy(fly = flyNext(it.fly))) } }))
                            }
                        }
                        add(Opt(stringResource(R.string.bc_drop), "$dr%", { upd { it.copy(ref = BigClockOpt.make(h12, dr - 2, cv, mv)) } }, { upd { it.copy(ref = BigClockOpt.make(h12, dr + 2, cv, mv)) } }, onClick = { upd { it.copy(ref = BigClockOpt.make(h12, if (dr >= 40) 0 else dr + 4, cv, mv)) } }, range = 0..40))
                        add(Opt(stringResource(R.string.wg_time_fmt), if (h12) "12 h" else "24 h", onClick = { upd { it.copy(ref = BigClockOpt.make(!h12, dr, cv, mv)) } }))
                    }
                    "clock" -> {
                        add(Opt(stringResource(R.string.wg_time_fmt), if ((w.n and 1) != 0) "12 h" else "24 h", onClick = { upd { it.copy(n = it.n xor 1) } }))
                        add(Opt(stringResource(R.string.wg_seconds), onOff((w.n and 2) != 0, on, off), onClick = { upd { it.copy(n = it.n xor 2) } }))
                        add(Opt(stringResource(R.string.wg_show_date), onOff(w.flag, on, off), onClick = { upd { it.copy(flag = !it.flag) } }))
                    }
                }
                if (row.slots.size > 1) add(Opt(stringResource(R.string.wgl_scope), if (wgAll) stringResource(R.string.wgl_all) else stringResource(R.string.wgl_one), onClick = { wgAll = !wgAll }))
                add(Opt(stringResource(R.string.look_radius), "${w.radius}", { val v = (w.radius - 1).coerceAtLeast(0); updLook { it.copy(radius = v) } }, { val v = (w.radius + 1).coerceAtMost(60); updLook { it.copy(radius = v) } }, range = 0..60))
                add(Opt(stringResource(R.string.bd_width), if (w.borderW == 0) off else "${w.borderW}", { val v = (w.borderW - 1).coerceAtLeast(0); updLook { it.copy(borderW = v) } }, { val v = (w.borderW + 1).coerceAtMost(12); updLook { it.copy(borderW = v) } }, range = 0..12))
                add(Opt(stringResource(R.string.bd_when), onOff(w.borderHover, stringResource(R.string.bd_hover), stringResource(R.string.bd_always)), onClick = { val v = !w.borderHover; updLook { it.copy(borderHover = v) } }))
                add(Opt(stringResource(R.string.bd_color), stringResource(BORDER_NAMES[wci]),
                    { val v = BORDER_COLORS[(wci + BORDER_COLORS.size - 1) % BORDER_COLORS.size]; updLook { it.copy(borderC = v) } },
                    { val v = BORDER_COLORS[(wci + 1) % BORDER_COLORS.size]; updLook { it.copy(borderC = v) } }, icon = wsw))
                if (w.type != WIDGET_EMPTY) add(Opt(if (sureWgDel) stringResource(R.string.wg_delete_sure) else stringResource(R.string.wg_delete), danger = true) {
                    if (sureWgDel) {
                        if (w.type == "appwidget") AppWidgets.release(ctx, w.ref)
                        // место остаётся пустым: потом в него можно поставить любой виджет («Вид виджета»)
                        HomeStore.updateSlot(row.id, dlg.slot) { HWidget(WIDGET_EMPTY, n = 0, radius = it.radius, borderW = it.borderW, borderC = it.borderC, borderHover = it.borderHover, wt = it.wt) }
                        close()
                    } else sureWgDel = true
                })
                add(Opt(stringResource(R.string.row_slots), "${row.slots.size}", { HomeStore.setSlotCount(row.id, row.slots.size - 1) }, { HomeStore.setSlotCount(row.id, row.slots.size + 1) }))
                add(Opt(stringResource(R.string.d_row_settings)) { setDlg(Dlg.RowD(row.id)) })
            }
            ListDialog(stringResource(R.string.wg_title), opts, close, footer = updatesFooter)
}

/**
 * Оконтовка виджета (12.0): скругление углов, толщина, показ и цвет обводки одним окном; «Менять: только этот виджет / все виджеты строки» работает так же,
 * как в меню виджета (общее состояние wgAll). Назад возвращает в меню виджета.
 */
@Composable
private fun HdWidgetEdge(dlg: Dlg.WidgetEdge, e: HdEnv) {
    val setDlg = e.setDlg; val close = e.close; val off = e.off
    var wgAll by e.wgAllS
    val row = HomeStore.row(dlg.rowId)
    val w = row?.slots?.getOrNull(dlg.slot)
    if (row == null || w == null) { close(); return }
    val upd = { f: (HWidget) -> HWidget -> HomeStore.updateSlot(row.id, dlg.slot, f) }
    val updLook = { f: (HWidget) -> HWidget -> if (wgAll) HomeStore.updateRow(row.id) { r -> r.copy(slots = r.slots.map(f)) } else upd(f) }
    LaunchedEffect(dlg.rowId, dlg.slot, wgAll) {
        if (wgAll) HomeStore.updateRow(row.id) { r -> r.copy(slots = r.slots.map { it.copy(radius = w.radius, borderW = w.borderW, borderC = w.borderC, borderHover = w.borderHover) }) }
    }
    val wci = BORDER_COLORS.indexOf(w.borderC).coerceAtLeast(0)
    val wAccent = LocalTh.current.accent
    val wsw = remember(wci, wAccent) { colorDot(if (wci == 0) wAccent.toArgb() else BORDER_COLORS[wci].toInt()) }
    val back = { setDlg(Dlg.WidgetD(row.id, dlg.slot)) }
    val opts = buildList {
        if (row.slots.size > 1) add(Opt(stringResource(R.string.wgl_scope), if (wgAll) stringResource(R.string.wgl_all) else stringResource(R.string.wgl_one), onClick = { wgAll = !wgAll }))
        add(Opt(stringResource(R.string.bd_width), if (w.borderW == 0) off else "${w.borderW}", { val v = (w.borderW - 1).coerceAtLeast(0); updLook { it.copy(borderW = v) } }, { val v = (w.borderW + 1).coerceAtMost(12); updLook { it.copy(borderW = v) } }, range = 0..12))
        add(Opt(stringResource(R.string.bd_color), stringResource(BORDER_NAMES[wci]),
            { val v = BORDER_COLORS[(wci + BORDER_COLORS.size - 1) % BORDER_COLORS.size]; updLook { it.copy(borderC = v) } },
            { val v = BORDER_COLORS[(wci + 1) % BORDER_COLORS.size]; updLook { it.copy(borderC = v) } }, icon = wsw))
        add(Opt(stringResource(R.string.bd_when), if (w.borderHover) stringResource(R.string.bd_hover) else stringResource(R.string.bd_always), onClick = { val v = !w.borderHover; updLook { it.copy(borderHover = v) } }))
        add(Opt(stringResource(R.string.look_radius), "${w.radius}", { val v = (w.radius - 1).coerceAtLeast(0); updLook { it.copy(radius = v) } }, { val v = (w.radius + 1).coerceAtMost(60); updLook { it.copy(radius = v) } }, range = 0..60))
        add(Opt(stringResource(R.string.back_plain)) { back() })
    }
    ListDialog(stringResource(R.string.wg_edge_title), opts, { back() })
}

@Composable
private fun HdWidgetType(dlg: Dlg.WidgetType, e: HdEnv) {
    val ctx = e.ctx; val scope = e.scope; val apps = e.apps; val setDlg = e.setDlg; val close = e.close; val updatesFooter = e.updatesFooter
    val openAppSettings = e.openAppSettings; val on = e.on; val off = e.off; val startMove = e.startMove; val startMoveStatus = e.startMoveStatus
    val pickImage = e.pickImage; val refreshWeather = e.refreshWeather; val addAppWidget = e.addAppWidget; val disableHome = e.disableHome
    val openUpdates = e.openUpdates; val configureWidget = e.configureWidget
    var lookAll by e.lookAllS
    var wgAll by e.wgAllS
            val curSlot = HomeStore.row(dlg.rowId)?.slots?.getOrNull(dlg.slot)
            ListDialog(
                stringResource(R.string.wg_type),
                WIDGET_TYPES.map { ty ->
                    Opt(widgetName(ty), if (curSlot?.type == ty) "✓" else "") {
                        if (curSlot?.type == "appwidget") AppWidgets.release(ctx, curSlot.ref)
                        HomeStore.updateSlot(dlg.rowId, dlg.slot) {
                            // новая установка: часы и погода получают новые стандартные наборы («Цифровой», «Как у Tablet Clock»); у обновившихся остаётся прежний вид
                            val w0 = it.copy(type = ty, n = if (ty == "weather") 5 else 0, ref = "", prov = "")
                            if (ty == "bigclock") w0.copy(n = 75, flag = true, fs = 100, style = "") else if (HomeStore.digitalDefault && (ty == "clock" || ty == "weather")) applyPreset(w0, 1) else w0
                        }
                        setDlg(if (ty == "qr") Dlg.WidgetQr(dlg.rowId, dlg.slot) else Dlg.WidgetD(dlg.rowId, dlg.slot))
                    }
                } + Opt(stringResource(R.string.wg_android), if (curSlot?.type == "appwidget") "✓" else "") { setDlg(Dlg.AppWidgetPick(dlg.rowId, dlg.slot)) },
                { setDlg(Dlg.WidgetD(dlg.rowId, dlg.slot)) },
            )
}

@Composable
private fun HdWidgetRestore(dlg: Dlg.WidgetRestore, e: HdEnv) {
    val ctx = e.ctx; val scope = e.scope; val apps = e.apps; val setDlg = e.setDlg; val close = e.close; val updatesFooter = e.updatesFooter
    val openAppSettings = e.openAppSettings; val on = e.on; val off = e.off; val startMove = e.startMove; val startMoveStatus = e.startMoveStatus
    val pickImage = e.pickImage; val refreshWeather = e.refreshWeather; val addAppWidget = e.addAppWidget; val disableHome = e.disableHome
    val openUpdates = e.openUpdates; val configureWidget = e.configureWidget
    var lookAll by e.lookAllS
    var wgAll by e.wgAllS
            // виджет из резервной копии: по записанному компоненту добавляется заново (система при необходимости спросит разрешение)
            val prov = HomeStore.row(dlg.rowId)?.slots?.getOrNull(dlg.slot)?.prov.orEmpty()
            val info = remember(dlg) { if (prov.isEmpty()) null else AppWidgets.providers(ctx).firstOrNull { it.provider.flattenToString() == prov } }
            androidx.compose.runtime.LaunchedEffect(dlg) {
                if (info != null) { close(); addAppWidget(dlg.rowId, dlg.slot, info) } else setDlg(Dlg.AppWidgetPick(dlg.rowId, dlg.slot))
            }
}

@Composable
private fun HdAppWidgetPick(dlg: Dlg.AppWidgetPick, e: HdEnv) {
    val ctx = e.ctx; val scope = e.scope; val apps = e.apps; val setDlg = e.setDlg; val close = e.close; val updatesFooter = e.updatesFooter
    val openAppSettings = e.openAppSettings; val on = e.on; val off = e.off; val startMove = e.startMove; val startMoveStatus = e.startMoveStatus
    val pickImage = e.pickImage; val refreshWeather = e.refreshWeather; val addAppWidget = e.addAppWidget; val disableHome = e.disableHome
    val openUpdates = e.openUpdates; val configureWidget = e.configureWidget
    var lookAll by e.lookAllS
    var wgAll by e.wgAllS
            val list = remember { AppWidgets.providers(ctx).sortedBy { runCatching { it.loadLabel(ctx.packageManager) }.getOrDefault("").lowercase() } }
            val opts = if (list.isEmpty()) listOf(Opt(stringResource(R.string.wg_none)) { close() })
            else list.map { p ->
                val appName = runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(p.provider.packageName, 0)).toString() }.getOrDefault("")
                val dens = ctx.resources.displayMetrics.density
                // размер в ячейках (≈ 70 dp на ячейку): виджеты одного приложения с одним названием различаются размером
                val cells = "${((p.minWidth / dens + 30) / 70).toInt().coerceAtLeast(1)}x${((p.minHeight / dens + 30) / 70).toInt().coerceAtLeast(1)}"
                Opt(
                    runCatching { p.loadLabel(ctx.packageManager) }.getOrDefault(p.provider.packageName),
                    (if (appName.isNotBlank()) "$appName · " else "") + cells,
                    icon = runCatching { p.loadIcon(ctx, 0)?.toBitmap(64, 64)?.asImageBitmap() }.getOrNull(),
                ) { close(); addAppWidget(dlg.rowId, dlg.slot, p) }
            }
            ListDialog(stringResource(R.string.wg_android), opts, { setDlg(Dlg.WidgetType(dlg.rowId, dlg.slot)) }, stringResource(R.string.wg_android_hint))
}

@Composable
private fun HdEmpty(e: HdEnv) {
    val ctx = e.ctx; val scope = e.scope; val apps = e.apps; val setDlg = e.setDlg; val close = e.close; val updatesFooter = e.updatesFooter
    val openAppSettings = e.openAppSettings; val on = e.on; val off = e.off; val startMove = e.startMove; val startMoveStatus = e.startMoveStatus
    val pickImage = e.pickImage; val refreshWeather = e.refreshWeather; val addAppWidget = e.addAppWidget; val disableHome = e.disableHome
    val openUpdates = e.openUpdates; val configureWidget = e.configureWidget
    var lookAll by e.lookAllS
    var wgAll by e.wgAllS
            val opts = listOf(
                Opt(stringResource(R.string.home_add_row)) { setDlg(Dlg.AddRow(HomeStore.layout.rows.lastOrNull()?.id)) },
                Opt(stringResource(R.string.d_program_settings)) { openAppSettings() },
                Opt(stringResource(R.string.d_screen)) { setDlg(Dlg.Screen) },
                Opt(stringResource(R.string.top_hub)) { setDlg(Dlg.Top) },
                Opt(stringResource(R.string.bg_title)) { setDlg(Dlg.Bg(Dlg.Empty)) },
                Opt(stringResource(R.string.scr_title)) { setDlg(Dlg.Screens) },
                Opt(stringResource(R.string.look_share)) { setDlg(Dlg.LookShare) },
                Opt(stringResource(R.string.wifi_title) + "…") { close(); WifiReceive.open = true },
            )
            ListDialog(stringResource(R.string.empty_title), opts, close, footer = updatesFooter)
}

@Composable
private fun HdMoveToRow(dlg: Dlg.MoveToRow, e: HdEnv) {
    val ctx = e.ctx; val scope = e.scope; val apps = e.apps; val setDlg = e.setDlg; val close = e.close; val updatesFooter = e.updatesFooter
    val openAppSettings = e.openAppSettings; val on = e.on; val off = e.off; val startMove = e.startMove; val startMoveStatus = e.startMoveStatus
    val pickImage = e.pickImage; val refreshWeather = e.refreshWeather; val addAppWidget = e.addAppWidget; val disableHome = e.disableHome
    val openUpdates = e.openUpdates; val configureWidget = e.configureWidget
    var lookAll by e.lookAllS
    var wgAll by e.wgAllS
            val cur = HomeStore.rowOfItem(dlg.itemId)
            val rows = HomeStore.layout.rows.filter { it.kind == "apps" && it.id != cur?.id }
            val opts = if (rows.isEmpty()) listOf(Opt(stringResource(R.string.d_to_row_none)) { close() })
            else rows.mapIndexed { i, r ->
                Opt(r.title.ifBlank { stringResource(R.string.row_noname) + " " + (HomeStore.layout.rows.indexOf(r) + 1) }) { HomeStore.moveToRow(dlg.itemId, r.id); close() }
            }
            ListDialog(stringResource(R.string.d_to_row), opts, close)
}

@Composable
private fun HdWidgetCity(dlg: Dlg.WidgetCity, e: HdEnv) {
    val ctx = e.ctx; val scope = e.scope; val apps = e.apps; val setDlg = e.setDlg; val close = e.close; val updatesFooter = e.updatesFooter
    val openAppSettings = e.openAppSettings; val on = e.on; val off = e.off; val startMove = e.startMove; val startMoveStatus = e.startMoveStatus
    val pickImage = e.pickImage; val refreshWeather = e.refreshWeather; val addAppWidget = e.addAppWidget; val disableHome = e.disableHome
    val openUpdates = e.openUpdates; val configureWidget = e.configureWidget
    var lookAll by e.lookAllS
    var wgAll by e.wgAllS
            val w = HomeStore.row(dlg.rowId)?.slots?.getOrNull(dlg.slot)
            TextDialog(stringResource(R.string.wg_city), w?.city.orEmpty(), stringResource(R.string.wg_city_hint), { v ->
                HomeStore.updateSlot(dlg.rowId, dlg.slot) { it.copy(city = v) }
                setDlg(Dlg.WidgetD(dlg.rowId, dlg.slot))
            }, { setDlg(Dlg.WidgetD(dlg.rowId, dlg.slot)) })
}

@Composable
private fun HdStatus(dlg: Dlg.Status, e: HdEnv) {
    val ctx = e.ctx; val scope = e.scope; val apps = e.apps; val setDlg = e.setDlg; val close = e.close; val updatesFooter = e.updatesFooter
    val openAppSettings = e.openAppSettings; val on = e.on; val off = e.off; val startMove = e.startMove; val startMoveStatus = e.startMoveStatus
    val pickImage = e.pickImage; val refreshWeather = e.refreshWeather; val addAppWidget = e.addAppWidget; val disableHome = e.disableHome
    val openUpdates = e.openUpdates; val configureWidget = e.configureWidget
    var lookAll by e.lookAllS
    var wgAll by e.wgAllS
            val s = HomeStore.layout.top.status.firstOrNull { it.id == dlg.id }
            if (s == null) { close(); return }
            val opts = buildList {
                add(Opt(stringResource(R.string.top_hub)) { setDlg(Dlg.Top) })      // 26.11.2026: настройки верхней строки прямо с долгого нажатия на её элемент (25.0: одно окно)
                add(Opt(stringResource(R.string.d_program_settings)) { openAppSettings() })      // настройки программы
                add(Opt(stringResource(R.string.d_screen)) { setDlg(Dlg.Screen) })      // настройки «Дома»
                add(Opt(stringResource(R.string.d_move)) { close(); startMoveStatus(s.id) })
                // 26.11.2026 (владелица, X98plus gost: «не могу выключить часы по центру»): выключатель сразу вверху меню, а не только в конце как «Скрыть»
                add(Opt(stringResource(R.string.ord_show), onOff(s.visible, on, off), onClick = { HomeStore.updateStatus(s.id) { it.copy(visible = !it.visible) } }))
                if (s.id == "time" || s.id == "cclock") {
                    add(Opt(stringResource(R.string.wg_time_fmt), if ((s.opt and 1) != 0) "12 h" else "24 h", onClick = { HomeStore.updateStatus(s.id) { it.copy(opt = it.opt xor 1) } }))
                    add(Opt(stringResource(R.string.wg_seconds), onOff((s.opt and 2) != 0, on, off), onClick = { HomeStore.updateStatus(s.id) { it.copy(opt = it.opt xor 2) } }))
                    if (s.id == "cclock") addAll(timeFaceOpts(s.opt, on, off, setDlg))
                    else add(Opt(stringResource(R.string.alarm_menu)) { setDlg(Dlg.Alarms) })      // у обычных часов тоже есть вход в будильники
                }
                if (s.id == "date") add(Opt(stringResource(R.string.st_date_fmt), dateSample(s.opt), onClick = { HomeStore.updateStatus(s.id) { it.copy(opt = dateNext(it.opt)) } }))
                if (s.id == "date") add(Opt(stringResource(R.string.date_year), onOff(dateYear(s.opt), on, off), onClick = { HomeStore.updateStatus(s.id) { it.copy(opt = (it.opt and 24.inv()) or (if (dateYear(it.opt)) 16 else 8)) } }))
                if (!TopApps.isApp(s.id)) add(Opt(stringResource(R.string.st_open)) { close(); if (s.id == "bt") openBluetoothSettings(ctx) else statusClick(ctx, s.id) })
                if (TopApps.isApp(s.id)) add(Opt(stringResource(R.string.st_app_remove)) { TopApps.remove(TopApps.pkg(s.id)); close() })
                add(Opt(stringResource(R.string.st_hide)) { HomeStore.updateStatus(s.id) { it.copy(visible = false) }; close() })
            }
            ListDialog(statusName(s.id), opts, close, footer = updatesFooter)
}

/**
 * 25.0: верхняя строка в одном окне, по группам: Поиск, Кнопки, Погода и значки, Вид строки, Расположение, Дополнительно.
 * Поиск: один переключатель «Показывать поиск» (выключает поле, значок и кнопку «Голос» разом) и «Как показывать» (серый, пока поиск выключен).
 */
@Composable
private fun HdTop(e: HdEnv) {
    val ctx = e.ctx; val setDlg = e.setDlg; val close = e.close; val updatesFooter = e.updatesFooter
    val openAppSettings = e.openAppSettings; val on = e.on; val off = e.off
    val top = HomeStore.layout.top
    // подпись «Вкл/Выкл» кнопки «Док-панель» читается из настроек: окно подписано на счётчик изменений, иначе после нажатия оставалось прежнее значение
    @Suppress("UNUSED_VARIABLE") val dockRev = HomeDock.rev.intValue
    val searchOn = top.searchMode != SearchMode.OFF
    val kindNames = listOf(R.string.tk_field, R.string.tk_icon, R.string.tk_mic).map { stringResource(it) }
    val styleNames = listOf(R.string.top_style_0, R.string.top_style_1).map { stringResource(it) }
    val icNames = listOf(R.string.ic_c_auto, R.string.ic_c_white, R.string.ic_c_black, R.string.ic_c_red, R.string.ic_c_yellow, R.string.ic_c_green, R.string.ic_c_cyan, R.string.ic_c_blue, R.string.ic_c_pink).map { stringResource(it) }
    val icPresets = listOf(-1f, 1f, 0f, 0.06f, 0.22f, 0.38f, 0.54f, 0.70f, 0.86f)
    val icPos = Cfg.statusIconPos
    val icIdx = icPresets.indexOfFirst { kotlin.math.abs(it - icPos) < 0.02f }
    // главный выключатель: вся верхняя строка (раньше он жил отдельно, в «Настройках экрана»: «Верхняя полоска»)
    var barRev by remember { mutableStateOf(0) }
    val barOn = (barRev * 0).let { TopMode.visible(ctx) }
    val master = Opt(stringResource(R.string.top_show_bar), onOff(barOn, on, off), onClick = { TopMode.set(ctx, if (TopMode.visible(ctx)) 2 else 1); barRev++ })
    val body = buildList {
        // --- поиск
        add(Opt(stringResource(R.string.top_h_search), header = true))
        add(Opt(stringResource(R.string.top_search_show), onOff(searchOn, on, off), onClick = { HomeStore.updateTop { it.toggledSearch() } }))
        add(Opt(stringResource(R.string.top_search_kind), enabled = searchOn,
            choices = ChoiceSpec(kindNames, (if (searchOn) top.searchMode else top.searchLast) - 1) { i -> HomeStore.updateTop { it.withSearchMode(i + 1) } }))
        // --- кнопки
        add(Opt(stringResource(R.string.top_h_buttons), header = true))
        add(Opt(stringResource(R.string.top_menu), onOff(top.menu, on, off), onClick = { HomeStore.updateTop { it.copy(menu = !it.menu) } }))
        add(Opt(stringResource(R.string.top_recent), onOff(top.recent, on, off), onClick = { HomeStore.updateTop { it.copy(recent = !it.recent) } }))
        add(Opt(stringResource(R.string.dock_btn), onOff(HomeDock.btn(ctx), on, off), onClick = { HomeDock.setBtn(ctx, !HomeDock.btn(ctx)) }))
        add(Opt(stringResource(R.string.top_clean), onOff(top.clean, on, off), onClick = { HomeStore.updateTop { it.copy(clean = !it.clean) } }))
        add(Opt(stringResource(R.string.top_clean_plate), onOff(top.cleanPlate, on, off), enabled = top.clean, onClick = { HomeStore.updateTop { it.copy(cleanPlate = !it.cleanPlate) } }))
        add(Opt(stringResource(R.string.top_hdmi), onOff(top.hdmi, on, off), onClick = { HomeStore.updateTop { it.copy(hdmi = !it.hdmi) } }))
        // --- погода, часы и значки справа
        add(Opt(stringResource(R.string.top_h_info), header = true))
        add(Opt(stringResource(R.string.top_wx), onOff(top.weather, on, off), onClick = { HomeStore.updateTop { it.copy(weather = !it.weather) } }))
        top.status.forEach { s ->
            add(Opt(statusName(s.id), onOff(s.visible, stringResource(R.string.top_shown), stringResource(R.string.top_hidden)), onClick = { HomeStore.updateStatus(s.id) { it.copy(visible = !it.visible) } }))
        }
        add(Opt(stringResource(R.string.top_app_add), "", onClick = { setDlg(Dlg.PickTopApp) }))      // 26.0: значки любых программ
        // --- вид строки
        add(Opt(stringResource(R.string.top_h_look), header = true))
        add(Opt(stringResource(R.string.top_big), onOff(top.big, on, off), onClick = { HomeStore.updateTop { it.copy(big = !it.big) } }))
        add(Opt(stringResource(R.string.ord_size), top.scale.toString() + "%", onClick = { HomeStore.updateTop { it.copy(scale = TopOrder.nextScale(it.scale)) } }))
        add(Opt(stringResource(R.string.top_style), styleNames[if (top.style >= 1) 1 else 0], onClick = { HomeStore.updateTop { it.copy(style = if (it.style >= 1) 0 else 1) } }))
        // 26.11.2026 (владелица): «прозрачность»: 0% непрозрачная, 100% совсем прозрачная; хранится по-прежнему непрозрачность (plateAlpha)
        add(Opt(stringResource(R.string.plate_alpha), (100 - top.plateAlpha).toString() + "%",
            { HomeStore.updateTop { it.copy(plateAlpha = (it.plateAlpha + 5).coerceAtMost(100)) } }, { HomeStore.updateTop { it.copy(plateAlpha = (it.plateAlpha - 5).coerceAtLeast(0)) } },
            onClick = { HomeStore.updateTop { it.copy(plateAlpha = if (it.plateAlpha <= 0) 100 else (it.plateAlpha - 10).coerceAtLeast(0)) } }, range = 0..100, enabled = top.style >= 1))
        add(Opt(stringResource(R.string.ord_icolor), if (icIdx >= 0) icNames[icIdx] else stringResource(R.string.ic_c_own),
            { Cfg.changeStatusIconPos(if (icPos < 0f) 1f else (icPos - 0.02f)) }, { Cfg.changeStatusIconPos(if (icPos < 0f) 0f else (icPos + 0.02f)) },
            onClick = { Cfg.changeStatusIconPos(icPresets[(icIdx + 1).mod(icPresets.size)]) }))
        // оформление верхней строки (по умолчанию как прежде; выбор применяется сразу): контур значков состояния, фон и скругление кнопок
        add(Opt(stringResource(R.string.top_outline), stringResource(when (Cfg.statusOutline) { "dark" -> R.string.top_o_dark; "white" -> R.string.top_o_white; "none" -> R.string.top_o_none; else -> R.string.top_o_auto }),
            onClick = { Cfg.changeStatusOutline(when (Cfg.statusOutline) { "auto" -> "dark"; "dark" -> "white"; "white" -> "none"; else -> "auto" }) }))
        add(Opt(stringResource(R.string.top_fill), stringResource(when (Cfg.barFill) { "glass" -> R.string.top_f_glass; "none" -> R.string.top_f_none; else -> R.string.top_f_solid }),
            onClick = { Cfg.changeBarFill(when (Cfg.barFill) { "solid" -> "glass"; "glass" -> "none"; else -> "solid" }) }))
        add(Opt(stringResource(R.string.top_shape), stringResource(when (Cfg.barShape) { "round" -> R.string.top_s_round; "square" -> R.string.top_s_square; else -> R.string.top_s_normal }),
            onClick = { Cfg.changeBarShape(when (Cfg.barShape) { "normal" -> "round"; "round" -> "square"; else -> "normal" }) }))
        // --- расположение
        add(Opt(stringResource(R.string.top_h_order), header = true))
        add(Opt(stringResource(R.string.top_order_open)) { setDlg(Dlg.Order) })
    }
    val more = buildList {
        // --- дополнительно (редкое): остаётся доступным и при скрытой строке
        add(Opt(stringResource(R.string.top_h_more), header = true))
        add(Opt(stringResource(R.string.dock_settings)) { close(); HomeDock.openSettings(ctx) })
        add(Opt(stringResource(R.string.voice_engine), Voice.label(ctx).take(26), onClick = { Voice.picking.value = true; close() }))
        add(Opt(stringResource(R.string.voice_bind_key), Voice.keyName(Voice.customCode(ctx)).ifEmpty { stringResource(R.string.voice_key_default) }, onClick = { Voice.capturing.value = true; close() }))
        add(Opt(stringResource(R.string.sel_glow), stringResource(when (Cfg.selGlow) { "weak" -> R.string.glow_weak; "strong" -> R.string.glow_strong; else -> R.string.glow_none }),
            onClick = { Cfg.changeSelGlow(when (Cfg.selGlow) { "none" -> "weak"; "weak" -> "strong"; else -> "none" }) }))
        add(Opt(stringResource(R.string.bg_title)) { setDlg(Dlg.Bg(Dlg.Top)) })
        add(Opt(stringResource(R.string.d_screen)) { setDlg(Dlg.Screen) })
        add(Opt(stringResource(R.string.d_program_settings)) { openAppSettings() })      // настройки программы
    }
    // верхняя строка скрыта: её настройки видны серыми, чтобы было понятно, что они ждут включения строки
    val opts = listOf(master) + body.map { if (barOn || it.header) it else it.dimmed() } + more
    ListDialog(stringResource(R.string.top_title), opts, close, footer = updatesFooter)
}

/** 25.0: тот же пункт, но серый и ничего не меняющий. */
private fun Opt.dimmed(): Opt = Opt(label, value, onDec, onInc, danger, icon, onRemove, removeIcon, wide, bar, choices, range, header, false, onClick)

@Composable
private fun HdAppActions(dlg: Dlg.AppActions, e: HdEnv) {
    val ctx = e.ctx; val scope = e.scope; val apps = e.apps; val setDlg = e.setDlg; val close = e.close; val updatesFooter = e.updatesFooter
    val openAppSettings = e.openAppSettings; val on = e.on; val off = e.off; val startMove = e.startMove; val startMoveStatus = e.startMoveStatus
    val pickImage = e.pickImage; val refreshWeather = e.refreshWeather; val addAppWidget = e.addAppWidget; val disableHome = e.disableHome
    val openUpdates = e.openUpdates; val configureWidget = e.configureWidget
    var lookAll by e.lookAllS
    var wgAll by e.wgAllS
            val e = apps.firstOrNull { it.pkg == dlg.pkg }
            if (e == null) { close(); return }
            // карточка действий привязывается к месту, где вызвана: ставим её у центра экрана
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.align(Alignment.Center).size(1.dp)) {
                    AppMenu(e, Cfg.isHidden(e.pkg), { Cfg.toggleHidden(e.pkg) }, {}, {}) { close(); Conn.refresh() }
                }
            }

        // выбор стиля баннера: четыре готовых варианта с превью, нажатие сохраняет баннер плитки
}

@Composable
private fun HdBannerStyle(dlg: Dlg.BannerStyle, e: HdEnv) {
    val ctx = e.ctx; val scope = e.scope; val apps = e.apps; val setDlg = e.setDlg; val close = e.close; val updatesFooter = e.updatesFooter
    val openAppSettings = e.openAppSettings; val on = e.on; val off = e.off; val startMove = e.startMove; val startMoveStatus = e.startMoveStatus
    val pickImage = e.pickImage; val refreshWeather = e.refreshWeather; val addAppWidget = e.addAppWidget; val disableHome = e.disableHome
    val openUpdates = e.openUpdates; val configureWidget = e.configureWidget
    var lookAll by e.lookAllS
    var wgAll by e.wgAllS
            val item = HomeStore.row(dlg.rowId)?.items?.firstOrNull { it.id == dlg.itemId }
            val entry = apps.firstOrNull { it.pkg == item?.ref }
            val back = { setDlg(Dlg.Look(dlg.rowId, dlg.itemId)) }
            if (item == null || entry == null) { close(); return }
            // цвет баннера: 0 по значку, 1..10 готовые цвета, последний свой (код #RRGGBB)
            var bci by remember(item.id) { mutableStateOf(0) }
            var bcCustom by remember(item.id) { mutableStateOf<Int?>(null) }
            val color: Int? = if (bci == BORDER_COLORS.size) bcCustom else if (bci == 0) null else BORDER_COLORS[bci].toInt()
            val previews by produceState<List<androidx.compose.ui.graphics.ImageBitmap>>(emptyList(), item.id, color) {
                value = withContext(Dispatchers.Default) { (0 until BannerGen.STYLES).map { BannerGen.make(ctx, entry, it, color).asImageBitmap() } }
            }
            val names = listOf(R.string.bn_s0, R.string.bn_s1, R.string.bn_s2, R.string.bn_s3, R.string.bn_s4, R.string.bn_s5, R.string.bn_s6, R.string.bn_s7)
            val total = BORDER_COLORS.size + 1
            val colorName = when (bci) { 0 -> stringResource(R.string.bn_color_icon); BORDER_COLORS.size -> stringResource(R.string.bn_color_own); else -> stringResource(BORDER_NAMES[bci]) }
            val opts = buildList {
                add(Opt(stringResource(R.string.bn_color), colorName,
                    { bci = (bci + total - 1) % total; if (bci == BORDER_COLORS.size && bcCustom == null) bci = BORDER_COLORS.size - 1 },
                    { bci = (bci + 1) % total; if (bci == BORDER_COLORS.size && bcCustom == null) bci = 0 }))
                // 26.11.2026 (слово владелицы: «откуда я знаю цифры»): свой цвет полоской оттенков, без кода #RRGGBB
                add(Opt(stringResource(R.string.bn_color_bar), bar = ColorBarSpec(
                    if (bci == BORDER_COLORS.size) ((bcCustom ?: 0).toLong() and 0xFFFFFFFFL) else 0L,
                    resetRes = R.string.bn_color_icon_btn,
                ) { c -> if (c == 0L) bci = 0 else { bcCustom = c.toInt(); bci = BORDER_COLORS.size } }))
                for (s in 0 until BannerGen.STYLES) {
                    add(Opt(stringResource(names[s]), icon = previews.getOrNull(s), wide = true, onClick = {
                        val ok = BannerGen.apply(ctx, dlg.rowId, item, entry, s, color)
                        if (!ok) Toast.makeText(ctx, ctx.getString(R.string.failed), Toast.LENGTH_SHORT).show()   // 26.11.2026: тост об успехе убран
                        back()
                    }))
                }
            }
            ListDialog(stringResource(R.string.bn_pick), opts, back)


        // предложение: у приложений на «Доме» нет баннера - создать красивые
}

@Composable
private fun HdBannerOffer(dlg: Dlg.BannerOffer, e: HdEnv) {
    val ctx = e.ctx; val scope = e.scope; val apps = e.apps; val setDlg = e.setDlg; val close = e.close; val updatesFooter = e.updatesFooter
    val openAppSettings = e.openAppSettings; val on = e.on; val off = e.off; val startMove = e.startMove; val startMoveStatus = e.startMoveStatus
    val pickImage = e.pickImage; val refreshWeather = e.refreshWeather; val addAppWidget = e.addAppWidget; val disableHome = e.disableHome
    val openUpdates = e.openUpdates; val configureWidget = e.configureWidget
    var lookAll by e.lookAllS
    var wgAll by e.wgAllS
            val pairs = dlg.items.mapNotNull { (rowId, itemId) ->
                val it = HomeStore.row(rowId)?.items?.firstOrNull { x -> x.id == itemId } ?: return@mapNotNull null
                val e = apps.firstOrNull { a -> a.pkg == it.ref } ?: return@mapNotNull null
                Triple(rowId, it, e)
            }
            if (pairs.isEmpty()) { close(); return }
            val names = pairs.joinToString(", ") { it.third.label }
            val opts = listOf(
                Opt(stringResource(R.string.bn_make_all)) {
                    close()
                    scope.launch {
                        var n = 0
                        for ((rowId, it, e) in pairs) {
                            val bmp = withContext(Dispatchers.Default) { runCatching { BannerGen.make(ctx, e, 0) }.getOrNull() }
                            if (bmp != null && HomeImg.saveBitmap(ctx, it.id, bmp)) { HomeStore.updateItem(rowId, it.id) { x -> x.copy(img = true) }; n++ }
                        }
                    }
                },
                Opt(stringResource(R.string.bn_later)) { close() },
                Opt(stringResource(R.string.bn_never)) { BannerGen.setNever(ctx, true); close() },
            )
            ListDialog(stringResource(R.string.bn_offer_title, pairs.size), opts, close, hint = names + "\n" + stringResource(R.string.bn_offer_hint))
}


private fun sourceName(ctx: android.content.Context, auto: String): String = when {
    auto == "watch_next" -> ctx.getString(R.string.home_watch_next)
    auto == "mine:fav" -> ctx.getString(R.string.mine_src_fav)
    auto == "mine:seen" -> ctx.getString(R.string.mine_src_seen)
    auto.startsWith("pkg:") -> runCatching {
        val p = auto.removePrefix("pkg:")
        ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(p, 0)).toString()
    }.getOrDefault(auto.removePrefix("pkg:"))
    auto.startsWith("ch:") -> auto.removePrefix("ch:").substringAfter(':')
    auto.startsWith("chm:") -> runCatching {
        ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(auto.removePrefix("chm:").substringBefore('|'), 0)).toString() + " · " + auto.substringAfter('|', "")
    }.getOrDefault(auto)
    auto.startsWith("cat:") -> runCatching {
        ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(auto.removePrefix("cat:").substringBefore('|'), 0)).toString()
    }.getOrDefault(auto.removePrefix("cat:").substringBefore('|'))
    else -> ""
}

/**
 * Выбор фона: один и тот же для «Дома» (menu = false) и для меню приложений (menu = true).
 * Цвет с готовыми вариантами и своим кодом, живой градиент, картинка, видео, анимация, подгонка и затемнение.
 */
@Composable
internal fun BgDialogHost(menu: Boolean, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var step by remember { mutableStateOf("main") }
    var pickKind by remember { mutableStateOf<String?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun cur() = if (menu) HomeStore.menuBg else HomeStore.layout.bg
    fun put(b: HBg) { if (menu) HomeStore.changeMenuBg(b) else HomeStore.setBg(b) }
    var ownPick by remember { mutableStateOf<String?>(null) }
    var videoWarn by remember { mutableStateOf<(() -> Unit)?>(null) }
    val wallSave = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream")) { to ->
        if (to != null) scope.launch {
            val type = HomeStore.layout.bg.type
            val done = withContext(Dispatchers.IO) { HomeBgFiles.exportWall(ctx, to, type) }
            Toast.makeText(ctx, ctx.getString(if (done) R.string.wall_saved else R.string.failed), Toast.LENGTH_LONG).show()
        }
    }
    fun saveBg(uri: android.net.Uri?, kind: String?, from: WallPic? = null, confirmed: Boolean = false) {
        // видео нагружает устройство: при включении спрашиваем (кнопки «Включить» / «Отмена»)
        if (uri != null && kind == "video" && !confirmed && cur().type != "video") { videoWarn = { saveBg(uri, kind, from, true) }; return }
        if (uri != null && kind != null) scope.launch {
            // на слабых приставках сохранение занимает несколько секунд: без сообщения кажется, что выбор не сработал
            Toast.makeText(ctx, ctx.getString(R.string.bg_saving), Toast.LENGTH_SHORT).show()
            val port = from?.portrait == true
            // «живое» фото телефона или наш файл обоев, выбранные как картинка: переделываются в наш формат
            val wallType = if ((kind == "image" || kind == "wall") && from == null) withContext(Dispatchers.IO) { HomeBgFiles.saveWall(ctx, uri, menu) } else null
            if (wallType != null) {
                put(cur().copy(type = wallType, d3 = wallType == "image"))
                WallNet.put(ctx, "mode_" + (if (menu) "menu" else "home"), "off")
                WallNet.setCredit(ctx, (if (menu) "menu" else "home") + (if (wallType == "video") "_v" else ""), null, null)
                Toast.makeText(ctx, ctx.getString(R.string.wall_added), Toast.LENGTH_SHORT).show()
                return@launch
            }
            if (kind == "wall") { Toast.makeText(ctx, ctx.getString(R.string.wall_bad), Toast.LENGTH_LONG).show(); return@launch }
            val ok = withContext(Dispatchers.IO) { if (kind == "image") HomeBgFiles.saveImage(ctx, uri, menu, port) else HomeBgFiles.saveMedia(ctx, uri, menu) }
            if (ok) put(cur().copy(type = kind, d3 = if (kind == "image") cur().d3 else false))
            // 15.11.2026 (Евгений, Telegram: «поставил картинку из своей папки, а потом на «Доме» картинка с копирайтом»): своя картинка или видео,
            // выбранные вручную, выключают ежедневную автосмену обоев этой поверхности, иначе на следующий день автосмена молча подменит выбор картинкой из интернета
            if (ok && from == null) WallNet.put(ctx, "mode_" + (if (menu) "menu" else "home"), "off")
            // подпись автора: только у картинки из интернета; любой другой выбор её снимает
            if (ok && kind == "video") WallNet.setCredit(ctx, (if (menu) "menu" else "home") + "_v", from, from?.let { HomeBgFiles.media(ctx, menu) })
            if (ok && kind == "image") WallNet.setCredit(ctx, (if (menu) "menu" else "home") + (if (port) "_p" else ""), from, from?.let { HomeBgFiles.image(ctx, menu, port) })
            val why = when (HomeBgFiles.lastFail) { "decode" -> R.string.bg_err_decode; "mem" -> R.string.bg_err_mem; "read" -> R.string.bg_err_read; else -> 0 }
            Toast.makeText(ctx, if (ok) ctx.getString(R.string.icon_saved) else ctx.getString(R.string.failed) + if (why != 0) ": " + ctx.getString(why) else "", if (ok) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
        }
    }
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri ->
        val kind = pickKind
        pickKind = null
        saveBg(uri, kind)
    }
    fun systemPick(kind: String) {
        pickKind = kind
        runCatching { picker.launch(if (kind == "video") "video/*" else if (kind == "wall") "*/*" else "image/*") }.onFailure {
            pickKind = null
            Toast.makeText(ctx, ctx.getString(R.string.icon_no_picker), Toast.LENGTH_LONG).show()
        }
    }
    // свой выбор из папок wallpaper, DCIM, Pictures, Download; системное окно (на части приставок пустое) остаётся запасным
    fun pick(kind: String) { ownPick = kind }
    ownPick?.let { k -> FilePickDialog(k, onPick = { u -> ownPick = null; saveBg(u, k) }, onSystem = { ownPick = null; systemPick(k) }, onClose = { ownPick = null }) }
    videoWarn?.let { w -> VideoWarnDialog(onYes = { videoWarn = null; w() }, onNo = { videoWarn = null }) }
    val bg = cur()
    when (step) {
        "folder" -> {
            // вернулись из системного разрешения: список читается заново
            val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
            val back = remember { androidx.compose.runtime.mutableIntStateOf(0) }
            androidx.compose.runtime.DisposableEffect(owner) {
                val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) back.intValue++ }
                owner.lifecycle.addObserver(obs)
                onDispose { owner.lifecycle.removeObserver(obs) }
            }
            val dirs by androidx.compose.runtime.produceState<List<Pair<java.io.File, Int>>?>(null, back.intValue) { value = withContext(Dispatchers.IO) { Storage.grant(ctx); FolderWalls.folders(ctx) } }
            val l = dirs
            val opts = when {
                l == null -> listOf(Opt(stringResource(R.string.working)) {})
                l.isEmpty() && !Storage.hasAccess(ctx) -> listOf(Opt(stringResource(R.string.bg_folder_access)) { Storage.ask(ctx) })
                l.isEmpty() -> listOf(Opt(stringResource(R.string.bg_folder_none)) { step = "main" })
                else -> l.map { (d, n) ->
                    Opt(d.name + " (" + n + ")", if (bg.type == "folder" && bg.folder == d.path) "✓" else d.parent.orEmpty().removePrefix("/storage/emulated/0").ifEmpty { "/" }) {
                        put(bg.copy(type = "folder", folder = d.path)); WallNet.put(ctx, "mode_" + (if (menu) "menu" else "home"), "off"); step = "main"
                    }
                }
            }
            ListDialog(stringResource(R.string.bg_folder_pick), opts, { step = "main" }, stringResource(R.string.bg_folder_hint))
        }
        "net" -> WallNetDialog(if (menu) "menu" else "home", onOwn = { step = "main"; pick("image") }, onOwnVideo = { step = "main"; pick("video") }, onClose = { step = "main" })
        "color" -> {
            val presets = listOf(
                0xFF000000 to R.string.c_black, 0xFF0B0B10 to R.string.c_dark, 0xFF1E293B to R.string.c_slate, 0xFF0F2A44 to R.string.c_navy,
                0xFF1E3A2F to R.string.c_green, 0xFF3B1F2E to R.string.c_wine, 0xFF2A2142 to R.string.c_purple, 0xFF3B2A1A to R.string.c_brown,
                0xFFF1F5F9 to R.string.c_light,
            )
            val opts = presets.map { (c, n) ->
                Opt(stringResource(n), if (bg.type == "color" && bg.color == c) "✓" else "") { put(bg.copy(type = "color", color = c)); step = "main" }
            } + Opt(stringResource(R.string.bg_hue_bar), bar = ColorBarSpec(
                if (bg.type == "color") bg.color else 0L,
                resetRes = R.string.c_dark, sat = 0.6f, value = 0.34f,
            ) { c -> put(bg.copy(type = "color", color = if (c == 0L) 0xFF0B0B10 else c)) })
            ListDialog(stringResource(R.string.bg_color), opts, { step = "main" })
        }
        else -> {
            val typeName = when (bg.type) {
                "color" -> stringResource(R.string.bg_color); "gradient" -> stringResource(R.string.bg_gradient); "image" -> stringResource(R.string.bg_image)
                "video" -> stringResource(R.string.bg_video); "anim" -> stringResource(R.string.bg_anim)
                "folder" -> stringResource(R.string.bg_folder); "system" -> stringResource(R.string.bg_system); else -> stringResource(R.string.bg_none)
            }
            val opts = buildList {
                add(Opt(stringResource(R.string.bg_none), if (bg.type == "none") "✓" else "") { put(bg.copy(type = "none")) })
                add(Opt(stringResource(R.string.bg_color), if (bg.type == "color") "✓" else "") { step = "color" })
                add(Opt(stringResource(R.string.bg_gradient), if (bg.type == "gradient") "✓" else "") { put(bg.copy(type = "gradient")) })
                add(Opt(stringResource(R.string.bg_image), if (bg.type == "image") "✓" else "") { pick("image") })
                add(Opt(stringResource(R.string.bg_net), "") { step = "net" })
                add(Opt(stringResource(R.string.bg_video), if (bg.type == "video") "✓" else "") { pick("video") })
                add(Opt(stringResource(R.string.bg_anim), if (bg.type == "anim") "✓" else "") { pick("anim") })
                add(Opt(stringResource(R.string.bg_folder), if (bg.type == "folder") "✓ " + java.io.File(bg.folder).name else "") { step = "folder" })
                if (!menu) add(Opt(stringResource(R.string.bg_system), if (bg.type == "system") "✓" else "") { put(bg.copy(type = "system")); WallNet.put(ctx, "mode_home", "off") })
                if (bg.type == "system") add(Opt(stringResource(R.string.bg_system_pick)) {
                    val tries = listOf(
                        android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SET_WALLPAPER), ctx.getString(R.string.bg_system_pick)),
                        android.content.Intent(android.app.WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER),
                    )
                    if (tries.none { i -> ctx.packageManager.resolveActivity(if (i.action == android.content.Intent.ACTION_CHOOSER) android.content.Intent(android.content.Intent.ACTION_SET_WALLPAPER) else i, 0) != null && runCatching { ctx.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess })
                        Toast.makeText(ctx, ctx.getString(R.string.bg_system_none), Toast.LENGTH_LONG).show()
                })
                if (bg.type == "folder") {
                    val names = listOf(R.string.ev_video, R.string.ev_resume, R.string.ev_1m, R.string.ev_5m, R.string.ev_15m, R.string.ev_30m, R.string.ev_1h, R.string.ev_3h, R.string.ev_1d)
                    val i = FolderWalls.EVERY.indexOf(bg.every).coerceAtLeast(0)
                    fun go(d: Int) { put(bg.copy(every = FolderWalls.EVERY[(i + d + names.size) % names.size])) }
                    add(Opt(stringResource(R.string.bg_every), stringResource(names[i]), { go(-1) }, { go(1) }, onClick = { go(1) }))
                    add(Opt(stringResource(R.string.bg_order), stringResource(if (bg.shuffle) R.string.bg_order_rnd else R.string.bg_order_seq), onClick = { put(bg.copy(shuffle = !bg.shuffle)) }))
                }
                if (bg.type == "video" || bg.type == "folder") add(Opt(stringResource(R.string.bg_sound), if (bg.sound == 0) stringResource(R.string.off) else "${bg.sound}%",
                    { put(bg.copy(sound = (bg.sound - 10).coerceAtLeast(0))) }, { put(bg.copy(sound = (bg.sound + 10).coerceAtMost(100))) },
                    onClick = { put(bg.copy(sound = if (bg.sound == 0) 50 else 0)) }))
                if (bg.type == "video" || bg.type == "folder") add(Opt(stringResource(R.string.bg_heavy), stringResource(if (bg.heavy) R.string.bg_heavy_soft else R.string.bg_heavy_still),
                    onClick = { put(bg.copy(heavy = !bg.heavy)) }))
                if (bg.type == "image" || bg.type == "video" || bg.type == "anim" || bg.type == "folder")
                    add(Opt(stringResource(R.string.bg_fit), if (bg.fit == "stretch") stringResource(R.string.bg_fit_stretch) else stringResource(R.string.bg_fit_crop),
                        onClick = { put(bg.copy(fit = if (bg.fit == "stretch") "crop" else "stretch")) }))
                // размытие картинки и видео: дешёвое (уменьшенное чтение), на слабых устройствах нагрузки не добавляет
                if (bg.type == "image" || bg.type == "video" || bg.type == "anim" || bg.type == "folder") add(Opt(stringResource(R.string.bg_blur), "${bg.blur}%",
                    { put(bg.copy(blur = (bg.blur - 5).coerceAtLeast(0))) }, { put(bg.copy(blur = (bg.blur + 5).coerceAtMost(100))) }))
                if (!menu && bg.type == "image" && DepthCut.supported) {
                    val has = remember(DepthCut.ver) { DepthCut.ready(ctx) }
                    val pr = DepthCut.progress
                    add(Opt(stringResource(R.string.bg_3d), when {
                        pr >= 0 -> "$pr%"
                        !has -> stringResource(R.string.bc_nn_get)
                        else -> onOff(bg.d3, stringResource(R.string.on), stringResource(R.string.off))
                    }, onClick = { if (!has) { DepthCut.download(ctx); put(bg.copy(d3 = true)) } else put(bg.copy(d3 = !bg.d3)) }))
                }
                // что носит ветер: только когда картинка живая («3D-обои» или движение у крупных часов)
                if (!menu && bg.type == "image" && (bg.d3 || LiveWall.clockMotion)) {
                    add(Opt(stringResource(R.string.fly_title), stringResource(if (bg.flyOn) R.string.on else R.string.off), onClick = { put(bg.copy(flyOn = !bg.flyOn)) }))
                    if (bg.flyOn) add(Opt(stringResource(R.string.fly_what), stringResource(flyName(bg.fly)), onClick = { put(bg.copy(fly = flyNext(bg.fly))) }))
                }
                if (!menu) add(Opt(stringResource(R.string.wall_open)) { pick("wall") })
                if (!menu && (bg.type == "video" || (bg.type == "image" && bg.d3))) add(Opt(stringResource(R.string.wall_export)) {
                    val here = {
                        scope.launch {
                            val type = HomeStore.layout.bg.type
                            val where = withContext(Dispatchers.IO) { HomeBgFiles.exportWallHere(ctx, type) }
                            Toast.makeText(ctx, if (where != null) ctx.getString(R.string.wall_saved_to, where) else ctx.getString(R.string.failed), Toast.LENGTH_LONG).show()
                        }
                        Unit
                    }
                    if (HomeBgFiles.hasSaveWindow(ctx)) runCatching { wallSave.launch("oboi-3d." + WallFile.EXT) }.onFailure { here() } else here()
                })
                if (bg.type != "none") add(Opt(stringResource(R.string.bg_dim), "${bg.dim}%",
                    { put(bg.copy(dim = (bg.dim - 1).coerceAtLeast(0))) }, { put(bg.copy(dim = (bg.dim + 1).coerceAtMost(80))) }))
                if (!menu && bg.type != "none") {
                    add(Opt(stringResource(R.string.bg_card), stringResource(if (bg.card) R.string.on else R.string.off), onClick = { put(bg.copy(card = !bg.card)) }))
                    add(Opt(stringResource(R.string.bg_soft), stringResource(if (bg.soft) R.string.on else R.string.off), onClick = { put(bg.copy(soft = !bg.soft)) }))
                }
            }
            ListDialog(stringResource(if (menu) R.string.bg_menu_title else R.string.bg_title).trimEnd('.', '…') + ": " + typeName, opts, onClose, stringResource(R.string.bg_hint))
        }
    }
}


/** «Изменить значок…» у плитки или строки «Дома»: своя картинка (файл hm_<id>.png входит в резервную копию) или сброс. Вынесено из HomeDialogs: функция не помещалась в лимит размера метода JVM. */
@Composable
private fun IconEditDialog(dlg: Dlg.IconEdit, pickImage: (String) -> Unit, setDlg: (Dlg?) -> Unit, close: () -> Unit) {
    val item = HomeStore.row(dlg.rowId)?.items?.firstOrNull { it.id == dlg.itemId }
    if (item == null) { close(); return }
    val opts = buildList {
        add(Opt(stringResource(R.string.icon_pick_tile)) { close(); pickImage(item.id) })
        if (item.img) add(Opt(stringResource(R.string.icon_reset)) { HomeImg.delete(item.id); HomeStore.updateItem(dlg.rowId, item.id) { it.copy(img = false) }; close() })
    }
    ListDialog(stringResource(R.string.icon_edit), opts, { setDlg(Dlg.ItemD(dlg.rowId, dlg.itemId)) })
}


/** Настройки «Дома» (вынесено из общего окна, чтобы метод не превышал предел размера). */
@Composable
private fun HomeScreenDialog(setDlg: (Dlg?) -> Unit, close: () -> Unit, disableHome: () -> Unit) {
    val ctx = LocalContext.current
    val on = stringResource(R.string.on)
    val off = stringResource(R.string.off)

            var sureReset by remember { mutableStateOf(false) }

            var sureOff by remember { mutableStateOf(false) }

            // значения переключателей лежат в настройках, а не в состоянии Compose: счётчик заставляет окно перерисоваться после нажатия

            var rev by remember { mutableStateOf(0) }

            val ringAccent = LocalTh.current.accent

            val homeRingSwatch = remember(Cfg.homeRing, ringAccent) {

                colorDot(if (Cfg.homeRing == 0) ringAccent.toArgb() else Cfg.RING_COLORS[Cfg.homeRing].toInt())

            }

            val modeName = { v: Int, show: Int, hide: Int, auto: Int -> ctx.getString(when (v) { 1 -> show; 2 -> hide; else -> auto }) }

            val opts = listOf(

                // простые «Вкл / Выкл»; без выбора пользователя по умолчанию на ТВ полоска включена, а системные панели выключены, на телефоне наоборот

                Opt(stringResource(R.string.top_mode), (rev * 0).let { if (TopMode.visible(ctx)) on else off },

                    onClick = { TopMode.set(ctx, if (TopMode.visible(ctx)) 2 else 1); rev++ }),

                Opt(stringResource(R.string.sb_status), (rev * 0).let { if (SysBars.hidden(ctx, false)) off else on },

                    onClick = { SysBars.set(ctx, false, if (SysBars.hidden(ctx, false)) 1 else 2); (ctx as? android.app.Activity)?.let { SysBars.apply(it) }; rev++ }),

                Opt(stringResource(R.string.sb_nav), (rev * 0).let { if (SysBars.hidden(ctx, true)) off else on },

                    onClick = { SysBars.set(ctx, true, if (SysBars.hidden(ctx, true)) 1 else 2); (ctx as? android.app.Activity)?.let { SysBars.apply(it) }; rev++ }),

                Opt(stringResource(R.string.top_hub)) { setDlg(Dlg.Top) },

                // раздел «Виджет часов и погоды»: настройки вида первого виджета часов или погоды на «Доме» (у каждого виджета свои, они же в меню виджета)

                Opt(stringResource(R.string.ws_section)) { val f = firstStyledWidget(); if (f != null) setDlg(Dlg.WidgetStyle(f.first, f.second)) else toastNoWidget(ctx) },
                Opt(stringResource(R.string.sv_title)) { ctx.startActivity(android.content.Intent(ctx, SaverSettingsActivity::class.java)) },

                Opt(stringResource(R.string.screen_row_gap), "${HomeStore.layout.rowGap}",

                    { HomeStore.set(HomeStore.layout.copy(rowGap = (HomeStore.layout.rowGap - 1).coerceAtLeast(0))); rev++ },

                    { HomeStore.set(HomeStore.layout.copy(rowGap = (HomeStore.layout.rowGap + 1).coerceAtMost(60))); rev++ }),

                // цвет рамки выделения «Дома» (меню настраивается отдельно в настройках меню); у плитки или виджета свой цвет важнее

                Opt(stringResource(R.string.home_ring_title), stringResource(if (Cfg.homeRing == 0) R.string.ring_default else BORDER_NAMES[Cfg.homeRing]),

                    { Cfg.changeHomeRing((Cfg.homeRing + Cfg.RING_COLORS.size - 1) % Cfg.RING_COLORS.size) },

                    { Cfg.changeHomeRing((Cfg.homeRing + 1) % Cfg.RING_COLORS.size) },

                    icon = homeRingSwatch),

                Opt(stringResource(R.string.bg_title)) { setDlg(Dlg.Bg(Dlg.Screen)) },

                Opt(if (sureReset) stringResource(R.string.screen_reset_sure) else stringResource(R.string.screen_reset), danger = true) {

                    if (sureReset) { HomeStore.resetLayout(); close() } else sureReset = true

                },

                Opt(if (sureOff) stringResource(R.string.screen_off_sure) else stringResource(R.string.screen_off_home), danger = true) {

                    if (sureOff) { close(); disableHome() } else sureOff = true

                },

            )

            ListDialog(stringResource(R.string.screen_title), opts, close)

        }


/** 20.0: верхняя строка одним блоком: размер, порядок и показ каждого элемента, пустые места, положение часов. */
@Composable
private fun HdOrder(e: HdEnv) {
    val ctx = e.ctx; val setDlg = e.setDlg; val close = e.close; val updatesFooter = e.updatesFooter; val on = e.on; val off = e.off
    val top = HomeStore.layout.top
    val order = TopOrder.normalize(top)
    val opts = buildList {
        for (id in order) add(Opt(topItemLabel(id), if (TopOrder.isGap(id)) "" else onOff(TopOrder.visible(ctx, top, id), on, off), onClick = { setDlg(Dlg.TopItem(id)) }))
        add(Opt(stringResource(R.string.cclock_name), onOff(top.status.firstOrNull { it.id == "cclock" }?.visible == true, on, off), onClick = { setDlg(Dlg.TopItem("cclock")) }))
        add(Opt(stringResource(R.string.ord_add_gap)) { HomeStore.addGap() })
        add(Opt(stringResource(R.string.ord_reset)) { HomeStore.updateTop { it.copy(order = emptyList(), scale = 100) } })
        add(Opt(stringResource(R.string.top_hub_back)) { setDlg(Dlg.Top) })
    }
    ListDialog(stringResource(R.string.top_order_title), opts, { setDlg(Dlg.Top) }, footer = updatesFooter)
}

@Composable
private fun HdTopItem(dlg: Dlg.TopItem, e: HdEnv) {
    val ctx = e.ctx; val setDlg = e.setDlg; val updatesFooter = e.updatesFooter; val on = e.on; val off = e.off
    val id = dlg.id
    val top = HomeStore.layout.top
    if (id != "cclock" && id !in TopOrder.normalize(top)) { setDlg(Dlg.Order); return }
    val st = top.status.firstOrNull { it.id == id }
    val opts = buildList {
        add(Opt(stringResource(R.string.top_hub)) { setDlg(Dlg.Top) })      // 26.11.2026: общие настройки верхней строки (25.0: одно окно вместо двух)
        if (!TopOrder.isGap(id)) add(Opt(stringResource(R.string.d_move)) { e.close(); e.startMoveStatus(id) })
        if (id != "cclock") {
            add(Opt(stringResource(R.string.ord_left)) { HomeStore.moveItem(id, -1) })
            add(Opt(stringResource(R.string.ord_right)) { HomeStore.moveItem(id, 1) })
            add(Opt(stringResource(R.string.ord_first)) { HomeStore.moveItemTo(id, true) })
            add(Opt(stringResource(R.string.ord_last)) { HomeStore.moveItemTo(id, false) })
        }
        if (TopOrder.isGap(id)) add(Opt(stringResource(R.string.ord_remove)) { HomeStore.removeGap(id); setDlg(Dlg.Order) })
        else add(Opt(stringResource(R.string.ord_show), onOff(TopOrder.visible(ctx, top, id), on, off), onClick = { TopOrder.toggle(ctx, id) }))
        if (id == "search") add(Opt(stringResource(R.string.top_search_kind), enabled = top.searchMode != SearchMode.OFF,
            choices = ChoiceSpec(listOf(R.string.tk_field, R.string.tk_icon, R.string.tk_mic).map { stringResource(it) }, (if (top.searchMode != SearchMode.OFF) top.searchMode else top.searchLast) - 1) { i -> HomeStore.updateTop { it.withSearchMode(i + 1) } }))
        if (id == "clean") add(Opt(stringResource(R.string.top_clean_plate), onOff(top.cleanPlate, on, off), onClick = { HomeStore.updateTop { it.copy(cleanPlate = !it.cleanPlate) } }))
        if ((id == "time" || id == "cclock") && st != null) {
            add(Opt(stringResource(R.string.wg_time_fmt), if ((st.opt and 1) != 0) "12 h" else "24 h", onClick = { HomeStore.updateStatus(id) { it.copy(opt = it.opt xor 1) } }))
            add(Opt(stringResource(R.string.wg_seconds), onOff((st.opt and 2) != 0, on, off), onClick = { HomeStore.updateStatus(id) { it.copy(opt = it.opt xor 2) } }))
            if (id == "cclock") addAll(timeFaceOpts(st.opt, on, off, setDlg))
        }
        if (id == "date" && st != null) {
            add(Opt(stringResource(R.string.st_date_fmt), dateSample(st.opt), onClick = { HomeStore.updateStatus(id) { it.copy(opt = dateNext(it.opt)) } }))
            add(Opt(stringResource(R.string.date_year), onOff(dateYear(st.opt), on, off), onClick = { HomeStore.updateStatus(id) { it.copy(opt = (it.opt and 24.inv()) or (if (dateYear(it.opt)) 16 else 8)) } }))
        }
    }
    ListDialog(topItemLabel(id), opts, { setDlg(Dlg.Order) }, footer = updatesFooter)
}

/** 20.0: часы по центру экрана (крупнее), циферблат вместо цифр, его фон, цвета стрелок и размер. */
@Composable
private fun timeFaceOpts(opt: Int, on: String, off: String, setDlg: (Dlg?) -> Unit): List<Opt> {
    val bgNames = listOf(R.string.face_bg_0, R.string.face_bg_1, R.string.face_bg_2, R.string.face_bg_3, R.string.face_bg_4).map { stringResource(it) }
    val handNames = listOf(R.string.face_hands_0, R.string.face_hands_1, R.string.face_hands_2, R.string.face_hands_3, R.string.face_hands_4).map { stringResource(it) }
    val out = ArrayList<Opt>()
    val hctx = androidx.compose.ui.platform.LocalContext.current
    val hourNames = listOf(R.string.hour_0, R.string.hour_1, R.string.hour_2, R.string.hour_3).map { stringResource(it) }
    val stepNow = ClockFace.sizeStep(opt)
    out += Opt(stringResource(R.string.clock_size), (stepNow + 1).toString() + " / 4",
        onDec = { HomeStore.updateStatus("cclock") { it.copy(opt = ClockFace.withSize(it.opt, (ClockFace.sizeStep(it.opt) - 1).coerceAtLeast(0))) } },
        onInc = { HomeStore.updateStatus("cclock") { it.copy(opt = ClockFace.withSize(it.opt, (ClockFace.sizeStep(it.opt) + 1).coerceAtMost(3))) } },
        onClick = { HomeStore.updateStatus("cclock") { it.copy(opt = ClockFace.withSize(it.opt, (ClockFace.sizeStep(it.opt) + 1) % 4)) } })
    out += Opt(stringResource(R.string.clock_analog), onOff(ClockFace.on(opt), on, off), onClick = { HomeStore.updateStatus("cclock") { it.copy(opt = it.opt xor 32) } })
    if (ClockFace.on(opt)) {
        out += Opt(stringResource(R.string.face_bg), bgNames[ClockFace.bg(opt)], onClick = { HomeStore.updateStatus("cclock") { it.copy(opt = ClockFace.withBg(it.opt, (ClockFace.bg(it.opt) + 1) % 5)) } })
        out += Opt(stringResource(R.string.face_hands), handNames[ClockFace.hands(opt)], onClick = { HomeStore.updateStatus("cclock") { it.copy(opt = ClockFace.withHands(it.opt, (ClockFace.hands(it.opt) + 1) % 5)) } })
    }
    out += Opt(stringResource(R.string.hour_signal), hourNames[HourSignal.mode(opt)], onClick = {
        val nm = (HourSignal.mode(opt) + 1) % 4
        HomeStore.updateStatus("cclock") { it.copy(opt = HourSignal.withMode(it.opt, nm)) }
        if (nm != 0) HourSignal.fire(hctx, nm, java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY), ClockFace.on(opt))     // сразу показать, как звучит
    })
    out += hourSignalOpts(HourSignal.mode(opt), setDlg)      // часы работы, громкость, проверка, свои звуки, будильники
    return out
}

private fun flyName(kind: Int): Int = when (kind) {
    Flyers.LEAVES -> R.string.fly_leaves; Flyers.SNOW -> R.string.fly_snow; Flyers.PETALS -> R.string.fly_petals; else -> R.string.fly_money
}

/** Следующее из того, что может летать, по кругу. */
private fun flyNext(kind: Int): Int = if (kind + 1 < Flyers.KINDS) kind + 1 else Flyers.MONEY

/** 26.0: выбор программ для значков в верхней строке: нажатие добавляет или убирает значок, галочка у уже добавленных. */
@Composable
private fun HdPickTopApp(e: HdEnv) {
    val apps = e.apps
    val have = HomeStore.layout.top.status.filter { TopApps.isApp(it.id) }.map { TopApps.pkg(it.id) }.toSet()
    val opts = apps.sortedBy { it.label.lowercase() }.map { en ->
        Opt(en.label, if (en.pkg in have) "✓" else "", icon = en.bmp ?: runCatching { en.icon.toBitmap(64, 64).asImageBitmap() }.getOrNull(), onClick = {
            if (en.pkg in have) TopApps.remove(en.pkg) else TopApps.add(en.pkg)
        })
    }
    ListDialog(stringResource(R.string.top_app_pick), opts, { e.setDlg(Dlg.Top) })
}
