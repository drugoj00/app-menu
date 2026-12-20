package app.tvapps

import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.os.Build
import android.view.Surface
import android.view.TextureView
import android.widget.ImageView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Фон экрана «Дом»: цвет, живой градиент, картинка, видео или анимация; поверх можно положить затемнение. */
@Composable
internal fun HomeBackground(bg: HBg, menu: Boolean = false, scrolled: () -> Boolean = { false }) {
    // яркость фона в полосе под значками верхней строки «Дома»: от неё зависит сила тёмного контура значков состояния (на светлой картинке он мягкий)
    val ctx0 = LocalContext.current
    if (!menu) androidx.compose.runtime.LaunchedEffect(bg.type, bg.color, bg.dim, HomeStore.imgTick) { BgLum.top = withContext(Dispatchers.IO) { BgLum.measure(ctx0, bg) } }
    if (bg.type == "none") return
    val ctx = LocalContext.current
    val light = (bg.type == "color" || bg.type == "gradient") && Color(bg.color.toInt()).let { 0.299f * it.red + 0.587f * it.green + 0.114f * it.blue } > 0.55f && bg.dim < 40
    // 28.0: прокрутили «Дом» вниз: фон размывается (Android 12+) и приглушается
    val amount = androidx.compose.animation.core.animateFloatAsState(if (bg.soft && !menu && scrolled()) 1f else 0f, label = "soft")
    Box(Modifier.fillMaxSize().onGloballyPositioned { if (!menu) { HomeBgBounds.pos = it.positionInWindow(); HomeBgBounds.size = it.size } }) {
      Box(Modifier.fillMaxSize().then(if (bg.soft && !menu && Build.VERSION.SDK_INT >= 31) Modifier.graphicsLayer {
          val a = amount.value
          renderEffect = if (a > 0.01f) androidx.compose.ui.graphics.BlurEffect(40f * a, 40f * a, androidx.compose.ui.graphics.TileMode.Clamp) else null
      } else Modifier)) {
        when (bg.type) {
            "folder" -> FolderBg(bg, menu)
            "color" -> Box(Modifier.fillMaxSize().background(Color(bg.color.toInt())))
            "gradient" -> LiveGradient(Color(bg.color.toInt()))
            "image" -> {
                // на портретном экране (телефон) берётся своя картинка, если она есть; при повороте экрана подставляется файл из памяти, без новой загрузки
                val portrait = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
                val blur = bg.blur
                val img by produceState<ImageBitmap?>(if (portrait || blur > 0) null else if (menu) BgMem.menuImage else BgMem.image, HomeStore.imgTick, portrait, blur) {
                    value = withContext(Dispatchers.IO) {
                        val f = HomeBgFiles.image(ctx, menu, portrait).takeIf { portrait && it.exists() } ?: HomeBgFiles.image(ctx, menu)
                        if (!f.exists()) null
                        else if (blur > 0) WallNet.decode(f.path, 1920, blur)?.asImageBitmap()   // размытие: дешёвое, через уменьшенное чтение
                        else runCatching { decodeBg(f.path)?.asImageBitmap() }.getOrNull()
                    }
                    if (!portrait && blur == 0) { if (menu) BgMem.menuImage = value else BgMem.image = value }
                }
                // «Сдвинуть / Масштаб»: запоминается для поверхности и ориентации
                val crop = remember(HomeStore.imgTick, menu, portrait) { WallNet.crop(ctx, if (menu) "menu" else "home", portrait) }
                // 27.11.2026: под крупными часами картинка бывает разделена на планы (TreeScene, LiveWall): тогда «Дом» рисует её сам
                val shownFile = HomeBgFiles.image(ctx, menu, portrait).takeIf { f -> portrait && f.exists() } ?: HomeBgFiles.image(ctx, menu)
                val clockScene = LiveWall.scene?.takeIf { s -> !menu && blur == 0 && s.key.startsWith(shownFile.path + "|") }
                // «3D-обои» без крупных часов: картинка делится на планы сама
                val wantWall = !menu && bg.d3 && blur == 0 && !LiveWall.clockFront
                val wall by produceState<LiveScene?>(null, wantWall, HomeStore.imgTick, portrait, DepthCut.ver) {
                    value = if (!wantWall) null else withContext(Dispatchers.IO) { if (shownFile.exists()) DepthCut.wallpaper(ctx, shownFile.path) else null }
                }
                val live = clockScene ?: wall?.takeIf { wantWall && it.key.startsWith(shownFile.path + "|") }
                if (!menu) {
                    val moving = live != null && (bg.d3 || LiveWall.clockMotion)
                    androidx.compose.runtime.SideEffect { LiveWall.motion = moving }
                }
                if (live != null) LiveBackdrop(live, bg.fit == "stretch", crop.ox, crop.oy, crop.zoom, if (bg.flyOn) bg.fly else Flyers.OFF)
                else img?.let {
                    Image(
                        it, null,
                        Modifier.fillMaxSize().graphicsLayer { scaleX = crop.zoom; scaleY = crop.zoom; transformOrigin = androidx.compose.ui.graphics.TransformOrigin((crop.ox + 1f) / 2f, (crop.oy + 1f) / 2f) },
                        contentScale = if (bg.fit == "stretch") ContentScale.FillBounds else ContentScale.Crop,
                        alignment = androidx.compose.ui.BiasAlignment(crop.ox, crop.oy),
                    )
                }
            }
            "video" -> {
                // 30.0: увеличение и сдвиг видео-фона (настройка «Обои из интернета» - Видео)
                val vc = remember(HomeStore.imgTick, menu) { WallNet.crop(ctx, (if (menu) "menu" else "home") + "_v", false) }
                androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().graphicsLayer { scaleX = vc.zoom; scaleY = vc.zoom; transformOrigin = androidx.compose.ui.graphics.TransformOrigin((vc.ox + 1f) / 2f, (vc.oy + 1f) / 2f) }) {
                    VideoBg(HomeBgFiles.media(ctx, menu).path, bg.fit == "stretch", HomeStore.imgTick, bg.blur, volume = bg.sound, heavy = bg.heavy)
                }
            }
            "anim" -> AnimBg(HomeBgFiles.media(ctx, menu).path, bg.fit == "stretch", HomeStore.imgTick)
        }
        if (bg.card && !menu) CardBgLayer(light)
      }
        if (bg.soft && !menu) Box(Modifier.fillMaxSize().graphicsLayer { alpha = amount.value }.background((if (light) Color.White else Color.Black).copy(alpha = if (Build.VERSION.SDK_INT >= 31) 0.25f else 0.5f)))
        if (bg.dim > 0) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = bg.dim.coerceAtMost(90) / 100f)))
        if (bg.type == "image" || bg.type == "video") {
            // подпись «автор · источник · лицензия» у картинки или видео из интернета (в настройках обоев её можно скрыть)
            val portrait = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
            val isVideo = bg.type == "video"
            val credit = remember(HomeStore.imgTick, menu, portrait, isVideo) { if (isVideo) WallNet.credit(ctx, (if (menu) "menu" else "home") + "_v", false) else WallNet.credit(ctx, (if (menu) "menu" else "home"), portrait) }
            if (credit.isNotEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.BottomEnd) {
                Text(
                    credit, color = Color.White.copy(alpha = 0.8f), fontSize = 10.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.padding(8.dp).background(Color.Black.copy(alpha = 0.35f), androidx.compose.foundation.shape.RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
}

/** Ближнее из того, что носит ветер: пролетает поверх всего «Дома», в том числе перед крупными часами. Нажатиям не мешает. */
@Composable
internal fun LiveFlyersOverlay(bg: HBg) {
    if (!bg.flyOn || !LiveWall.motion || LiveWall.shown <= 0) return
    Canvas(Modifier.fillMaxSize().zIndex(20f)) {
        Flyers.draw(drawContext.canvas.nativeCanvas, bg.fly, LiveWall.time, size.width, size.height, true)
    }
}

/** Разделённая картинка: без движения одним слоем, с движением дальний и ближний планы по отдельности. */
@Composable
private fun LiveBackdrop(s: LiveScene, stretch: Boolean, ox: Float, oy: Float, zoom: Float, fly: Int) {
    androidx.compose.runtime.DisposableEffect(Unit) { LiveWall.shown++; onDispose { LiveWall.shown-- } }
    val moving = LiveWall.motion
    if (moving) androidx.compose.runtime.LaunchedEffect(Unit) {
        var n = 0
        while (true) androidx.compose.runtime.withFrameMillis { if (n++ % 2 == 0) LiveWall.tick(it) }   // около 30 кадров в секунду
    }
    val verts = remember { FloatArray((LiveWall.COLS + 1) * (LiveWall.ROWS + 1) * 2) }
    val m = remember { Matrix() }
    val dst = remember { android.graphics.RectF() }
    Canvas(Modifier.fillMaxSize()) {
        val c = drawContext.canvas.nativeCanvas
        val t = LiveWall.phase
        fun lay(bitmap: android.graphics.Bitmap, depth: Int) {
            LiveWall.place(m, bitmap.width, bitmap.height, size.width, size.height, stretch, ox, oy, zoom)
            LiveWall.camera(m, depth, t, size.width, size.height)
        }
        if (!moving) {
            lay(s.scene, 0)
            c.drawBitmap(s.scene, m, LiveWall.paint)
        } else {
            lay(s.back, 0)
            c.drawBitmap(s.back, m, LiveWall.paint)
            val clouds = s.clouds
            val land = s.land
            if (clouds != null && land != null) {
                // два куска одной полосы облаков друг за другом: плывёт без шва
                val wide = s.back.width.toFloat()
                val shift = ((LiveWall.time % 60_000L) / 60_000f) * wide
                c.save()
                c.concat(m)
                c.clipRect(0f, 0f, wide, s.skyHeight.toFloat())
                for (part in 0..1) {
                    val left = shift - part * wide
                    dst.set(left, 0f, left + wide, s.skyHeight.toFloat())
                    c.drawBitmap(clouds, null, dst, LiveWall.paint)
                }
                c.restore()
                c.drawBitmap(land, m, LiveWall.paint)
            }
            LiveWall.verts(s, t, verts)
            lay(s.front, 2)
            c.save()
            c.concat(m)
            c.drawBitmapMesh(s.front, LiveWall.COLS, LiveWall.ROWS, verts, 0, null, 0, LiveWall.paint)
            c.restore()
            // то, что носит ветер; ближние перед крупными часами рисует сам виджет часов
            Flyers.draw(c, fly, LiveWall.time, size.width, size.height, false)
        }
    }
}

/**
 * Фон «Дома» на Android 8+ декодируется в память видеокарты (HARDWARE): без второй копии в обычной памяти (на 1080p это около 8 МБ).
 * Если так не вышло, обычный декодер.
 */
private fun decodeBg(path: String): android.graphics.Bitmap? {
    if (Build.VERSION.SDK_INT >= 26) {
        val o = BitmapFactory.Options().apply { inPreferredConfig = android.graphics.Bitmap.Config.HARDWARE }
        runCatching { BitmapFactory.decodeFile(path, o) }.getOrNull()?.let { return it }
    }
    return BitmapFactory.decodeFile(path)
}

/** Яркость фона «Дома» под верхней строкой (0 тёмный, 1 светлый); null - неизвестна (нет фона, видео или анимация). */
internal object BgLum {
    var top by androidx.compose.runtime.mutableStateOf<Float?>(null)

    fun measure(ctx: android.content.Context, bg: HBg): Float? = runCatching {
        val dim = 1f - bg.dim.coerceIn(0, 90) / 100f
        when (bg.type) {
            "color", "gradient" -> {
                val c = Color(bg.color.toInt())
                (0.299f * c.red + 0.587f * c.green + 0.114f * c.blue).coerceAtMost(if (bg.type == "gradient") 0.5f else 1f) * dim
            }
            "image" -> {
                val portrait = ctx.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
                val f = HomeBgFiles.image(ctx, false, portrait).takeIf { portrait && it.exists() } ?: HomeBgFiles.image(ctx, false)
                if (!f.exists()) return@runCatching null
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(f.path, o)
                if (o.outWidth <= 0) return@runCatching null
                val o2 = BitmapFactory.Options().apply { inSampleSize = maxOf(1, o.outWidth / 96) }
                val bmp = BitmapFactory.decodeFile(f.path, o2) ?: return@runCatching null
                val rows = maxOf(1, (bmp.height * 0.15f).toInt())
                var sum = 0.0
                var n = 0
                for (y in 0 until rows) for (x in 0 until bmp.width) {
                    val p = bmp.getPixel(x, y)
                    sum += (0.2126 * ((p shr 16) and 255) + 0.7152 * ((p shr 8) and 255) + 0.0722 * (p and 255)) / 255.0
                    n++
                }
                bmp.recycle()
                if (n == 0) null else (sum / n).toFloat() * dim
            }
            else -> null
        }
    }.getOrNull()
}

/** Последняя показанная картинка фона: при возврате на «Дом» не мигает. */
internal object BgMem { @Volatile var image: ImageBitmap? = null; @Volatile var menuImage: ImageBitmap? = null }

@Composable
private fun LiveGradient(base: Color) {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(base.toArgb(), hsv)
    hsv[1] = maxOf(hsv[1], 0.6f); hsv[2] = maxOf(hsv[2], 0.38f)
    val first = Color(android.graphics.Color.HSVToColor(hsv))
    val second = Color(android.graphics.Color.HSVToColor(floatArrayOf((hsv[0] + 70f) % 360f, hsv[1], (hsv[2] * 1.5f).coerceAtMost(1f))))
    val third = Color(android.graphics.Color.HSVToColor(floatArrayOf((hsv[0] + 300f) % 360f, hsv[1], hsv[2])))
    // облегчённый режим (магнитолы): градиент неподвижный. Движущийся градиент заставляет GPU слабой магнитолы перерисовывать весь экран
    // 60 раз в секунду, даже когда ничего не происходит (в журнале: «команды GPU» ~5,6 мс в среднем в покое).
    if (Lite.on) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.linearGradient(listOf(first, second, third), start = Offset(size.width * 0.5f, 0f), end = Offset(size.width * 0.5f, size.height)))
        }
        return
    }
    // 18.11.2026: свой бесконечный цикл с фиксированным масштабом вместо rememberInfiniteTransition - см. fixedInfiniteFloatAsState (Desks.kt)
    val f by fixedInfiniteFloatAsState(0f, 1f, 14000, LinearEasing)
    // свой слой: движение градиента перерисовывает только его, а не весь экран с плитками (на слабых процессорах это давало дёргание)
    Canvas(Modifier.fillMaxSize().graphicsLayer()) {
        drawRect(
            Brush.linearGradient(
                listOf(first, second, third),
                start = Offset(size.width * f, 0f), end = Offset(size.width * (1f - f), size.height),
            ),
        )
    }
}

