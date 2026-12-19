package app.tvapps

import android.content.Context
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar

/** 28.0: фон из своей папки (картинки и ролики по очереди или вперемешку) и фон по выбранной карточке фильма. */
internal object FolderWalls {
    private val IMG = setOf("jpg", "jpeg", "png", "webp", "bmp", "gif")
    private val VID = setOf("mp4", "mkv", "webm", "mov", "3gp", "m4v", "avi", "ts", "m2ts", "mts", "flv", "mpg", "mpeg")

    /** Подпапки по времени суток: утро (6-11), день (11-17), вечер (17-23), ночь. */
    private val TIMES = listOf(setOf("morning", "утро", "ранок"), setOf("day", "день"), setOf("evening", "вечер", "вечір"), setOf("night", "ночь", "ніч"))

    /** Через сколько менять, секунды: 0 после ролика (картинка держится минуту), -1 при каждом возврате на «Дом». */
    val EVERY = listOf(0, -1, 60, 300, 900, 1800, 3600, 10800, 86400)

    fun isVideo(f: File) = f.extension.lowercase() in VID

    private fun isMedia(f: File) = f.isFile && !f.name.startsWith(".") && f.extension.lowercase().let { it in IMG || it in VID }

    fun timeSlot(hour: Int): Int = when (hour) { in 6..10 -> 0; in 11..16 -> 1; in 17..22 -> 2; else -> 3 }

    fun files(dir: String, hour: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)): List<File> {
        if (dir.isEmpty()) return emptyList()
        val d = File(dir)
        val sub = d.listFiles()?.firstOrNull { it.isDirectory && it.name.lowercase() in TIMES[timeSlot(hour)] }
        val own = sub?.listFiles()?.filter(::isMedia).orEmpty()
        return own.ifEmpty { d.listFiles()?.filter(::isMedia).orEmpty() }.sortedBy { it.name.lowercase() }
    }

    fun next(list: List<File>, cur: String?, shuffle: Boolean): File? {
        if (list.isEmpty()) return null
        if (list.size == 1) return list[0]
        val i = list.indexOfFirst { it.path == cur }
        if (!shuffle) return list[(i + 1) % list.size]
        var n = (0 until list.size - 1).random()
        if (i >= 0 && n >= i) n++
        return list[n]
    }

    /** Папки, где есть что показать, и число файлов в каждой. Папка с подпапками «утро», «день»… предлагается целиком. */
    fun folders(ctx: Context): List<Pair<File, Int>> {
        val names = TIMES.flatten().toSet()
        val out = LinkedHashMap<String, Int>()
        for (f in FilePick.list("image", ctx) + FilePick.list("video", ctx)) {
            var d = f.parentFile ?: continue
            if (d.name.lowercase() in names) d = d.parentFile ?: d
            out[d.path] = (out[d.path] ?: 0) + 1
        }
        return out.map { File(it.key) to it.value }.sortedBy { it.first.path.lowercase() }
    }
}

