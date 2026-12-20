package app.tvapps

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.runtime.mutableIntStateOf
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL

/**
 * 30.0: плагины данных для «Дома». Плагин - приложение с экспортированным ContentProvider и фильтром
 * <intent-filter><action android:name="app.tvapps.action.INFO_PLUGIN"/></intent-filter>. Меню вызывает provider.call("info", null, extras)
 * (extras: lang - "ru", "uk" или "en") и читает из ответа: title (название), text (одна строка для виджета погоды),
 * color (цвет строки, ARGB, необязательно), bar (IntArray цветов по дням, начиная с сегодня, необязательно: полоска под днями прогноза).
 * Включаются в Настройки - Системные - Плагины. Описание: ТОДО/ПЛАГИНЫ_ДАННЫЕ.md.
 *
 * Модуль «Рыбалка» из «Моей Непогоды» (app.nepogoda.fishing) подключается встроенным переходником [BiteBridge]: меню берёт прогноз
 * у Open-Meteo, передаёт его модулю и показывает клёв так же, как любой плагин.
 */
object InfoPlugins {
    const val ACTION = "app.tvapps.action.INFO_PLUGIN"
    const val BITE = "builtin:bite"

    /** Меняется при включении и выключении плагинов: виджеты перечитывают данные. */
    val rev = mutableIntStateOf(0)

    class Plugin(val id: String, val label: String, val authority: String)
    class Info(val id: String, val title: String, val text: String, val color: Int, val bar: IntArray?)

    private fun sp(c: Context) = c.applicationContext.getSharedPreferences("tvapps_plugins", Context.MODE_PRIVATE)

    fun enabled(c: Context, id: String): Boolean = sp(c).getBoolean("on_$id", id == BITE)
    fun setEnabled(c: Context, id: String, on: Boolean) { sp(c).edit().putBoolean("on_$id", on).apply(); rev.intValue++ }

    /** Все найденные плагины (в том числе встроенный переходник к «Рыбалке», если модуль стоит). */
    fun list(c: Context): List<Plugin> {
        val pm = c.packageManager
        val out = ArrayList<Plugin>()
        if (BiteBridge.installed(c)) out.add(Plugin(BITE, c.getString(R.string.pl_bite), BiteBridge.AUTH))
        val ps = runCatching { pm.queryIntentContentProviders(Intent(ACTION), 0) }.getOrDefault(emptyList())
        for (ri in ps) {
            val p = ri.providerInfo ?: continue
            if (!p.exported || p.authority.isNullOrBlank()) continue
            out.add(Plugin(p.packageName, runCatching { p.applicationInfo.loadLabel(pm).toString() }.getOrDefault(p.packageName), p.authority.substringBefore(';')))
        }
        return out
    }

    /** Данные включённых плагинов (вызывать не в главном потоке). Плагин, который не ответил, пропускается. */
    fun collect(c: Context): List<Info> {
        val lang = AppLoc.code().let { if (it == "ru" || it == "uk") it else "en" }
        val out = ArrayList<Info>()
        for (p in list(c)) {
            if (!enabled(c, p.id)) continue
            val i = runCatching {
                if (p.id == BITE) BiteBridge.info(c, lang)
                else {
                    val b = c.contentResolver.call(Uri.parse("content://" + p.authority), "info", null, Bundle().apply { putString("lang", lang) }) ?: return@runCatching null
                    val text = b.getString("text").orEmpty()
                    if (text.isBlank() && b.getIntArray("bar") == null) null
                    else Info(p.id, b.getString("title") ?: p.label, text, b.getInt("color", 0), b.getIntArray("bar"))
                }
            }.getOrNull()
            if (i != null) out.add(i)
        }
        return out
    }

    fun argb(c: Int): Int = if (c == 0) 0 else c or (0xFF shl 24)
}

/** Переходник к модулю «Рыбалка» (app.nepogoda.fishing): прогноз берёт у Open-Meteo, расчёт клёва делает модуль. */
object BiteBridge {
    const val PKG = "app.nepogoda.fishing"
    const val AUTH = "app.nepogoda.fishing.bite"
    private val URI = Uri.parse("content://$AUTH")
    private const val TTL = 20 * 60_000L

    fun installed(c: Context): Boolean = runCatching { c.packageManager.getPackageInfo(PKG, 0); true }.getOrDefault(false)