private fun Color.toArgb(): Int = android.graphics.Color.argb((alpha * 255).toInt(), (red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt())

/** Подгоняет видео под вид: обрезка по экрану (cover) или растяжение. */
private fun fitVideo(v: TextureView, vw: Int, vh: Int, stretch: Boolean) {
    val w = v.width.toFloat(); val h = v.height.toFloat()
    if (w <= 0f || h <= 0f || vw <= 0 || vh <= 0) return
    val m = Matrix()
    if (!stretch) {
        val va = vw.toFloat() / vh; val sa = w / h
        if (va > sa) m.setScale(va / sa, 1f, w / 2f, h / 2f) else m.setScale(1f, sa / va, w / 2f, h / 2f)
    }
    v.setTransform(m)
}

/** Последний кадр и место ролика: после возврата из программы вместо пустоты виден он, а ролик идёт дальше с того же места. */
private object VideoMem { var path = ""; var frame: ImageBitmap? = null; var pos = 0 }

/**
 * Видео-фон позади интерфейса на TextureView. Сначала «HW+» (свой разбор файла и декодер чипа напрямую), не справился: системный проигрыватель,
 * не справился и он: кадр и сообщение. Пауза, когда окно уходит с экрана (другое приложение, выключенный экран), продолжение при возврате.
 * Не запускается при экономии батареи и низком заряде: вместо него кадр из ролика. blur: на Android 12+ размывается средствами системы.
 * volume: громкость, % (0 без звука); когда играет чужая музыка, молчит.
 */
@Composable
internal fun VideoBg(path: String, stretch: Boolean, version: Int, blur: Int = 0, volume: Int = 0, loop: Boolean = true, heavy: Boolean = false, onEnd: () -> Unit = {}) {
    val ctx = LocalContext.current
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    val allowed = remember(path, version) { WallNet.videoAllowed(ctx) }
    var failed by androidx.compose.runtime.remember(path, version, heavy) { androidx.compose.runtime.mutableStateOf(false) }
    // 0: «HW+», 1: системный проигрыватель
    var engine by androidx.compose.runtime.remember(path, version, heavy) { androidx.compose.runtime.mutableStateOf(0) }
    val mpRef = remember { arrayOfNulls<BgPlayer>(1) }
    val tvRef = remember { arrayOfNulls<TextureView>(1) }
    val size = remember { intArrayOf(0, 0) }
    val end by androidx.compose.runtime.rememberUpdatedState(onEnd)
    val vol by androidx.compose.runtime.rememberUpdatedState(volume)
    val music = remember { ctx.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager }
    fun level(other: Boolean) = if (other) 0f else vol / 100f
    fun keep() {
        val mp = mpRef[0] ?: return
        val tv = tvRef[0] ?: return
        if (size[0] <= 0 || size[1] <= 0) return
        val pos = mp.position
        if (pos <= 0) return
        runCatching {
            val k = (size[0] / 960).coerceAtLeast(1)
            tv.getBitmap(size[0] / k, size[1] / k)?.let { VideoMem.frame = it.asImageBitmap(); VideoMem.path = path; VideoMem.pos = pos }
        }
    }
    androidx.compose.runtime.DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            when (e) {
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> { keep(); runCatching { mpRef[0]?.pause() } }
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> mpRef[0]?.let { runCatching { it.volume(level(music.isMusicActive)); it.start() } }
                else -> {}
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { keep(); owner.lifecycle.removeObserver(obs) }
    }
    val mem = remember(path, version) { VideoMem.frame.takeIf { VideoMem.path == path } }
    val still by produceState(mem, path, version) { if (value == null) value = withContext(Dispatchers.IO) { WallNet.videoStill(path)?.asImageBitmap() } }
    // кадр лежит под роликом: пока проигрыватель стартует, на экране он, а не чернота
    still?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = if (stretch) ContentScale.FillBounds else ContentScale.Crop) }
    // есть ли чем декодировать (null: ещё выясняется, пока виден кадр)
    val decodable by produceState<Boolean?>(null, path, version, heavy) { value = heavy || withContext(Dispatchers.IO) { WallNet.videoDecodable(path) } }
    val broken = failed || decodable == false
    if (!allowed || broken) {
        androidx.compose.runtime.LaunchedEffect(path, broken) {
            if (broken) android.widget.Toast.makeText(ctx, ctx.getString(R.string.vid_err_decoder), android.widget.Toast.LENGTH_LONG).show()
            // папка со сменой «по окончании ролика»: незапустившийся не должен останавливать смену
            if (!loop) { kotlinx.coroutines.delay(15_000L); end() }
        }
        return
    }
    if (decodable == null) return
    androidx.compose.runtime.key(path, version, heavy, engine) {
        AndroidView(
            factory = { c ->
                val tv = TextureView(c)
                tv.isOpaque = false
                tvRef[0] = tv
                tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    // проигрыватель именно этого вида: при переходе на запасной старый вид не должен закрыть новый проигрыватель
                    private var own: BgPlayer? = null
                    private var surface: Surface? = null
                    private val first = engine

                    private fun next() { if (first == 0) engine = 1 else failed = true }

                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                        val events = object : BgPlayerEvents {
                            override fun size(w: Int, h: Int) { size[0] = w; size[1] = h; fitVideo(tv, w, h, stretch) }
                            override fun ended() { end() }
                            override fun failed() { next() }
                            override fun tooHeavy() { own?.pause(); failed = true }
                        }
                        runCatching {
                            val other = music.isMusicActive
                            val s = Surface(st).also { surface = it }
                            val start = if (VideoMem.path == path) VideoMem.pos else 0
                            own = if (first == 0) HwPlusPlayer(c, s, path, start, loop, level(other), heavy, events)
                            else SystemPlayer(s, path, start, loop, level(other), events)
                            mpRef[0] = own
                        }.onFailure { next() }
                    }
                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) { fitVideo(tv, size[0], size[1], stretch) }
                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        if (mpRef[0] === own) { keep(); mpRef[0] = null }
                        runCatching { own?.release() }; own = null
                        surface?.release(); surface = null
                        return true
                    }
                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                }
                tv
            },
            update = { tv ->
                mpRef[0]?.let { runCatching { it.loop(loop); it.volume(level(volume > 0 && !it.playing && music.isMusicActive)) } }
                if (size[0] > 0) fitVideo(tv, size[0], size[1], stretch)
                if (Build.VERSION.SDK_INT >= 31) tv.setRenderEffect(if (blur > 0) android.graphics.RenderEffect.createBlurEffect(blur * 0.4f + 1f, blur * 0.4f + 1f, android.graphics.Shader.TileMode.CLAMP) else null)
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
internal fun AnimBg(path: String, stretch: Boolean, version: Int) {
    val drawable by produceState<android.graphics.drawable.Drawable?>(null, path, version) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                if (Build.VERSION.SDK_INT >= 28) android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(java.io.File(path)))
                else BitmapFactory.decodeFile(path)?.let { android.graphics.drawable.BitmapDrawable(null, it) }
            }.getOrNull()
        }
    }
    val d = drawable ?: return
    AndroidView(
        factory = { c ->
            ImageView(c).apply {
                scaleType = if (stretch) ImageView.ScaleType.FIT_XY else ImageView.ScaleType.CENTER_CROP
                setImageDrawable(d)
                if (Build.VERSION.SDK_INT >= 28 && d is android.graphics.drawable.AnimatedImageDrawable) {
                    d.repeatCount = android.graphics.drawable.AnimatedImageDrawable.REPEAT_INFINITE
                    d.start()
                }
            }
        },
        update = { it.scaleType = if (stretch) ImageView.ScaleType.FIT_XY else ImageView.ScaleType.CENTER_CROP },
        modifier = Modifier.fillMaxSize(),
    )
}

