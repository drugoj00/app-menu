package app.tvapps

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Кэш списка приложений и их значков на диске: при запуске список показывается сразу из кэша,
 * а настоящая загрузка идёт в фоне и потом обновляет его. Кэш готовится и при включении устройства.
 * Файлы значков называются по правилам IconCacheRules (пакет, время обновления, версия отрисовки, версия программы), поэтому устаревший
 * или чёрный значок не живёт в кэше вечно.
 */
object AppCache {
    private fun listFile(ctx: Context) = File(ctx.filesDir, "apps_cache.json")
    // 29.12.2026: значки лежали в cacheDir, а система сама стирает кэш, когда на приставке мало места: список из кэша читался пустым
    // (все записи без файла значка отбрасывались) и «Дом» рисовал пустые плитки (жалоба с 4PDA). Теперь это обычные файлы программы.
    private fun iconDir(ctx: Context) = File(ctx.filesDir, "icons_cache")

    /** Значки из прежнего места (cacheDir) переносятся один раз, чтобы после обновления программы «Дом» не начинался с пустых плиток. */
    private fun moveFromCache(ctx: Context) {
        val old = File(ctx.cacheDir, "icons_cache")
        if (!old.isDirectory) return
        val dir = iconDir(ctx)
        if (!dir.exists() && old.renameTo(dir)) return
        old.deleteRecursively()
    }

    /** Один раз при первом запуске версии с новым кэшем значков: прежний кэш (имена <пакет>.png, в том числе чёрные значки) удаляется целиком. */
    private fun migrate(ctx: Context) {
        moveFromCache(ctx)
        val sp = ctx.getSharedPreferences("tvapps", Context.MODE_PRIVATE)
        if (sp.getBoolean("icons_migrated_v3", false)) return
        iconDir(ctx).deleteRecursively()
        listFile(ctx).delete()
        sp.edit().putBoolean("icons_migrated_v3", true).apply()
    }

    private fun fileName(e: Entry) = IconCacheRules.name(e.pkg, e.updated, IconCacheRules.ICON_PIPELINE_VERSION, BuildConfig.VERSION_CODE)

    /** Время обновления у записи, поднятой из кэша от прежней версии приложения или программы: загрузка списка такую запись перерисует. */
    private const val OLD = -1L
    private val firstLock = Any()
    private val saveLock = Any()

    /** Первый список после запуска процесса: читается с диска один раз, кто бы ни спросил первым (окно «Дома» начинает чтение ещё до первого кадра). */
    fun first(ctx: Context): List<Entry> = synchronized(firstLock) {
        if (AppsMem.list.isEmpty()) {
            val t0 = android.os.SystemClock.elapsedRealtime()
            val cached = load(ctx)
            android.util.Log.i("TVApps", "перф: список из кэша (${cached.size}, прежних значков ${cached.count { it.updated == OLD }}) ${android.os.SystemClock.elapsedRealtime() - t0} мс")
            if (AppsMem.list.isEmpty()) AppsMem.list = cached
        }
        AppsMem.list
    }

    /** Запись кэша в отдельном потоке: показ списка её не ждёт. */
    fun saveLater(ctx: Context, list: List<Entry>, force: Boolean = false) {
        val app = ctx.applicationContext
        Thread {
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) }
            save(app, list, force)
        }.start()
    }

    fun save(ctx: Context, list: List<Entry>, force: Boolean = false): Unit = synchronized(saveLock) {
        // пустой или временный список (не хватило памяти на загрузку) прежний кэш не затирает
        if (list.isEmpty() || list.any { it.updated == OLD }) return
        runCatching {
            migrate(ctx)
            val arr = JSONArray()
            val dir = iconDir(ctx).apply { mkdirs() }
            val keep = HashMap<String, String>()
            for (e in list) {
                val comp = e.launch.component ?: continue
                val name = fileName(e)
                val f = File(dir, name)
                if (force || !f.exists()) {
                    // в кэш идёт готовая картинка плитки (128 px); пустой или чёрный значок в кэш не записывается (перерисуется при следующей загрузке)
                    val b: Bitmap = e.bmp?.asAndroidBitmap() ?: runCatching { e.icon.toBitmap(128, 128) }.getOrNull() ?: continue
                    if (IconQuality.isBadBitmap(b)) continue
                    // через временный файл: процесс могут снять посреди записи
                    val part = File(dir, "$name.part")
                    part.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    if (!part.renameTo(f)) continue
                }
                keep[e.pkg] = name
                arr.put(
                    JSONObject().put("p", e.pkg).put("l", e.label).put("s", e.system).put("c", comp.className)
                        .put("t", if (e.launch.categories?.contains(Intent.CATEGORY_LEANBACK_LAUNCHER) == true) "tv" else "app")
                        .put("i", e.installed).put("u", e.updated).put("f", name),
                )
            }
            val part = File(ctx.filesDir, "apps_cache.json.part")
            part.writeText(arr.toString())
            if (!part.renameTo(listFile(ctx))) return
            // старые файлы значков (прежний формат имени, прежнее время обновления, удалённые приложения) удаляются после записи списка:
            // если процесс снимут посреди записи, прежний список не останется со ссылками на уже удалённые значки
            IconCacheRules.stale(dir.list()?.toList().orEmpty(), keep).forEach { File(dir, it).delete() }
        }
    }

    fun load(ctx: Context): List<Entry> {
        migrate(ctx)
        val f = listFile(ctx)
        if (!f.exists()) return emptyList()
        val pm = ctx.packageManager
        return runCatching {
            val arr = JSONArray(f.readText())
            val dir = iconDir(ctx)
            val out = ArrayList<Entry>()
            for (n in 0 until arr.length()) {
                val o = arr.getJSONObject(n)
                val pkg = o.getString("p")
                // удалённое приложение не показываем; обновившееся (или обновилась сама программа) показываем с прежним значком до загрузки списка
                val pmUpdated = runCatching { pm.getPackageInfo(pkg, 0).lastUpdateTime }.getOrNull() ?: continue
                val name = o.optString("f")
                val current = IconCacheRules.isCurrent(name, pkg, pmUpdated, IconCacheRules.ICON_PIPELINE_VERSION, BuildConfig.VERSION_CODE)
                val cls = o.getString("c")
                val showable = current || IconCacheRules.isShowable(name, pkg, IconCacheRules.ICON_PIPELINE_VERSION)
                val fromFile = if (showable) BitmapFactory.decodeFile(File(dir, name).path) else null
                // файла значка нет (стёрт или прежней отрисовки): программа всё равно остаётся в списке с обычным значком системы, а не пропадает
                val bitmap = fromFile ?: runCatching { pm.getActivityIcon(ComponentName(pkg, cls)).toBitmap(128, 128) }.getOrNull() ?: continue
                // пустые и чёрные значки в кэш не записываются (см. save), поэтому здесь они не проверяются заново: проверка пикселей
                // каждого значка при запуске занимала на слабой приставке заметную долю времени до первого списка
                val cat = if (o.optString("t") == "tv") Intent.CATEGORY_LEANBACK_LAUNCHER else Intent.CATEGORY_LAUNCHER
                val launch = Intent(Intent.ACTION_MAIN).addCategory(cat).setClassName(pkg, cls)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                out.add(
                    Entry(pkg, o.getString("l"), BitmapDrawable(ctx.resources, bitmap), o.getBoolean("s"), launch,
                        o.optLong("i"), if (current && fromFile != null) o.optLong("u") else OLD, bitmap.asImageBitmap()),
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    fun clearIcons(ctx: Context) {
        iconDir(ctx).deleteRecursively()
        listFile(ctx).delete()
    }
}