    private fun sp(c: Context) = c.applicationContext.getSharedPreferences("tvapps_weather", Context.MODE_PRIVATE)

    /** Место прогноза запоминает загрузка погоды: клёв считается для того же места. */
    fun setPlace(c: Context, lat: Double, lon: Double, name: String, forCity: String = "") {
        sp(c).edit().putFloat("bite_lat", lat.toFloat()).putFloat("bite_lon", lon.toFloat()).putString("bite_name", name).putString("bite_for", forCity).apply()
    }

    @Volatile private var cacheAt = 0L
    @Volatile private var cacheKey = ""
    @Volatile private var cached: InfoPlugins.Info? = null

    fun info(c: Context, lang: String): InfoPlugins.Info? {
        val s = sp(c)
        if (!s.contains("bite_lat")) return null
        val lat = s.getFloat("bite_lat", 0f).toDouble(); val lon = s.getFloat("bite_lon", 0f).toDouble()
        val name = s.getString("bite_name", "") ?: ""
        val key = "$lat,$lon,$lang"
        val now = System.currentTimeMillis()
        if (key == cacheKey && now - cacheAt < TTL) return cached
        val r = runCatching {
            val w = forecastJson(lat, lon, name)
            val ask = Bundle().apply { putString("weather", w); putString("lang", lang) }
            val b = c.contentResolver.call(URI, "bite", null, ask) ?: return@runCatching null
            val colors = b.getIntArray("days") ?: IntArray(0)
            val line = b.getString("line").orEmpty()
            InfoPlugins.Info(InfoPlugins.BITE, c.getString(R.string.pl_bite), line, InfoPlugins.argb(b.getInt("color", 0)), colors.map { InfoPlugins.argb(it) }.toIntArray().takeIf { it.isNotEmpty() })
        }.getOrNull()
        // при неудаче остаётся прежний ответ, но повторная попытка не раньше чем через минуту
        cacheKey = key; cacheAt = if (r != null) now else now - TTL + 60_000L
        if (r != null) cached = r
        return cached
    }

    private fun forecastJson(lat: Double, lon: Double, name: String): String {
        val u = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,wind_speed_10m_max" +
            "&hourly=temperature_2m,weather_code,wind_speed_10m,pressure_msl,cloud_cover&timezone=auto&forecast_days=7&wind_speed_unit=ms"
        val c = URL(u).openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 10000; c.readTimeout = 15000; c.setRequestProperty("User-Agent", "AppMenu")
        val f = try { JSONObject(c.inputStream.bufferedReader().use { it.readText() }) } finally { c.disconnect() }
        val d = f.getJSONObject("daily"); val h = f.getJSONObject("hourly")
        val dt = d.getJSONArray("time")
        val days = JSONArray()
        for (i in 0 until dt.length()) {
            days.put(JSONObject().put("date", dt.getString(i)).put("code", d.getJSONArray("weather_code").optInt(i))
                .put("max", Math.round(d.getJSONArray("temperature_2m_max").optDouble(i)).toInt()).put("min", Math.round(d.getJSONArray("temperature_2m_min").optDouble(i)).toInt())
                .put("sunrise", d.getJSONArray("sunrise").optString(i).takeLast(5)).put("sunset", d.getJSONArray("sunset").optString(i).takeLast(5))
                .put("wind", Math.round(d.getJSONArray("wind_speed_10m_max").optDouble(i, 2.0)).toInt().coerceAtLeast(2)))
        }
        val tt = h.getJSONArray("time")
        val hours = JSONArray()
        for (i in 0 until tt.length()) {
            val t = tt.getString(i)
            hours.put(JSONObject().put("date", t.substring(0, 10)).put("label", t.substring(11, 13)).put("code", h.getJSONArray("weather_code").optInt(i))
                .put("temp", Math.round(h.getJSONArray("temperature_2m").optDouble(i)).toInt()).put("wind", Math.round(h.getJSONArray("wind_speed_10m").optDouble(i)).toInt())
                .put("press", Math.round(h.getJSONArray("pressure_msl").optDouble(i, -1.0)).toInt()).put("cloud", h.getJSONArray("cloud_cover").optInt(i, -1)))
        }
        return JSONObject().put("city", name).put("offset", f.optInt("utc_offset_seconds") * 1000).put("days", days).put("hours", hours).toString()
    }
}