/**
 * Цвета «Дома» поверх выбранного фона: на тёмном фоне и на картинке светлый текст и полупрозрачные тёмные плитки,
 * на светлом цвете тёмный текст и светлые плитки. Без своего фона остаются цвета темы.
 */
internal fun adaptTheme(tc: TC, bg: HBg): TC {
    if (bg.type == "none") return tc
    val c = Color(bg.color.toInt())
    val lum = 0.299f * c.red + 0.587f * c.green + 0.114f * c.blue
    val lightBg = (bg.type == "color" || bg.type == "gradient") && lum > 0.55f && bg.dim < 40
    // акцент подбирается под вид «Дома» поверх фона (тёмный или светлый), а не под тему системы: иначе на тёмном фоне при светлой теме
    // значки и слова верхней строки получались тёмно-бирюзовыми (0F766E) и тонули в плитках
    val (acc, sel) = accentPair(Cfg.accent, !lightBg)
    return if (lightBg) tc.copy(
        dark = false, bg = Color(0xFFF1F5F9), text = Color(0xFF111827), sub = Color(0xFF334155), hint = Color(0xFF475569),
        tile = Color(0xCCFFFFFF), tileFocus = Color(0xFFD7EEEC), border = Color(0xFFCBD5E1), accent = acc, chipSel = sel,
    ) else tc.copy(
        dark = true, bg = Color(0xFF14141C), text = Color.White, sub = Color(0xFFD1D9E6), hint = Color(0xFFA7B3C6),
        tile = Color(0xA0101018), tileFocus = Color(0xE01E293B), border = Color(0x55FFFFFF), accent = acc, chipSel = sel,
    )
}
