package app.tvapps

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import java.io.File

/** Проигрыватель видео-фона. Их два: «HW+» ([HwPlusPlayer]) и системный ([SystemPlayer]) как запасной. */
internal interface BgPlayer {
    val playing: Boolean
    val position: Int
    fun start()
    fun pause()
    fun loop(on: Boolean)
    fun volume(v: Float)
    fun release()
}

internal interface BgPlayerEvents {
    fun size(w: Int, h: Int)
    fun ended()
    /** Этот проигрыватель с файлом не справился. */
    fun failed()
    /** Крупный ролик достался программному декодеру, а играть его программно не разрешено. */
    fun tooHeavy()
}

/**
 * «HW+», как в видеоплеерах: программа сама разбирает файл (Media3 ExoPlayer) и отдаёт поток декодеру чипа напрямую, минуя системный
 * проигрыватель. Берёт часть файлов, которые тот не открывает; если декодер чипа не запустился, пробует следующий. Буфер маленький:
 * файл лежит на устройстве, а стандартные 50 секунд заняли бы десятки мегабайт памяти слабой приставки.
 */
internal class HwPlusPlayer(
    ctx: Context, surface: Surface, path: String, startMs: Int, loop: Boolean, volume: Float,
    private val heavy: Boolean, private val events: BgPlayerEvents,
) : BgPlayer {
    private var software = false
    private var w = 0
    private var h = 0
    private var resume = startMs
    private var released = false
    private val p: ExoPlayer = ExoPlayer.Builder(ctx.applicationContext, DefaultRenderersFactory(ctx.applicationContext).setEnableDecoderFallback(true))
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(2_000, 5_000, 500, 1_000).build())
        .build()

    init {
        p.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width <= 0 || videoSize.height <= 0) return
                w = videoSize.width; h = videoSize.height
                events.size((w * videoSize.pixelWidthHeightRatio).toInt(), h)
                checkHeavy()
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY && resume > 0) {
                    if (p.duration != C.TIME_UNSET && resume > p.duration - 1000) p.seekTo(0)
                    resume = 0
                }
                if (state == Player.STATE_ENDED) events.ended()
            }

            override fun onTracksChanged(tracks: Tracks) {
                // дорожки есть, а картинки среди выбранных нет (неизвестный кодек): без этого играл бы один звук под пустым фоном
                if (!tracks.isEmpty && !tracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) events.failed()
            }

            override fun onPlayerError(error: PlaybackException) = events.failed()
        })
        p.addAnalyticsListener(object : AnalyticsListener {
            override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                software = WallNet.softwareCodecName(decoderName)
                checkHeavy()
            }
        })
        p.setVideoSurface(surface)
        p.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(path))))
        loop(loop)
        volume(volume)
        if (startMs > 0) p.seekTo(startMs.toLong())
        p.prepare()
        p.play()
    }

    private fun checkHeavy() {
        if (!heavy && software && w.toLong() * h > 1280L * 720L) events.tooHeavy()
    }

    override val playing: Boolean get() = !released && p.isPlaying
    override val position: Int get() = if (released) 0 else p.currentPosition.toInt()
    override fun start() { if (!released) p.play() }
    override fun pause() { if (!released) p.pause() }
    override fun loop(on: Boolean) { if (!released) p.repeatMode = if (on) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF }

    override fun volume(v: Float) {
        if (released) return
        p.volume = v
        // без звука звуковую дорожку не декодируем вовсе
        val off = v <= 0f
        if (p.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_AUDIO) != off) {
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, off).build()
        }
    }

    override fun release() {
        if (released) return
        released = true
        p.release()
    }
}

/** Системный MediaPlayer: запасной, когда «HW+» с файлом не справился. */
internal class SystemPlayer(
    surface: Surface, path: String, startMs: Int, loop: Boolean, volume: Float, events: BgPlayerEvents,
) : BgPlayer {
    private var ready = false
    private var wanted = true
    private val mp = MediaPlayer()

    init {
        mp.setSurface(surface)
        mp.setDataSource(path)
        mp.isLooping = loop
        mp.setVolume(volume, volume)
        mp.setOnVideoSizeChangedListener { _, a, b -> events.size(a, b) }
        mp.setOnPreparedListener {
            ready = true
            if (startMs > 0 && startMs < it.duration - 1000) runCatching { it.seekTo(startMs) }
            if (wanted) it.start()
        }
        mp.setOnCompletionListener { events.ended() }
        mp.setOnErrorListener { _, _, _ -> events.failed(); true }
        mp.prepareAsync()
    }

    override val playing: Boolean get() = runCatching { mp.isPlaying }.getOrDefault(false)
    override val position: Int get() = if (ready) runCatching { mp.currentPosition }.getOrDefault(0) else 0
    override fun start() { wanted = true; if (ready) runCatching { mp.start() } }
    override fun pause() { wanted = false; if (ready) runCatching { mp.pause() } }
    override fun loop(on: Boolean) { runCatching { mp.isLooping = on } }
    override fun volume(v: Float) { runCatching { mp.setVolume(v, v) } }
    override fun release() { runCatching { mp.release() } }
}
