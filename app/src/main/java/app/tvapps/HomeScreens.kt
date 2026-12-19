package app.tvapps

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 28.0: несколько экранов «Дома»: у каждого свои строки, фон, название и переход. Верхняя строка общая. */
data class HScreen(val id: String, val name: String, val anim: Int = 0)

object Screens {
    /** Переходы: проявление, сдвиг, приближение, без движения. */
    const val ANIMS = 4

    var rev by mutableIntStateOf(0); private set

    fun list(): List<HScreen> {
        @Suppress("UNUSED_VARIABLE") val d = rev
        val a = runCatching { JSONArray(HomeStore.pref("home_screens") ?: "") }.getOrNull()
        val l = if (a == null) emptyList() else (0 until a.length()).map { a.getJSONObject(it).let { o -> HScreen(o.optString("id"), o.optString("n"), o.optInt("a")) } }
        return l.ifEmpty { listOf(HScreen("", "")) }
    }

    /** "" - первый, «главный» экран: его картинка фона лежит под прежним именем. */
    val current: String get() { @Suppress("UNUSED_VARIABLE") val d = rev; return HomeStore.pref("home_screen") ?: "" }

    private fun save(l: List<HScreen>) {
        HomeStore.putPref("home_screens", JSONArray(l.map { JSONObject().put("id", it.id).put("n", it.name).put("a", it.anim) }).toString())
        rev++
    }

    fun index(): Int = list().indexOfFirst { it.id == current }.coerceAtLeast(0)

    fun switch(id: String) {
        val cur = current
        if (id == cur || list().none { it.id == id }) return
        HomeStore.flush()
        val top = HomeStore.layout.top
        HomeStore.pref("home_layout")?.let { HomeStore.putPref("home_layout_$cur", it) }
        val next = HomeStore.pref("home_layout_$id")
        HomeStore.putPref("home_screen", id)
        HomeStore.loadScreen(next, top)
        rev++
    }

    fun step(d: Int) {
        val l = list()
        if (l.size > 1) switch(l[(index() + d + l.size) % l.size].id)
    }

    /** Новый экран из готовой раскладки; сразу открывается. */
    fun add(ctx: Context, name: String, layout: HLayout) {
        val l = list()
        val id = "s" + java.lang.Long.toString(System.currentTimeMillis(), 36)
        save(l + HScreen(id, name))
        HomeStore.putPref("home_layout_$id", HomeStore.json(layout))
        switch(id)
    }

    /** Копия текущего экрана: у значков новые номера, картинки плиток и фона копируются. */
    fun copyCurrent(ctx: Context, name: String) {
        val src = HomeStore.layout
        val bgImage = HomeBgFiles.image(ctx, false)
        val bgImageP = HomeBgFiles.image(ctx, false, true)
        val media = HomeBgFiles.media(ctx, false)
        val rows = src.rows.map { r ->
            r.copy(id = HomeStore.newId("r"), items = r.items.map { it.let { old -> val n = old.copy(id = HomeStore.newId("i")); if (old.img) HomeImg.copy(ctx, old.id, n.id); n } })
        }
        add(ctx, name, src.copy(rows = rows))
        runCatching {
            if (bgImage.exists()) bgImage.copyTo(HomeBgFiles.image(ctx, false), true)
            if (bgImageP.exists()) bgImageP.copyTo(HomeBgFiles.image(ctx, false, true), true)
            if (media.exists()) media.copyTo(HomeBgFiles.media(ctx, false), true)
            HomeStore.bumpImg()
        }
    }

    fun rename(id: String, name: String) = save(list().map { if (it.id == id) it.copy(name = name.trim()) else it })
    fun setAnim(id: String, a: Int) = save(list().map { if (it.id == id) it.copy(anim = a) else it })
    fun move(id: String, d: Int) {
        val l = list().toMutableList()
        val i = l.indexOfFirst { it.id == id }
        val j = i + d
        if (i < 0 || j < 0 || j > l.lastIndex) return
        l.add(j, l.removeAt(i))
        save(l)
    }

