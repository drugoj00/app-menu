package app.tvapps

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * 30.0: плагины-поставщики обоев. Плагин - любое приложение с экспортированным ContentProvider, у которого в манифесте есть
 * <intent-filter><action android:name="app.tvapps.action.WALLPAPER_PLUGIN"/></intent-filter>.
 * Меню делает запрос content://<authority>/wallpapers?orientation=land|port&category=nature|space|city|abstract&today=0|1
 * и читает из ответа строки со столбцами: url (https или content://, обязательный), title, author, license, page (необязательные).
 * Для «картинки дня» (today=1) берётся первая строка, иначе случайная. Подробное описание: ТОДО/ПЛАГИНЫ_ОБОИ.md.
 * 31.0: необязательный столбец video (content://<authority>/..., короткий зацикленный ролик, как у плагина «Конструктора» для Projectivy):
 * в режиме «Видео» меню берёт ролик из него. Ролик может готовиться плагином несколько десятков секунд, поэтому меню повторяет запрос до двух минут.
 */
object WallPlugins {
    const val ACTION = "app.tvapps.action.WALLPAPER_PLUGIN"

    class Plugin(val pkg: String, val authority: String, val label: String)

    fun list(c: Context): List<Plugin> {
        val pm = c.packageManager
        val infos = runCatching { pm.queryIntentContentProviders(Intent(ACTION), 0) }.getOrDefault(emptyList())
        return infos.mapNotNull { ri ->
            val p = ri.providerInfo ?: return@mapNotNull null
            if (!p.exported || p.authority.isNullOrBlank()) return@mapNotNull null
            Plugin(p.packageName, p.authority.substringBefore(';'), runCatching { p.applicationInfo.loadLabel(pm).toString() }.getOrDefault(p.packageName))
        }.sortedBy { it.label.lowercase() }
    }

    fun chosen(c: Context): String = WallNet.str(c, "plugin_pkg")
    fun choose(c: Context, pkg: String) { WallNet.put(c, "plugin_pkg", pkg) }

    /** Картинки выбранного плагина. Бросает WallErr("none"), если плагин не выбран, удалён или ничего не вернул. */
    fun pics(c: Context, cat: String, today: Boolean, portrait: Boolean): List<WallPic> {
        val all = list(c)
        val pl = all.firstOrNull { it.pkg == chosen(c) } ?: all.firstOrNull() ?: throw WallErr("none")
        val uri = Uri.parse("content://" + pl.authority + "/wallpapers").buildUpon()
            .appendQueryParameter("orientation", if (portrait) "port" else "land")
            .appendQueryParameter("category", cat).appendQueryParameter("today", if (today) "1" else "0").build()
        val out = ArrayList<WallPic>()
        val cur = try { c.contentResolver.query(uri, null, null, null, null) } catch (e: Exception) { throw WallErr("none") } ?: throw WallErr("none")
        cur.use {
            val iu = it.getColumnIndex("url")
            if (iu < 0) throw WallErr("none")
            fun col(n: String): Int = it.getColumnIndex(n)
            while (it.moveToNext() && out.size < 60) {
                val u = it.getString(iu).orEmpty()
                if (!(u.startsWith("https://") || u.startsWith("content://"))) continue
                fun s(n: String) = col(n).let { i -> if (i < 0) "" else it.getString(i).orEmpty() }
                out.add(WallPic("plugin", s("title"), s("author").ifBlank { pl.label }, s("license"), u, s("page")))
            }
        }
        return out
    }

    /** 31.0: ролик выбранного плагина (столбец video). Плагин готовит ролик в фоне: пока его нет, столбец пуст, запрос повторяется (до [waitMs]). */
    fun videos(c: Context, cat: String, portrait: Boolean, waitMs: Long = 120_000L): List<WallPic> {
        val all = list(c)
        val pl = all.firstOrNull { it.pkg == chosen(c) } ?: all.firstOrNull() ?: throw WallErr("none")
        val uri = Uri.parse("content://" + pl.authority + "/wallpapers").buildUpon()
            .appendQueryParameter("orientation", if (portrait) "port" else "land")
            .appendQueryParameter("category", cat).appendQueryParameter("today", "0").appendQueryParameter("quality", "1").build()
        val t0 = System.currentTimeMillis()
        while (true) {
            val out = ArrayList<WallPic>()
            val cur = try { c.contentResolver.query(uri, null, null, null, null) } catch (e: Exception) { throw WallErr("none") } ?: throw WallErr("none")
            cur.use {
                val iv = it.getColumnIndex("video")
                if (iv < 0) throw WallErr("novideo")           // плагин роликов не отдаёт
                fun col(n: String): Int = it.getColumnIndex(n)
                fun s(n: String) = col(n).let { i -> if (i < 0) "" else it.getString(i).orEmpty() }
                while (it.moveToNext() && out.size < 20) {
                    val v = it.getString(iv).orEmpty()
                    if (!v.startsWith("content://" + pl.authority + "/")) continue      // только свой провайдер плагина
                    out.add(WallNet.vpicOf("plugin", s("title"), s("author").ifBlank { pl.label }, s("license"), v, s("page")))
                }
            }
            if (out.isNotEmpty()) return out
            if (System.currentTimeMillis() - t0 > waitMs) throw WallErr("videowait")
            Thread.sleep(5_000L)
        }
    }
}