@Composable
internal fun FolderBg(bg: HBg, menu: Boolean) {
    val ctx = LocalContext.current
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    val key = if (menu) "menu" else "home"
    val sp = remember { ctx.getSharedPreferences("folderbg", 0) }
    var file by remember(bg.folder) { mutableStateOf<File?>(null) }
    var count by remember(bg.folder) { mutableIntStateOf(0) }
    var resumes by remember { mutableIntStateOf(0) }
    val seen = remember { intArrayOf(0) }
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumes++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    suspend fun list(): List<File> = withContext(Dispatchers.IO) { Storage.grant(ctx); FolderWalls.files(bg.folder) }.also { count = it.size }
    fun show(f: File) {
        sp.edit().putString("f_$key", f.path).putLong("t_$key", System.currentTimeMillis()).apply()
        file = f
    }
    fun advance(all: List<File>) { FolderWalls.next(all, sp.getString("f_$key", null), bg.shuffle)?.let(::show) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(bg.folder, bg.every, resumes) {
        val all = list()
        val saved = all.firstOrNull { it.path == sp.getString("f_$key", null) }
        val back = resumes > seen[0]
        seen[0] = resumes
        if (saved == null || (bg.every == -1 && back)) advance(all) else file = saved
        while (bg.every >= 0) {
            val cur = file ?: break
            val period = if (bg.every > 0) bg.every * 1000L else if (FolderWalls.isVideo(cur)) 0L else 60_000L
            val left = if (period == 0L) 60_000L else sp.getLong("t_$key", 0L) + period - System.currentTimeMillis()
            if (left > 0) delay(left.coerceAtMost(60_000L))
            val now = list()
            if (now.isEmpty()) break
            // наступило другое время суток (другая подпапка) или вышел срок
            if (now.none { it.path == cur.path } || (period > 0 && System.currentTimeMillis() >= sp.getLong("t_$key", 0L) + period)) advance(now)
        }
    }
    var shown by remember(bg.folder) { mutableStateOf<Pair<File, ImageBitmap?>?>(null) }
    LaunchedEffect(file, bg.blur) {
        val f = file ?: return@LaunchedEffect
        val bmp = if (FolderWalls.isVideo(f) || f.extension.lowercase() == "gif") null
        else withContext(Dispatchers.IO) { WallNet.decode(f.path, 1920, bg.blur)?.asImageBitmap() }
        shown = f to bmp
    }
    // пока картинка из папки читается, рисуем цвет темы: иначе на секунду проступают обои из-под окна
    val s = shown
    if (s == null) { Box(Modifier.fillMaxSize().background(LocalTh.current.bg)); return }
    Crossfade(s, animationSpec = tween(if (FolderWalls.isVideo(s.first)) 0 else 800), label = "folder") { (f, bmp) ->
        when {
            FolderWalls.isVideo(f) -> VideoBg(
                f.path, bg.fit == "stretch", 0, bg.blur, volume = bg.sound, loop = !(bg.every == 0 && count > 1), heavy = bg.heavy,
                onEnd = { scope.launch { advance(list()) } },
            )
            bmp != null -> Image(bmp, null, Modifier.fillMaxSize(), contentScale = if (bg.fit == "stretch") ContentScale.FillBounds else ContentScale.Crop)
            else -> AnimBg(f.path, bg.fit == "stretch", 0)
        }
    }
}

/** Постер карточки, на которой сейчас курсор. */
internal object CardBg {
    var poster by mutableStateOf<String?>(null)
        private set
    fun focus(url: String?, on: Boolean) { if (on) poster = url else if (poster == url) poster = null }
}

@Composable
internal fun CardBgLayer(light: Boolean) {
    val ctx = LocalContext.current
    var shown by remember { mutableStateOf<ImageBitmap?>(null) }
    val url = CardBg.poster
    LaunchedEffect(url) {
        // пауза: пока курсор бежит по строке, фон не мелькает
        delay(if (url == null) 600 else 350)
        shown = url?.let { u -> withContext(Dispatchers.IO) { Pics.load(ctx, u) }?.asImageBitmap() }
    }
    Crossfade(shown, animationSpec = tween(400), label = "card") { b ->
        if (b != null) {
            Image(b, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background((if (light) Color.White else Color.Black).copy(alpha = 0.55f)))
        }
    }
}

/** Показывает обои системы за окном «Дома» и возвращает прежний фон окна, когда их выключают. */
@Composable
internal fun SystemWallpaperWindow(on: Boolean) {
    val ctx = LocalContext.current
    DisposableEffect(on) {
        val win = (ctx as? android.app.Activity)?.window
        val old = win?.decorView?.background
        if (on && win != null) {
            win.addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
            win.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
            win.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0))
        }
        onDispose {
            if (on && win != null) {
                win.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
                win.setBackgroundDrawable(old)
            }
        }
    }
}