    /** Убирает экран. Первый ("") не убирается: его содержимое стирают строками. */
    fun remove(ctx: Context, id: String) {
        if (id.isEmpty() || list().size < 2) return
        if (current == id) switch(list().first { it.id != id }.id)
        HomeStore.pref("home_layout_$id")?.let { s -> HomeStore.parse(s)?.rows?.forEach { r -> r.items.forEach { HomeImg.delete(it.id) } } }
        HomeStore.putPref("home_layout_$id", null)
        HomeBgFiles.files(ctx, id).forEach { it.delete() }
        save(list().filter { it.id != id })
    }

    fun title(ctx: Context, s: HScreen, i: Int): String = s.name.ifBlank { ctx.getString(R.string.scr_n, i + 1) }
}

/** 28.0: вид строки без её содержимого: для «всем строкам», своих шаблонов и передачи оформления. */
object RowLook {
    fun of(r: HRow): JSONObject {
        val o = JSONObject().put("k", r.kind).put("size", r.size).put("gap", r.gap).put("fit", r.fit).put("wrap", r.wrap).put("pl", r.perLine).put("lb", r.labels)
            .put("im", r.itemMode).put("as", r.aspect).put("ow", r.outW).put("oc", r.outC).put("or", r.outR).put("bm", r.bgMode).put("al", r.align)
            .put("st", r.showTitle).put("big", r.big).put("top", r.top).put("pk", r.pack)
        r.items.firstOrNull()?.let { i -> o.put("item", JSONObject().put("rd", i.radius).put("bg", i.bg).put("sh", i.shadow).put("bw", i.borderW).put("bc", i.borderC).put("bh", i.borderHover)) }
        r.slots.firstOrNull()?.let { w -> o.put("slot", JSONObject().put("rd", w.radius).put("bw", w.borderW).put("bc", w.borderC).put("bh", w.borderHover)) }
        return o
    }

    /** Строке того же вида переходит всё оформление; строке другого вида только рамка, фон и расстояния. */
    fun apply(r: HRow, o: JSONObject): HRow {
        var n = r.copy(
            gap = o.optInt("gap", r.gap), outW = o.optInt("ow", r.outW), outC = o.optLong("oc", r.outC), outR = o.optInt("or", r.outR),
            bgMode = o.optInt("bm", r.bgMode).coerceIn(0, 3), showTitle = o.optBoolean("st", r.showTitle),
        )
        if (o.optString("k") != r.kind) return n
        n = n.copy(
            size = o.optInt("size", r.size), fit = o.optBoolean("fit", r.fit), wrap = o.optBoolean("wrap", r.wrap), perLine = o.optInt("pl", r.perLine),
            labels = o.optBoolean("lb", r.labels), itemMode = o.optString("im", r.itemMode), aspect = o.optString("as", r.aspect),
            align = o.optInt("al", r.align).coerceIn(0, 3), big = o.optBoolean("big", r.big), pack = o.optString("pk", r.pack),
        )
        o.optJSONObject("item")?.let { s ->
            val mode = n.itemMode
            n = n.copy(items = n.items.map {
                it.copy(mode = mode, showLabel = mode == "icon", radius = s.optInt("rd", it.radius), bg = s.optInt("bg", it.bg), shadow = s.optBoolean("sh", it.shadow),
                    borderW = s.optInt("bw", it.borderW), borderC = s.optLong("bc", it.borderC), borderHover = s.optBoolean("bh", it.borderHover))
            })
        }
        o.optJSONObject("slot")?.let { s ->
            n = n.copy(slots = n.slots.map { it.copy(radius = s.optInt("rd", it.radius), borderW = s.optInt("bw", it.borderW), borderC = s.optLong("bc", it.borderC), borderHover = s.optBoolean("bh", it.borderHover)) })
        }
        return n
    }

    fun toAll(rowId: String) {
        val src = HomeStore.row(rowId) ?: return
        val look = of(src)
        HomeStore.set(HomeStore.layout.copy(rows = HomeStore.layout.rows.map { if (it.id == rowId) it else apply(it, look).copy(top = it.top) }))
    }

    fun templates(): List<Pair<String, JSONObject>> {
        val a = runCatching { JSONArray(HomeStore.pref("row_templates") ?: "") }.getOrNull() ?: return emptyList()
        return (0 until a.length()).map { a.getJSONObject(it).let { o -> o.optString("n") to o.getJSONObject("l") } }
    }
    private fun saveTemplates(l: List<Pair<String, JSONObject>>) = HomeStore.putPref("row_templates", JSONArray(l.map { JSONObject().put("n", it.first).put("l", it.second) }).toString())
    fun addTemplate(name: String, row: HRow) = saveTemplates(templates().filter { it.first != name } + (name to of(row)))
    fun removeTemplate(name: String) = saveTemplates(templates().filter { it.first != name })
}

