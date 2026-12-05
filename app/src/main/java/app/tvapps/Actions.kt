package app.tvapps

import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager

/** Действия над чужим приложением через ADB на этом же устройстве (как в ADB-phon). */
object Actions {
    fun ok(out: String) = !(out.contains("Exception", true) || out.contains("Failure", true) || out.contains("Error", true) || out.contains("denied", true))

    suspend fun forceStop(pkg: String): Boolean = ok(Adb.shell("am force-stop $pkg"))

    private val PKG_NAME = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")

    /**
     * Кэш. 04.12.2026 (25.0, код 86): `pm clear --cache-only` на Android 14 и старше не знает ключ `--cache-only` и молча стирает ВСЕ данные
     * приложения, но пишет «Success» (проверено на эмуляторах Android 10 и 11: пропали файлы и настройки). Поэтому системная команда
     * только на Android 15 и новее (там проверено: кэш пуст, файлы целы); ниже стираем только каталоги кэша: внутренний (нужен root)
     * и внешний в Android/data. Никаких `pm clear` без ключа нет нигде.
     */
    suspend fun clearCache(pkg: String): Boolean {
        if (!PKG_NAME.matches(pkg)) return false
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            // 19.2: на Samsung SM-A146P (Android 15) `pm clear --cache-only` зависает по ADB; под `timeout 10` не висим, без `timeout` (если его нет) пробуем обычно
            var out = Adb.shell("timeout 10 pm clear --cache-only $pkg")
            if (!out.contains("Success", true) && (out.contains("not found", true) || out.contains("inaccessible", true) || out.contains("unknown", true))) out = Adb.shell("pm clear --cache-only $pkg")
            if (out.contains("Success", true)) return true
        }
        val out = Adb.shell(
            "rm -rf /data/data/$pkg/cache/* /data/data/$pkg/cache/.[!.]* /data/data/$pkg/code_cache/* /data/user/0/$pkg/cache/* /data/user/0/$pkg/code_cache/* 2>/dev/null; " +
                "rm -rf /sdcard/Android/data/$pkg/cache/* /sdcard/Android/data/$pkg/cache/.[!.]* 2>/dev/null; echo END"
        )
        return out.contains("END")
    }

    suspend fun clearData(pkg: String): Boolean = Adb.shell("pm clear $pkg").contains("Success", true)

    // ---------- разрешения ----------

    suspend fun runtimePerms(pkg: String): List<Pair<String, Boolean>> {
        val out = Adb.shell("dumpsys package $pkg")
        val list = mutableListOf<Pair<String, Boolean>>()
        var inRuntime = false
        for (line in out.lines()) {
            val t = line.trim()
            if (t.startsWith("runtime permissions:")) { inRuntime = true; continue }
            if (!inRuntime) continue
            val m = Regex("^([\\w.]+): granted=(true|false)").find(t)
            if (m != null) list.add(m.groupValues[1] to (m.groupValues[2] == "true")) else if (list.isNotEmpty() || t.isNotEmpty()) break
        }
        return list.distinctBy { it.first }
    }

    suspend fun setPerm(pkg: String, perm: String, grant: Boolean): Boolean =
        ok(Adb.shell("pm ${if (grant) "grant" else "revoke"} $pkg $perm"))

    // ---------- спецвозможности ----------

    /** Специальный доступ через appops: код, название в системе. */
    val appOps = listOf(
        "overlay" to "SYSTEM_ALERT_WINDOW",
        "settings" to "WRITE_SETTINGS",
        "usage" to "GET_USAGE_STATS",
        "files" to "MANAGE_EXTERNAL_STORAGE",
        "install" to "REQUEST_INSTALL_PACKAGES",
        "restricted" to "ACCESS_RESTRICTED_SETTINGS",
    )

    suspend fun opAllowed(pkg: String, op: String): Boolean =
        Adb.shell("appops get $pkg $op").lowercase().contains(": allow")

    suspend fun setOp(pkg: String, op: String, on: Boolean): Boolean =
        ok(Adb.shell("appops set $pkg $op ${if (on) "allow" else "default"}"))

    fun serviceOf(ctx: Context, pkg: String, action: String): String? = runCatching {
        ctx.packageManager.queryIntentServices(android.content.Intent(action).setPackage(pkg), 0)
            .firstOrNull()?.serviceInfo?.let { android.content.ComponentName(it.packageName, it.name).flattenToString() }
    }.getOrNull()

    suspend fun accessibilityOn(comp: String): Boolean {
        val short = comp.replace(Regex("^([^/]+)/\\1"), "$1/")
        val cur = Adb.shell("settings get secure enabled_accessibility_services")
        return cur.split(":").any { it == comp || it == short }
    }

    suspend fun setAccessibility(comp: String, on: Boolean): Boolean {
        val cur = Adb.shell("settings get secure enabled_accessibility_services").trim().let { if (it == "null") "" else it }
        val items = cur.split(":").filter { it.isNotBlank() && it != comp }.toMutableList()
        if (on) items.add(comp)
        val value = if (items.isEmpty()) "null" else items.joinToString(":")
        val out = Adb.shell("settings put secure enabled_accessibility_services \"$value\"; settings put secure accessibility_enabled ${if (items.isEmpty()) 0 else 1}; echo OK")
        return out.contains("OK") && ok(out)
    }

    suspend fun notifOn(comp: String): Boolean =
        Adb.shell("settings get secure enabled_notification_listeners").split(":").any { it == comp }

    suspend fun setNotif(comp: String, on: Boolean): Boolean =
        ok(Adb.shell("cmd notification ${if (on) "allow_listener" else "disallow_listener"} $comp; echo OK"))

    // ---------- батарея ----------

    enum class Battery { UNRESTRICTED, OPTIMIZED, RESTRICTED }

    suspend fun batteryState(ctx: Context, pkg: String): Battery {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (runCatching { pm.isIgnoringBatteryOptimizations(pkg) }.getOrDefault(false)) return Battery.UNRESTRICTED
        val bg = Adb.shell("appops get $pkg RUN_ANY_IN_BACKGROUND").lowercase()
        return if (bg.contains(": ignore") || bg.contains(": deny")) Battery.RESTRICTED else Battery.OPTIMIZED
    }

    suspend fun setBattery(pkg: String, mode: Battery): Boolean {
        val cmd = when (mode) {
            Battery.UNRESTRICTED -> "appops set $pkg RUN_ANY_IN_BACKGROUND allow; appops set $pkg RUN_IN_BACKGROUND allow; dumpsys deviceidle whitelist +$pkg; echo OK"
            Battery.OPTIMIZED -> "appops set $pkg RUN_ANY_IN_BACKGROUND default; appops set $pkg RUN_IN_BACKGROUND default; dumpsys deviceidle whitelist -$pkg; echo OK"
            Battery.RESTRICTED -> "dumpsys deviceidle whitelist -$pkg; appops set $pkg RUN_ANY_IN_BACKGROUND ignore; appops set $pkg RUN_IN_BACKGROUND ignore; echo OK"
        }
        val out = Adb.shell(cmd)
        return out.contains("OK") && !out.contains("Exception")
    }

    @Suppress("unused")
    fun hasPackage(ctx: Context, pkg: String) = runCatching { ctx.packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false)
}
