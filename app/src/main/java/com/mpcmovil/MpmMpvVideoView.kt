package com.mpcmovil

import android.content.Context
import android.net.Uri
import `is`.xyz.mpv.BaseMPVView
import `is`.xyz.mpv.MPVLib

/**
 * MPM Player's libmpv video surface.
 *
 * Playback policy is intentionally conservative: use Android MediaCodec through
 * libmpv's copy path, preserve the source frame cadence, and do not enable
 * frame interpolation by default.
 */
class MpmMpvVideoView(
    context: Context,
    private val hardwareDecoding: Boolean = true
) : BaseMPVView(context, null) {

    override fun initOptions() {
        option("vo", "gpu")
        option("gpu-context", "android")
        option("opengl-es", "yes")
        option("hwdec", if (hardwareDecoding) "mediacodec,mediacodec-copy" else "no")
        option("hwdec-codecs", "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1")
        option("ao", "audiotrack,opensles")
        option("profile", "fast")
        option("volume-max", "200")
        option("video-sync", "audio")
        option("interpolation", "no")
        option("cache", "yes")
        option("cache-secs", "30")
        option("demuxer-max-bytes", "64MiB")
        option("demuxer-max-back-bytes", "32MiB")
        option("sub-auto", "fuzzy")
        option("audio-file-auto", "fuzzy")
        option("alang", "es,spa,en")
        option("slang", "es,spa,en")
        // A lightweight scaler avoids the heavy EWA Lanczos shader on mid-range phones.
        // Keep source frame cadence; prioritize stable real-time presentation.
        option("scale", "bilinear")
        option("cscale", "bilinear")
        option("dscale", "bilinear")
        option("correct-downscaling", "no")
        option("osd-level", "0")
        option("osd-bar", "no")
        option("input-default-bindings", "no")
        option("input-vo-keyboard", "no")
    }

    override fun postInitOptions() = Unit

    override fun observeProperties() {
        MPVLib.observeProperty("time-pos", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        MPVLib.observeProperty("duration", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        MPVLib.observeProperty("pause", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        MPVLib.observeProperty("volume", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        MPVLib.observeProperty("speed", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        MPVLib.observeProperty("aid", MPVLib.MpvFormat.MPV_FORMAT_INT64)
        MPVLib.observeProperty("sid", MPVLib.MpvFormat.MPV_FORMAT_INT64)
        MPVLib.observeProperty("track-list/count", MPVLib.MpvFormat.MPV_FORMAT_INT64)
        MPVLib.observeProperty("hwdec-current", MPVLib.MpvFormat.MPV_FORMAT_STRING)
        MPVLib.observeProperty("video-params/fps", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        MPVLib.observeProperty("container-fps", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        MPVLib.observeProperty("paused-for-cache", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        MPVLib.observeProperty("cache-buffering-state", MPVLib.MpvFormat.MPV_FORMAT_INT64)
    }

    fun loadUri(uri: Uri) = loadPath(uri.toString())

    /** Load a filesystem path, including /proc/self/fd/N for an open SAF descriptor. */
    @Volatile
    private var surfaceAttached = false

    private var pendingPath: String? = null

    override fun surfaceCreated(holder: android.view.SurfaceHolder) {
        android.util.Log.i("MPM_MPV_SURFACE", "surfaceCreated valid=${holder.surface?.isValid}")
        super.surfaceCreated(holder)
        surfaceAttached = holder.surface?.isValid == true
        android.util.Log.i("MPM_MPV_SURFACE", "surface attached=$surfaceAttached")
        val queued = pendingPath
        if (surfaceAttached && queued != null) {
            pendingPath = null
            loadNow(queued)
        }
    }

    override fun surfaceDestroyed(holder: android.view.SurfaceHolder) {
        android.util.Log.i("MPM_MPV_SURFACE", "surfaceDestroyed")
        surfaceAttached = false
        super.surfaceDestroyed(holder)
    }

    /**
     * Queue a file until libmpv has an attached Android surface. SurfaceHolder.surface
     * can remain valid briefly while SurfaceView is being hidden or recreated, so
     * checking isValid alone is not sufficient to decide whether rendering is ready.
     */
    @Synchronized
    fun loadPath(path: String) {
        if (surfaceAttached && holder.surface?.isValid == true) {
            pendingPath = null
            loadNow(path)
        } else {
            pendingPath = path
            android.util.Log.d("MPM_MPV", "Archivo en espera de superficie: $path")
        }
    }

    private fun loadNow(path: String) {
        android.util.Log.i("MPM_MPV", "loadfile path=$path surface=${holder.surface?.isValid}")
        MPVLib.command(arrayOf("loadfile", path, "replace"))
    }

    fun seekTo(milliseconds: Long) {
        MPVLib.command(arrayOf("seek", (milliseconds.coerceAtLeast(0L) / 1000.0).toString(), "absolute", "exact"))
    }

    fun setPaused(paused: Boolean) {
        MPVLib.setPropertyBoolean("pause", paused)
    }

    fun isPaused(): Boolean = MPVLib.getPropertyBoolean("pause") ?: true

    private fun option(name: String, value: String) {
        val result = MPVLib.setOptionString(name, value)
        if (result < 0) {
            android.util.Log.w("MPM_MPV", "No se pudo configurar $name=$value (código $result)")
        }
    }
}