/** 28.0: оформление «Дома» (фон, расстояния, вид строк и верхней строки) без приложений: в файл и из файла. */
object LookFile {
    const val EXT = "amlook"

    fun make(ctx: Context): String {
        val l = HomeStore.layout
        val o = JSONObject().put("app", "TVApps-look").put("bg", l.bg.copy(folder = "").toJson()).put("rg", l.rowGap)
            .put("top", JSONObject().put("big", l.top.big).put("scale", l.top.scale).put("pa", l.top.plateAlpha).put("style", l.top.style))
            .put("rows", JSONArray(l.rows.map { RowLook.of(it) }))
        val img = HomeBgFiles.image(ctx, false)
        if (l.bg.type == "image" && img.exists() && img.length() < 6_000_000) o.put("pic", android.util.Base64.encodeToString(img.readBytes(), android.util.Base64.NO_WRAP))
        return o.toString()
    }

    fun apply(ctx: Context, text: String): Boolean = runCatching {
        val o = JSONObject(text)
        if (o.optString("app") != "TVApps-look") return false
        val pic = o.optString("pic")
        var bg = bgFromJson(o.getJSONObject("bg"))
        if (bg.type == "image") {
            if (pic.isEmpty()) bg = HomeStore.layout.bg
            else { HomeBgFiles.image(ctx, false).writeBytes(android.util.Base64.decode(pic, android.util.Base64.NO_WRAP)); HomeBgFiles.image(ctx, false, true).delete() }
        } else if (bg.type == "video" || bg.type == "anim" || bg.type == "folder") bg = HomeStore.layout.bg   // сам ролик или папка в файл не входят
        val looks = o.getJSONArray("rows").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        // строки берут вид по порядку среди строк того же вида; лишним достаётся последний
        val used = HashMap<String, Int>()
        val rows = HomeStore.layout.rows.map { r ->
            val same = looks.filter { it.optString("k") == r.kind }
            if (same.isEmpty()) r else {
                val i = used.getOrDefaultCompat(r.kind, 0)
                used[r.kind] = i + 1
                val look = same[i.coerceAtMost(same.size - 1)]
                RowLook.apply(r, look).copy(top = look.optInt("top", r.top))
            }
        }
        val t = o.optJSONObject("top")
        val top = HomeStore.layout.top.let { old -> if (t == null) old else old.copy(big = t.optBoolean("big", old.big), scale = t.optInt("scale", old.scale), plateAlpha = t.optInt("pa", old.plateAlpha), style = t.optInt("style", old.style)) }
        HomeStore.set(HomeStore.layout.copy(rows = rows, bg = bg, rowGap = o.optInt("rg", HomeStore.layout.rowGap), top = top))
        HomeStore.bumpImg()
        true
    }.getOrDefault(false)

    private fun HashMap<String, Int>.getOrDefaultCompat(k: String, d: Int): Int = this[k] ?: d

    /** Пишет файл в «Загрузки» (если туда нельзя, в папку программы). Возвращает, куда сохранено. */
    fun save(ctx: Context): String? {
        val name = "oformlenie-" + java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date()) + "." + EXT
        val data = make(ctx).toByteArray()
        if (Build.VERSION.SDK_INT >= 29) {
            val ok = runCatching {
                val v = android.content.ContentValues()
                v.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name)
                v.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
                v.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS)
                val uri = ctx.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!
                ctx.contentResolver.openOutputStream(uri)!!.use { it.write(data) }
            }.isSuccess
            if (ok) return "Download/$name"
        } else {
            @Suppress("DEPRECATION")
            val f = File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), name)
            if (runCatching { f.parentFile?.mkdirs(); f.writeBytes(data) }.isSuccess) return f.path
        }
        val own = ctx.getExternalFilesDir(null) ?: return null
        val f = File(own, name)
        return if (runCatching { f.writeBytes(data) }.isSuccess) f.path else null
    }

    @Suppress("DEPRECATION")
    fun found(ctx: Context): List<File> {
        return listOfNotNull(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), ctx.getExternalFilesDir(null))
            .flatMap { it.listFiles()?.toList().orEmpty() }.filter { it.extension.equals(EXT, true) }.sortedByDescending { it.name }
    }
}

