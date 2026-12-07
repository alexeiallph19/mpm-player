package com.mpcmovil

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import `is`.xyz.mpv.MPVLib
import java.io.File
import java.util.Locale

/**
 * MPM playback facade. libmpv is the only playback engine.
 */
class MediaPlayer(
    private val context: Context,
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
    private var released = false

    var media: Media?
        get() = mediaValue
        set(value) {
            mediaValue = value
            if (value != null) fileLoaded = false
        }

    inner class VideoOut {
        fun areViewsAttached(): Boolean =
            videoView != null && videoView?.parent === videoContainer
    }

    private val videoOut = VideoOut()
    fun getVideoOut(): VideoOut = videoOut
    val isReleased: Boolean get() = released

    val position: Float
        get() = if (length > 0L) (time.toFloat() / length.toFloat()).coerceIn(0f, 1f) else 0f

    fun attachViews(
        layout: FrameLayout,
        @Suppress("UNUSED_PARAMETER") subtitleView: View?,
        @Suppress("UNUSED_PARAMETER") subtitles: Boolean,
        @Suppress("UNUSED_PARAMETER") useTextureView: Boolean
    ) {
        released = false
        val existing = videoView
        if (existing != null) {
            if (existing.parent !== layout) {
                (existing.parent as? FrameLayout)?.removeView(existing)
                layout.addView(existing, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                ))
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
    }

    val isPlaying: Boolean
        get() = fileLoaded && !(videoView?.isPaused() ?: true)

    var time: Long
        get() = ((MPVLib.getPropertyDouble("time-pos") ?: 0.0) * 1000.0).toLong().coerceAtLeast(0L)
        set(value) { videoView?.seekTo(value) }

    val length: Long
        get() = ((MPVLib.getPropertyDouble("duration") ?: 0.0) * 1000.0).toLong().coerceAtLeast(0L)

    var volume: Int
        get() = (MPVLib.getPropertyDouble("volume") ?: 100.0).toInt()
        set(value) { MPVLib.setPropertyDouble("volume", value.coerceIn(0, 200).toDouble()) }

    var rate: Float
        get() = (MPVLib.getPropertyDouble("speed") ?: 1.0).toFloat()
        set(value) { MPVLib.setPropertyDouble("speed", value.toDouble()) }

    var audioTrack: Int
        get() = MPVLib.getPropertyString("aid")?.toIntOrNull()
            ?: MPVLib.getPropertyInt("aid") ?: -1
        set(value) { if (value >= 0) MPVLib.setPropertyInt("aid", value) }

    var spuTrack: Int
        get() = MPVLib.getPropertyString("sid")?.toIntOrNull()
            ?: MPVLib.getPropertyInt("sid") ?: -1
        set(value) {
            if (value < 0) MPVLib.setPropertyString("sid", "no")
            else MPVLib.setPropertyInt("sid", value)
        }

    var aspectRatio: String?
        get() = MPVLib.getPropertyString("video-aspect-override")
        set(value) { MPVLib.setPropertyString("video-aspect-override", value ?: "no") }

    val isSeekable: Boolean
        get() = MPVLib.getPropertyBoolean("seekable") ?: false

    val audioTracks: List<TrackDescription> get() = readTracks("audio")
    val spuTracks: List<TrackDescription> get() = readTracks("sub")
    val videoTracks: List<TrackDescription> get() = readTracks("video")

    fun play(): Boolean {
        val current = mediaValue
        if (current != null && !fileLoaded) {
            videoView?.loadPath(current.playbackPath ?: current.uri.toString())
            return videoView != null
        }
        videoView?.setPaused(false)
        return videoView != null
    }

    fun pause() {
        videoView?.setPaused(true)
    }

    fun stop() {
        stopping = true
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

    fun setSpuScale(scale: Float): Boolean {
        if (released) return false
        return runCatching {
            MPVLib.setPropertyDouble("sub-scale", scale.coerceIn(0.1f, 10f).toDouble())
            true
        }.getOrDefault(false)
    }

    fun setVideoColorAdjust(
        brightness: Int,
        contrast: Int,
        hueDegrees: Int,
        saturation: Int,
        enabled: Boolean
    ): Int {
        if (released) return -2
        return runCatching {
            val active = if (enabled) 1 else 0
            MPVLib.setPropertyInt("brightness", if (active == 1) brightness.coerceIn(-100, 100) else 0)
            MPVLib.setPropertyInt("contrast", if (active == 1) contrast.coerceIn(-100, 100) else 0)
            MPVLib.setPropertyInt("hue", if (active == 1) (hueDegrees.coerceIn(-180, 180) * 100 / 180) else 0)
            MPVLib.setPropertyInt("saturation", if (active == 1) saturation.coerceIn(-100, 100) else 0)
            0
        }.getOrElse { -1 }
    }

    fun getSpuDelay(): Long =
        ((MPVLib.getPropertyDouble("sub-delay") ?: 0.0) * 1_000_000.0).toLong()

    fun setSpuDelay(microseconds: Long) {
        MPVLib.setPropertyDouble("sub-delay", microseconds / 1_000_000.0)
    }

    fun addSlave(type: Int, uri: Uri, select: Boolean): Boolean {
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
        if (!fileLoaded) return
        when (property) {
            "time-pos" -> emit(Event.TimeChanged, (value * 1000L).coerceAtLeast(0L))
            "cache-buffering-state" -> {
                if (value < 100L) emit(Event.Buffering)
                else if (videoView?.isPaused() == false) emit(Event.Playing)
            }
        }
    }

    override fun eventProperty(property: String, value: Boolean) {
        if (!fileLoaded) return
        when (property) {
            "pause" -> emit(if (value) Event.Paused else Event.Playing)
            "paused-for-cache" -> if (value) emit(Event.Buffering)
                else if (videoView?.isPaused() == false) emit(Event.Playing)
        }
    }

    override fun eventProperty(property: String, value: Double) {
        if (property == "time-pos" && fileLoaded) {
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
        mainHandler.post { listener?.invoke(PlayerEvent(type, time)) }
    }
}
