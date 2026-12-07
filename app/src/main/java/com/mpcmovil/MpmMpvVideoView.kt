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
        option("hwdec", if (hardwareDecoding) "mediacodec-copy" else "no")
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
    fun loadPath(path: String) {
        if (holder.surface?.isValid == true) {
            MPVLib.command(arrayOf("loadfile", path, "replace"))
        } else {
            playFile(path)
        }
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