/** Готовые наборы экранов. */
object ScreenPresets {
    val NAMES = listOf(R.string.preset_movie, R.string.preset_simple)

    fun make(ctx: Context, i: Int, apps: List<Entry>): HLayout {
        val top = HomeStore.layout.top
        fun row(kind: String = "apps") = HRow(HomeStore.newId("r"), kind = kind)
        val mine = apps.filter { !it.system && it.pkg != ctx.packageName && !Cfg.isHidden(it.pkg) && !it.isFolder }
        val order = Cfg.favorites.mapNotNull { p -> apps.firstOrNull { it.pkg == p } } + mine.sortedByDescending { Cfg.lastLaunch(it.pkg) }
        fun items(n: Int, mode: String) = order.distinctBy { it.pkg }.take(n).map { HItem(HomeStore.newId("i"), "app", it.pkg, mode = mode, showLabel = mode == "icon") } +
            HItem(HomeStore.newId("i"), "menu", mode = mode, showLabel = mode == "icon")
        return when (i) {
            0 -> HLayout(top, listOf(
                row("cards").copy(title = ctx.getString(R.string.preset_continue), auto = "watch_next", size = 130, count = 20, big = true),
                row().copy(items = items(8, "banner"), size = 72),
                row("cards").copy(title = ctx.getString(R.string.preset_seen), auto = "mine:seen", size = 100, count = 20),
            ), HBg("gradient", 0xFF0F2A44, card = true, soft = true))
            else -> HLayout(top, listOf(
                row("widgets").copy(size = 260, slots = listOf(HWidget("bigclock", n = 75, flag = true))),
                row().copy(items = items(6, "banner"), size = 90, align = 2),
            ), HBg("color", 0xFF0B0B10))
        }
    }
}

/** Окно «Экраны „Дома“»: переход на экран, новый (пустой, копия, готовый набор), название, переход, порядок, удаление. */
@Composable
internal fun ScreensDialog(apps: List<Entry>, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var step by remember { mutableStateOf("main") }
    val list = Screens.list()
    val cur = Screens.current
    val curS = list.firstOrNull { it.id == cur } ?: list[0]
    val anims = listOf(R.string.anim_fade, R.string.anim_slide, R.string.anim_zoom, R.string.anim_none)
    when (step) {
        "rename" -> TextDialog(stringResource(R.string.scr_name), curS.name, "", { v -> Screens.rename(cur, v); step = "main" }, { step = "main" })
        "new" -> {
            val opts = buildList {
                add(Opt(stringResource(R.string.scr_empty)) { Screens.add(ctx, "", HLayout(HomeStore.layout.top, emptyList(), HBg("gradient"))); step = "main" })
                add(Opt(stringResource(R.string.scr_copy)) { Screens.copyCurrent(ctx, ""); step = "main" })
                ScreenPresets.NAMES.forEachIndexed { i, n ->
                    val name = stringResource(n)
                    add(Opt(stringResource(R.string.scr_preset, name)) { Screens.add(ctx, name, ScreenPresets.make(ctx, i, apps)); step = "main" })
                }
            }
            ListDialog(stringResource(R.string.scr_new), opts, { step = "main" })
        }
        else -> {
            var sure by remember(cur) { mutableStateOf(false) }
            val opts = buildList {
                if (list.size > 1) list.forEachIndexed { i, s -> add(Opt(Screens.title(ctx, s, i), if (s.id == cur) "✓" else "") { Screens.switch(s.id) }) }
                add(Opt(stringResource(R.string.scr_new)) { step = "new" })
                if (list.size > 1) {
                    add(Opt(stringResource(R.string.scr_name), Screens.title(ctx, curS, Screens.index())) { step = "rename" })
                    add(Opt(stringResource(R.string.scr_anim), stringResource(anims[curS.anim.coerceIn(0, 3)]), onClick = { Screens.setAnim(cur, (curS.anim + 1) % Screens.ANIMS) }))
                    add(Opt(stringResource(R.string.scr_left)) { Screens.move(cur, -1) })
                    add(Opt(stringResource(R.string.scr_right)) { Screens.move(cur, 1) })
                    if (cur.isNotEmpty()) add(Opt(stringResource(if (sure) R.string.scr_delete_sure else R.string.scr_delete), danger = true) { if (sure) Screens.remove(ctx, cur) else sure = true })
                }
            }
            ListDialog(stringResource(R.string.scr_title), opts, onClose, stringResource(R.string.scr_hint))
        }
    }
}

