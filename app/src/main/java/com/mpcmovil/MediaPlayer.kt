package com.mpcmovil

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import `is`.xyz.mpv.MPVLib
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.RendererItem
import org.videolan.libvlc.Media as VlcMedia
import org.videolan.libvlc.MediaPlayer as VlcMediaPlayer
import java.io.File
import java.util.Locale

/**
 * Compatibility facade for the existing MPM controls.
 *
 * Local playback is handled by libmpv. LibVLC remains isolated to the optional
 * renderer/casting path so that existing renderer discovery is not silently lost.
 */
class MediaPlayer(
    private val context: Context,
    private val libVLC: LibVLC?,
    private val hardwareDecodingEnabled: Boolean = true
) : MPVLib.EventObserver {

    data class PlayerEvent(val type: Int, val timeChanged: Long = 0L)

    object Event {
        const val Opening = 1
        const val Buffering = 2
        const val Playing = 3
        const val Paused = 4
        const val Stopped = 5
        const val EndReached = 6
        const val EncounteredError = 7
        const val TimeChanged = 8
    }

    data class TrackDescription(val id: Int, val name: String)

    private val mainHandler = Handler(Looper.getMainLooper())
    private var listener: ((PlayerEvent) -> Unit)? = null
    private var videoView: MpmMpvVideoView? = null
    private var videoContainer: FrameLayout? = null
    private var fileLoaded = false
    private var stopping = false
    private var mediaValue: Media? = null
    private var rendererPlayer: VlcMediaPlayer? = null
    private var pausedBeforeCast = false
    private var released = false

    val media: Media?
        get() = mediaValue
        set(value) {
            mediaValue = value
            if (value != null) {
                fileLoaded = false
                stopping = false
            }
        }

    inner class VideoOut {
        fun areViewsAttached(): Boolean =
            videoView != null && videoView?.parent === videoContainer
    }

    private val videoOut = VideoOut()

    fun getVideoOut(): VideoOut = videoOut

    val isReleased: Boolean get() = released

    val position: Float
        get() = rendererPlayer?.position ?: if (length > 0L) (time.toFloat() / length.toFloat()).coerceIn(0f, 1f) else 0f

    fun attachViews(
        layout: FrameLayout,
        @Suppress("UNUSED_PARAMETER") subtitleView: View?,
        @Suppress("UNUSED_PARAMETER") subtitles: Boolean,
        @Suppress("UNUSED_PARAMETER") useTextureView: Boolean
    ) {
        released = false
        if (videoView != null) {
            if (videoView?.parent !== layout) {
                (videoView?.parent as? FrameLayout)?.removeView(videoView)
                videoView?.let {
                    layout.addView(it, FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    ))
                }
                videoContainer = layout
            }
            return
        }

        val view = MpmMpvVideoView(context, hardwareDecodingEnabled)
        view.setBackgroundColor(android.graphics.Color.BLACK)
        videoView = view
        videoContainer = layout

        val configDir = File(context.filesDir, "mpv-config")
        val cacheDir = File(context.cacheDir, "mpv-cache")
        configDir.mkdirs()
        cacheDir.mkdirs()

        MPVLib.addObserver(this)
        try {
            // Register the surface callback before attaching the view, so the first
            // surfaceCreated event cannot be missed.
            view.initialize(configDir.absolutePath, cacheDir.absolutePath)
            layout.addView(view, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        } catch (error: Throwable) {
            MPVLib.removeObserver(this)
            runCatching { view.destroy() }
            layout.removeView(view)
            videoView = null
            videoContainer = null
            throw IllegalStateException("No se pudo inicializar libmpv: ${error.message}", error)
        }
    }

    fun detachViews() {
        val view = videoView ?: return
        MPVLib.removeObserver(this)
        runCatching { MPVLib.detachSurface() }
        runCatching { view.destroy() }
        (view.parent as? FrameLayout)?.removeView(view)
        videoView = null
        videoContainer = null
    }

    fun setEventListener(value: ((PlayerEvent) -> Unit)?) {
        listener = value
        rendererPlayer?.setEventListener { event ->
            val mapped = when (event.type) {
                VlcMediaPlayer.Event.Opening -> Event.Opening
                VlcMediaPlayer.Event.Buffering -> Event.Buffering
                VlcMediaPlayer.Event.Playing -> Event.Playing
                VlcMediaPlayer.Event.Paused -> Event.Paused
                VlcMediaPlayer.Event.Stopped -> Event.Stopped
                VlcMediaPlayer.Event.EndReached -> Event.EndReached
                VlcMediaPlayer.Event.EncounteredError -> Event.EncounteredError
                VlcMediaPlayer.Event.TimeChanged -> Event.TimeChanged
                else -> return@setEventListener
            }
            emit(mapped, event.timeChanged)
        }
    }

    val isPlaying: Boolean
        get() = rendererPlayer?.isPlaying
            ?: (fileLoaded && !(videoView?.isPaused() ?: true))

    var time: Long
        get() = rendererPlayer?.time
            ?: ((MPVLib.getPropertyDouble("time-pos") ?: 0.0) * 1000.0).toLong().coerceAtLeast(0L)
        set(value) {
            if (rendererPlayer != null) rendererPlayer?.time = value
            else videoView?.seekTo(value)
        }

    val length: Long
        get() = rendererPlayer?.length
            ?: ((MPVLib.getPropertyDouble("duration") ?: 0.0) * 1000.0).toLong().coerceAtLeast(0L)

    var volume: Int
        get() = rendererPlayer?.volume ?: (MPVLib.getPropertyDouble("volume") ?: 100.0).toInt()
        set(value) {
            if (rendererPlayer != null) rendererPlayer?.volume = value
            else MPVLib.setPropertyDouble("volume", value.coerceIn(0, 200).toDouble())
        }

    var rate: Float
        get() = rendererPlayer?.rate ?: (MPVLib.getPropertyDouble("speed") ?: 1.0).toFloat()
        set(value) {
            if (rendererPlayer != null) rendererPlayer?.rate = value
            else MPVLib.setPropertyDouble("speed", value.toDouble())
        }

    var audioTrack: Int
        get() = rendererPlayer?.audioTrack ?: (MPVLib.getPropertyString("aid")?.toIntOrNull() ?: MPVLib.getPropertyInt("aid") ?: -1)
        set(value) {
            if (rendererPlayer != null) rendererPlayer?.audioTrack = value
            else if (value >= 0) MPVLib.setPropertyInt("aid", value)
        }

    var spuTrack: Int
        get() = rendererPlayer?.spuTrack
            ?: (MPVLib.getPropertyString("sid")?.toIntOrNull()
                ?: MPVLib.getPropertyInt("sid") ?: -1)
        set(value) {
            if (rendererPlayer != null) rendererPlayer?.spuTrack = value
            else if (value < 0) MPVLib.setPropertyString("sid", "no")
            else MPVLib.setPropertyInt("sid", value)
        }

    var aspectRatio: String?
        get() = MPVLib.getPropertyString("video-aspect-override")
        set(value) {
            if (rendererPlayer != null) rendererPlayer?.aspectRatio = value
            else MPVLib.setPropertyString("video-aspect-override", value ?: "no")
        }

    val isSeekable: Boolean
        get() = rendererPlayer?.isSeekable ?: (MPVLib.getPropertyBoolean("seekable") ?: false)

    val audioTracks: List<TrackDescription>
        get() = rendererPlayer?.audioTracks?.map { TrackDescription(it.id, it.name ?: "Audio ${it.id}") }
            ?: readTracks("audio")

    val spuTracks: List<TrackDescription>
        get() = rendererPlayer?.spuTracks?.map { TrackDescription(it.id, it.name ?: "Subtítulo ${it.id}") }
            ?: readTracks("sub")

    val videoTracks: List<TrackDescription>
        get() = rendererPlayer?.videoTracks?.map { TrackDescription(it.id, it.name ?: "Vídeo ${it.id}") }
            ?: readTracks("video")

    fun play(): Boolean {
        val cast = rendererPlayer
        if (cast != null) return cast.play()

        val current = mediaValue
        if (current != null && !fileLoaded) {
            stopping = false
            videoView?.loadUri(current.uri)
            return true
        }
        videoView?.setPaused(false)
        return videoView != null
    }

    fun pause() {
        val cast = rendererPlayer
        if (cast != null) cast.pause() else videoView?.setPaused(true)
    }

    fun stop() {
        stopping = true
        rendererPlayer?.let {
            runCatching { it.stop() }
            runCatching { it.setRenderer(null) }
            runCatching { it.release() }
        }
        rendererPlayer = null
        runCatching { MPVLib.command(arrayOf("stop")) }
        fileLoaded = false
        mediaValue = null
    }

    fun release() {
        stop()
        detachViews()
        listener = null
        released = true
    }

    fun setRenderer(renderer: RendererItem?): Int {
        if (released) return -3
        if (renderer == null) {
            val cast = rendererPlayer ?: return 0
            runCatching { cast.stop() }
            runCatching { cast.setRenderer(null) }
            runCatching { cast.release() }
            rendererPlayer = null
            if (fileLoaded && !pausedBeforeCast) videoView?.setPaused(false)
            return 0
        }

        val source = mediaValue?.uri ?: return -1
        val vlc = libVLC ?: return -2
        return try {
            pausedBeforeCast = !isPlaying
            videoView?.setPaused(true)
            val cast = VlcMediaPlayer(vlc)
            val rendererResult = cast.setRenderer(renderer)
            if (rendererResult != 0) {
                cast.release()
                return rendererResult
            }
            val castMedia = VlcMedia(vlc, source)
            cast.media = castMedia
            castMedia.release()
            rendererPlayer = cast
            setEventListener(listener)
            if (!cast.play()) throw IllegalStateException("El dispositivo no aceptó la reproducción")
            0
        } catch (error: Throwable) {
            rendererPlayer?.let {
                runCatching { it.stop() }
                runCatching { it.release() }
            }
            rendererPlayer = null
            videoView?.setPaused(!pausedBeforeCast)
            android.util.Log.w("MPM_PLAYER", "No se pudo iniciar la emisión", error)
            -4
        }
    }

    fun setSpuScale(scale: Float): Boolean {
        if (released) return false
        val cast = rendererPlayer
        return if (cast != null) {
            runCatching {
                val method = cast.javaClass.methods.firstOrNull {
                    it.name == "setSpuScale" && it.parameterTypes.size == 1 &&
                        (it.parameterTypes[0] == java.lang.Float.TYPE ||
                            it.parameterTypes[0] == java.lang.Float::class.java)
                } ?: return false
                method.invoke(cast, scale)
                true
            }.getOrDefault(false)
        } else {
            runCatching {
                MPVLib.setPropertyDouble("sub-scale", scale.coerceIn(0.1f, 10f).toDouble())
                true
            }.getOrDefault(false)
        }
    }

    fun setVideoColorAdjust(
        brightness: Int,
        contrast: Int,
        hueDegrees: Int,
        saturation: Int,
        enabled: Boolean
    ): Int {
        if (released) return -2
        if (rendererPlayer != null) return -3
        return runCatching {
            val active = if (enabled) 1 else 0
            MPVLib.setPropertyInt("brightness", if (active == 1) brightness.coerceIn(-100, 100) else 0)
            MPVLib.setPropertyInt("contrast", if (active == 1) contrast.coerceIn(-100, 100) else 0)
            MPVLib.setPropertyInt("hue", if (active == 1) (hueDegrees.coerceIn(-180, 180) * 100 / 180) else 0)
            MPVLib.setPropertyInt("saturation", if (active == 1) saturation.coerceIn(-100, 100) else 0)
            0
        }.getOrElse { -1 }
    }

    fun getSpuDelay(): Long {
        val cast = rendererPlayer
        return cast?.getSpuDelay()
            ?: ((MPVLib.getPropertyDouble("sub-delay") ?: 0.0) * 1_000_000.0).toLong()
    }

    fun setSpuDelay(microseconds: Long) {
        val cast = rendererPlayer
        if (cast != null) cast.setSpuDelay(microseconds)
        else MPVLib.setPropertyDouble("sub-delay", microseconds / 1_000_000.0)
    }

    fun addSlave(type: Int, uri: Uri, select: Boolean): Boolean {
        val cast = rendererPlayer
        if (cast != null) return cast.addSlave(type, uri, select)
        return runCatching {
            MPVLib.command(arrayOf("sub-add", uri.toString(), if (select) "select" else "auto"))
            true
        }.getOrDefault(false)
    }

    override fun event(eventId: Int) {
        when (eventId) {
            MPVLib.MpvEvent.MPV_EVENT_START_FILE -> {
                fileLoaded = false
                stopping = false
                emit(Event.Opening)
            }
            MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED -> {
                fileLoaded = true
                emit(Event.Playing)
            }
            MPVLib.MpvEvent.MPV_EVENT_END_FILE -> {
                val result = when {
                    stopping -> Event.Stopped
                    fileLoaded -> Event.EndReached
                    else -> Event.EncounteredError
                }
                fileLoaded = false
                emit(result)
            }
            MPVLib.MpvEvent.MPV_EVENT_SHUTDOWN -> emit(Event.Stopped)
            MPVLib.MpvEvent.MPV_EVENT_PLAYBACK_RESTART -> {
                if (fileLoaded && !(videoView?.isPaused() ?: true)) emit(Event.Playing)
            }
        }
    }

    override fun eventProperty(property: String) = Unit

    override fun eventProperty(property: String, value: Long) {
        if (rendererPlayer != null || !fileLoaded) return
        when (property) {
            "time-pos" -> emit(Event.TimeChanged, (value * 1000L).coerceAtLeast(0L))
            "cache-buffering-state" -> {
                if (value < 100L) emit(Event.Buffering)
                else if (videoView?.isPaused() == false) emit(Event.Playing)
            }
        }
    }

    override fun eventProperty(property: String, value: Boolean) {
        if (rendererPlayer != null || !fileLoaded) return
        when (property) {
            "pause" -> emit(if (value) Event.Paused else Event.Playing)
            "paused-for-cache" -> if (value) emit(Event.Buffering) else if (videoView?.isPaused() == false) emit(Event.Playing)
        }
    }

    override fun eventProperty(property: String, value: Double) {
        if (property == "time-pos" && fileLoaded && rendererPlayer == null) {
            emit(Event.TimeChanged, (value * 1000.0).toLong().coerceAtLeast(0L))
        }
    }

    override fun eventProperty(property: String, value: String) = Unit

    private fun readTracks(type: String): List<TrackDescription> {
        val count = (MPVLib.getPropertyInt("track-list/count") ?: 0).coerceIn(0, 64)
        val result = ArrayList<TrackDescription>()
        for (index in 0 until count) {
            val prefix = "track-list/$index"
            if (MPVLib.getPropertyString("$prefix/type") != type) continue
            val id = MPVLib.getPropertyInt("$prefix/id") ?: continue
            val title = MPVLib.getPropertyString("$prefix/title")?.takeIf { it.isNotBlank() }
            val lang = MPVLib.getPropertyString("$prefix/lang")?.takeIf { it.isNotBlank() }
            val codec = MPVLib.getPropertyString("$prefix/codec")?.takeIf { it.isNotBlank() }
            val label = listOfNotNull(title, lang?.uppercase(Locale.ROOT), codec)
                .distinct().joinToString(" · ").ifBlank {
                    when (type) {
                        "audio" -> "Audio $id"
                        "sub" -> "Subtítulo $id"
                        else -> "Vídeo $id"
                    }
                }
            result.add(TrackDescription(id, label))
        }
        return result
    }

    private fun emit(type: Int, time: Long = 0L) {
        mainHandler.post {
            listener?.invoke(PlayerEvent(type, time))
        }
    }
}
