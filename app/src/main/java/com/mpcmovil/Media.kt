package com.mpcmovil

import android.net.Uri

/**
 * Lightweight media descriptor used by MPM's libmpv playback adapter.
 * LibVLC is retained separately for network-renderer discovery/casting only.
 */
data class MediaStats(val displayedPictures: Long = -1L, val lostPictures: Long = -1L)

class Media(val uri: Uri, val playbackPath: String? = null) {
    private val options = mutableListOf<String>()
    val state: String get() = "managed by libmpv"
    val stats: MediaStats? get() = null

    fun addOption(option: String) {
        options.add(option)
    }

    fun release() = Unit
}