/** Окно «Шаблоны вида» строки. */
@Composable
internal fun RowTemplatesDialog(rowId: String, onClose: () -> Unit) {
    val row = HomeStore.row(rowId)
    if (row == null) { onClose(); return }
    var rev by remember { mutableIntStateOf(0) }
    var naming by remember { mutableStateOf(false) }
    if (naming) {
        TextDialog(stringResource(R.string.tpl_name), row.title, "", { v -> if (v.isNotBlank()) RowLook.addTemplate(v.trim(), row); naming = false; rev++ }, { naming = false })
        return
    }
    val list = remember(rev) { RowLook.templates() }
    val opts = buildList {
        add(Opt(stringResource(R.string.tpl_save)) { naming = true })
        list.forEach { (n, look) ->
            add(Opt(n, onRemove = { RowLook.removeTemplate(n); rev++ }) { HomeStore.updateRow(rowId) { RowLook.apply(it, look) }; onClose() })
        }
    }
    ListDialog(stringResource(R.string.tpl_title), opts, onClose)
}

/** Окно «Оформление без приложений»: сохранить в файл или взять из файла. */
@Composable
internal fun LookShareDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    var pick by remember { mutableStateOf(false) }
    fun toast(s: String) = android.widget.Toast.makeText(ctx, s, android.widget.Toast.LENGTH_LONG).show()
    fun use(text: String?) { toast(ctx.getString(if (text != null && LookFile.apply(ctx, text)) R.string.look_applied else R.string.look_bad)); onClose() }
    val system = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) use(runCatching { ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() } }.getOrNull())
    }
    if (pick) {
        val files by androidx.compose.runtime.produceState(emptyList<File>()) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Storage.grant(ctx); LookFile.found(ctx) } }
        val opts = files.map { f -> Opt(f.name) { use(runCatching { f.readText() }.getOrNull()) } } +
            Opt(stringResource(R.string.imgp_system)) { runCatching { system.launch("*/*") }.onFailure { toast(ctx.getString(R.string.icon_no_picker)) } }
        ListDialog(stringResource(R.string.look_load), opts, { pick = false })
        return
    }
    ListDialog(
        stringResource(R.string.look_share),
        listOf(
            Opt(stringResource(R.string.look_save)) { val w = LookFile.save(ctx); toast(if (w != null) ctx.getString(R.string.wall_saved_to, w) else ctx.getString(R.string.failed)); onClose() },
            Opt(stringResource(R.string.look_load)) { pick = true },
        ),
        onClose, stringResource(R.string.look_share_hint),
    )
}

/** Новая папка на «Доме»: отметить программы, затем название. */
@Composable
internal fun NewHomeFolderDialog(apps: List<Entry>, onDone: (String) -> Unit, onClose: () -> Unit) {
    var sel by remember { mutableStateOf<List<String>>(emptyList()) }
    var naming by remember { mutableStateOf(false) }
    if (naming) {
        TextDialog(stringResource(R.string.folder_name), "", "", { v ->
            val ctxName = v.trim()
            onDone(Cfg.createFolder(ctxName.ifBlank { "…" }, sel, null))
        }, { naming = false })
        return
    }
    val sorted = remember(apps) { apps.filter { !it.isFolder && (Cfg.showHidden || !Cfg.isHidden(it.pkg)) }.sortedBy { it.label.lowercase() } }
    val opts = buildList {
        add(Opt(stringResource(R.string.folder_make, sel.size)) { if (sel.isNotEmpty()) naming = true })
        sorted.forEach { e ->
            add(Opt(e.label, if (e.pkg in sel) "✓" else "", icon = e.bmp) { sel = if (e.pkg in sel) sel - e.pkg else sel + e.pkg })
        }
    }
    ListDialog(stringResource(R.string.folder_pick_apps), opts, onClose)
}
