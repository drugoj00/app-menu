package app.tvapps

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Резервная копия: все настройки меню и экрана «Дом» (вид, сортировка, свой порядок значков, скрытые, набор значков, счётчики запусков,
 * строки, виджеты и верхняя полоска «Дома») и свои картинки значков и баннеров в одном ZIP-файле. Ключ ADB в копию не входит: на новом устройстве нужно подключиться заново.
 */
object Backup {
    private const val SETTINGS = "settings.json"

    /** Файл автоматической копии в папке программы; обновляется при каждом выходе из программы. */
    /** Имя файла копии: AppMenu_дата (для ручного сохранения), AppMenu_авто (одна автоматическая копия, перезаписывается). */
    fun fileName(ctx: Context): String = stampedName()

    /** 25.0: имя копии с датой и временем, AppMenu-backup-ГГГГММДД-ЧЧММСС.zip: копии одного дня не перезаписывают друг друга. */
    const val NAME_PREFIX = "AppMenu-backup-"
    private const val KEEP_STAMPED = 30
    fun stampedName(): String = NAME_PREFIX + java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date()) + ".zip"

    /**
     * 25.0: копия с датой и временем в имени в папку программы и в «Загрузки». Возвращает файл в папке программы (null: не вышло)
     * и признак, что копия легла и в «Загрузки». В папке программы хранятся последние 30 таких копий.
     */
    fun saveStamped(ctx: Context): Pair<File?, Boolean> {
        val name = stampedName()
        var inApp: File? = null
        runCatching {
            val dir = ctx.getExternalFilesDir("backup") ?: return@runCatching
            dir.mkdirs()
            val f = File(dir, name)
            f.outputStream().use { write(ctx, it) }
            inApp = f
            dir.listFiles { x -> x.name.startsWith(NAME_PREFIX) && x.name.endsWith(".zip") }?.sortedByDescending { it.name }?.drop(KEEP_STAMPED)?.forEach { it.delete() }
        }
        val src = inApp ?: return null to false
        val inDownloads = runCatching { copyToDownloads(ctx, src, name) }.getOrDefault(false)
        return src to inDownloads
    }

    private fun copyToDownloads(ctx: Context, src: File, name: String): Boolean {
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            val cv = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/zip")
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = ctx.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: return false
            val out = ctx.contentResolver.openOutputStream(uri) ?: return false
            out.use { o -> src.inputStream().use { it.copyTo(o) } }
            return true
        }
        val d = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
        d.mkdirs()
        if (!d.canWrite()) return false
        src.copyTo(File(d, name), true)
        return true
    }

    fun autoFile(ctx: Context): File? = ctx.getExternalFilesDir("backup")?.let { dir ->
        val f = File(dir, "AppMenu_auto.zip")
        // копия прежних версий называлась tvapps-backup.zip: переименовываем, чтобы «восстановить отсюда» её находило
        val old = File(dir, "tvapps-backup.zip")
        if (!f.exists() && old.exists()) runCatching { old.renameTo(f) }
        f
    }

    /** Служебные счётчики и временные отметки: меняются сами, в синхронизации и поиске изменений не участвуют. */
    private val volatile = Regex("^(n_|t_|mm_|stamp_|try_|credit_|upd_|self_upd|restore_pending|starts$|tripped|bails|ip_|home_pause_at|auto_last_boot|compile_|force_after|auto_log|home_known_pkgs|home_seeded|dream_orig|wall_res|accu_loc_|sig$|granted$)")

    /** Настройки, которые зависят от самого устройства (масштаб экрана, root, аппаратный режим, кнопки пульта): между устройствами не синхронизируются. */
    private val deviceKeys = Regex("^(ui_mul|text_mul|lite$|use_root|native_home|home_alias_was|home_hard_|voice_key|voice_engine|inst_saved|dock_key|ag_device|boot_warm|saver_root_sensor|auto_mode_|auto_on|auto_list|auto_install|auto_upd|qa_bind)")

    /** Ключ входит в синхронизацию и учитывается при поиске изменений: не счётчик, не секрет и не настройка самого устройства. */
    fun syncKey(k: String): Boolean = !volatile.containsMatchIn(k) && !deviceKeys.containsMatchIn(k) && k != "github_token" && k != "gh_token" && !k.startsWith("apikey_")

    /** [forRemote]: копия уходит в сетевое или внешнее место (без секретов, токен GitHub не пишется); [sync]: общий файл синхронизации (ещё и без настроек самого устройства). */
    fun write(ctx: Context, out: OutputStream, forRemote: Boolean = false, sync: Boolean = false) {
        val prefs = ctx.getSharedPreferences("tvapps", Context.MODE_PRIVATE)
        val json = JSONObject()
        prefs.all.forEach { (k, v) ->
            if (sync && !syncKey(k)) return@forEach
            if (forRemote && (k == "github_token" || k == "gh_token" || k.startsWith("apikey_"))) return@forEach
            val e = JSONObject()
            when (v) {
                is Boolean -> e.put("t", "b").put("v", v)
                is Int -> e.put("t", "i").put("v", v)
                is Long -> e.put("t", "l").put("v", v)
                is Float -> e.put("t", "f").put("v", v.toDouble())
                is String -> e.put("t", "s").put("v", v)
                is Set<*> -> e.put("t", "S").put("v", JSONArray(v.map { it.toString() }))
                else -> return@forEach
            }
            json.put(k, e)
        }
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry(SETTINGS))
            z.write(JSONObject().put("app", "TVApps").put("format", 1).put("time", System.currentTimeMillis()).put("device", android.os.Build.MODEL.orEmpty()).put("prefs", json).toString(2).toByteArray())
            z.closeEntry()
            File(ctx.filesDir, "icons").listFiles()?.filter { it.name.endsWith(".png") }?.forEach { f ->
                z.putNextEntry(ZipEntry("icons/" + f.name))
                f.inputStream().use { it.copyTo(z) }
                z.closeEntry()
            }
        }
    }

    fun autoSave(ctx: Context) {
        runCatching {
            val f = autoFile(ctx) ?: return
            f.parentFile?.mkdirs()
            f.outputStream().use { write(ctx, it) }
            // суточные копии: после сброса настроек «последняя» копия уже новая, а копия за прошлые дни остаётся (хранятся 7 последних)
            val day = File(f.parentFile, DAY_PREFIX + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) + ".zip")
            f.copyTo(day, overwrite = true)
            f.parentFile?.listFiles { x -> x.name.startsWith(DAY_PREFIX) && x.name.endsWith(".zip") }?.sortedByDescending { it.name }?.drop(7)?.forEach { it.delete() }
        }
    }

    private const val DAY_PREFIX = "AppMenu_auto_"
    private const val BEFORE = "AppMenu_before_restore.zip"

    /** Копия настроек перед восстановлением: чтобы восстановление можно было отменить. */
    private fun saveBeforeRestore(ctx: Context) {
        runCatching {
            val dir = ctx.getExternalFilesDir("backup") ?: return
            dir.mkdirs()
            File(dir, BEFORE).outputStream().use { write(ctx, it) }
        }
    }

    /** Файл копии: пригодным считается ZIP с settings.json внутри. */
    private fun isCopy(f: File): Boolean = runCatching {
        f.isFile && f.length() in 100..300_000_000L && java.util.zip.ZipFile(f).use { it.getEntry(SETTINGS) != null }
    }.getOrDefault(false)

    /**
     * Копии, которые можно восстановить. onlyApp: только папка программы (автокопии и копия перед восстановлением);
     * иначе ещё память устройства и накопители (корень, Download, Documents, Backup, AppMenuBackups), где лежат копии, сохранённые вручную.
     * Новые файлы идут первыми.
     */
    fun findCopies(ctx: Context, onlyApp: Boolean): List<File> {
        val out = LinkedHashMap<String, File>()
        // 25.0: копия, лежащая и в папке программы, и в «Загрузках» (одно имя и размер), показывается один раз
        val seen = HashSet<String>()
        fun scan(d: File?, deep: Int) {
            val items = d?.listFiles() ?: return
            for (f in items) {
                if (out.size >= 60) return
                if (f.isFile && f.name.endsWith(".zip", ignoreCase = true)) {
                    val n = f.name.lowercase()
                    if (!onlyApp && !(n.contains("tvapps") || n.contains("appmenu") || n.contains("menu") || n.contains("backup") || n.contains("копи"))) continue
                    if (f.name.startsWith(NAME_PREFIX) && !seen.add(f.name + "|" + f.length())) continue
                    if (isCopy(f)) out[f.absolutePath] = f
                } else if (f.isDirectory && deep > 0 && !f.name.startsWith(".")) scan(f, deep - 1)
            }
        }
        scan(ctx.getExternalFilesDir("backup"), 0)
        if (!onlyApp) {
            val roots = ArrayList<File>()
            roots.add(android.os.Environment.getExternalStorageDirectory())
            File("/storage").listFiles()?.filter { it.isDirectory && it.name != "self" && it.name != "emulated" && it.canRead() }?.forEach { roots.add(it) }
            for (r in roots) {
                scan(r, 0)
                for (n in listOf("Download", "Documents", "Backup", "Backups", "AppMenuBackups", "AppMenu", "Резервные копии", "Копии")) scan(File(r, n), 1)
            }
        }
        return out.values.sortedByDescending { it.lastModified() }
    }

    /** Причина последней неудачи восстановления: "" (нет), "open", "notcopy", "broken", "other". */
    @Volatile var lastFail: String = ""

    /** Восстановление: настройки заменяются на сохранённые, свои значки добавляются. Возвращает true при успехе. */
    fun restore(ctx: Context, input: InputStream, keepLocal: Boolean = false): Boolean = runCatching {
        lastFail = ""
        var settings: JSONObject? = null
        val icons = HashMap<String, ByteArray>()
        ZipInputStream(input).use { z ->
            var e = z.nextEntry
            while (e != null) {
                val bytes = z.readBytes()
                when {
                    e.name == SETTINGS -> settings = JSONObject(String(bytes))
                    e.name.startsWith("icons/") && e.name.endsWith(".png") -> icons[e.name.substringAfter("icons/")] = bytes
                }
                z.closeEntry()
                e = z.nextEntry
            }
        }
        val prefsJson = settings?.optJSONObject("prefs")
        if (prefsJson == null) { lastFail = "notcopy"; return false }
        saveBeforeRestore(ctx)
        val sp0 = ctx.getSharedPreferences("tvapps", Context.MODE_PRIVATE)
        // синхронизация: настройки самого устройства, счётчики и секреты остаются своими
        val keep = if (keepLocal) sp0.all.filter { !syncKey(it.key) } else emptyMap()
        val ed = sp0.edit().clear()
        prefsJson.keys().forEach { k ->
            // синхронизация не переносит настройки самого устройства, счётчики и секреты, даже если они попали в файл
            if (keepLocal && !syncKey(k)) return@forEach
            val e = prefsJson.getJSONObject(k)
            when (e.getString("t")) {
                "b" -> ed.putBoolean(k, e.getBoolean("v"))
                "i" -> ed.putInt(k, e.getInt("v"))
                "l" -> ed.putLong(k, e.getLong("v"))
                "f" -> ed.putFloat(k, e.getDouble("v").toFloat())
                "s" -> ed.putString(k, e.getString("v"))
                "S" -> ed.putStringSet(k, e.getJSONArray("v").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() })
            }
        }
        keep.forEach { (k, v) ->
            when (v) {
                is Boolean -> ed.putBoolean(k, v)
                is Int -> ed.putInt(k, v)
                is Long -> ed.putLong(k, v)
                is Float -> ed.putFloat(k, v)
                is String -> ed.putString(k, v)
                is Set<*> -> ed.putStringSet(k, v.map { it.toString() }.toSet())
            }
        }
        ed.apply()
        val dir = File(ctx.filesDir, "icons").apply { mkdirs() }
        icons.forEach { (name, data) -> File(dir, name.replace("/", "_")).writeBytes(data) }
        Cfg.reload()
        HomeStore.init(ctx)
        HomeStore.reload()
        // фон и баннеры из копии сразу видны на экране (раньше картинка появлялась только после перезапуска программы)
        HomeStore.bumpImg()
        Cfg.bumpIcons()
        rebindWidgets(ctx)
        SelfUpd.clearStale()
        true
    }.getOrElse {
        lastFail = if (it is java.util.zip.ZipException || it is org.json.JSONException || it is java.io.EOFException) "broken" else "other"
        android.util.Log.w("TVApps", "восстановление: " + it.javaClass.simpleName + ": " + it.message)
        false
    }

    /**
     * Номера Android-виджетов (ref) привязаны к устройству: на другой приставке их нет, и виджет показывал «Нажми, чтобы добавить снова».
     * После восстановления привязываем каждый виджет заново по его поставщику (prov) и подставляем новый номер.
     * Если системного разрешения на привязку нет, виджет остаётся прежним (его добавляют вручную, как раньше).
     */
    private fun rebindWidgets(ctx: Context) {
        runCatching {
            val mgr = android.appwidget.AppWidgetManager.getInstance(ctx)
            val host = AppWidgets.host(ctx)
            val layout = HomeStore.layout
            var changed = false
            // без системного разрешения привязку разрешает ADB или root: «appwidget grantbind» (Android 9 и старше) и appops BIND_APPWIDGET (новее)
            // уже привязанный к этому же поставщику номер оставляем как есть: у виджета сохраняется его собственная настройка (Beautiful Widgets и др.)
            fun stillBound(w: HWidget, cn: android.content.ComponentName): Boolean {
                val id = w.ref.toIntOrNull() ?: return false
                return runCatching { mgr.getAppWidgetInfo(id)?.provider == cn }.getOrDefault(false)
            }
            fun needsRebind(w: HWidget): Boolean {
                val cn = if (w.type == "appwidget" && w.prov.isNotBlank()) android.content.ComponentName.unflattenFromString(w.prov) else null
                return cn != null && !stillBound(w, cn)
            }
            if (layout.rows.any { r -> r.slots.any { needsRebind(it) } } && Adb.isConnected) {
                val pkg = ctx.packageName
                runCatching { kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeout(8_000) { Adb.shell("appwidget grantbind --package $pkg --user 0 >/dev/null 2>&1; appops set $pkg BIND_APPWIDGET allow >/dev/null 2>&1", 7_000) } } }
            }
            val rows = layout.rows.map { row ->
                if (row.slots.none { it.type == "appwidget" && it.prov.isNotBlank() }) row
                else row.copy(slots = row.slots.map { w ->
                    val cn = if (w.type == "appwidget" && w.prov.isNotBlank()) android.content.ComponentName.unflattenFromString(w.prov) else null
                    if (cn == null || stillBound(w, cn)) w
                    else {
                        val id = host.allocateAppWidgetId()
                        val ok = runCatching { mgr.bindAppWidgetIdIfAllowed(id, cn) }.getOrDefault(false)
                        if (ok) { changed = true; w.copy(ref = id.toString()) } else { runCatching { host.deleteAppWidgetId(id) }; w }
                    }
                })
            }
            if (changed) HomeStore.set(layout.copy(rows = rows))
        }
    }
}
