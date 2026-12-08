package com.mpmplayer.android.engine

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.view.Surface
import android.opengl.GLSurfaceView
import java.io.Closeable

object MpmEngine {
    private var handle: Long = 0L
    private var currentFile: ParcelFileDescriptor? = null

    init {
        System.loadLibrary("mpv")
        System.loadLibrary("mpmplayer")
    }

    @Synchronized fun create(context: Context) {
        check(handle == 0L) { "MPM engine is already created" }
        handle = nativeCreate(context.applicationContext)
        check(handle != 0L) { "Could not create libmpv instance" }
    }

    @Synchronized fun init() {
        check(handle != 0L) { "Create the MPM engine before initialization" }
        val result = nativeInitialize(handle)
        check(result >= 0) { "libmpv no pudo inicializarse: $result" }
    }

    fun setRenderTarget(view: GLSurfaceView) = nativeSetRenderTarget(requireHandle(), view)
    fun initializeRenderer(): Int = nativeInitializeRenderer(requireHandle())
    fun renderFrame() = nativeRenderFrame(requireHandle())

    @Synchronized fun loadUri(context: Context, uri: Uri) {
        val next = context.contentResolver.openFileDescriptor(uri, "r")
            ?: throw IllegalArgumentException("Android no pudo abrir el archivo")
        val previous = currentFile
        currentFile = next
        try {
            command(arrayOf("loadfile", "/proc/self/fd/${next.fd}", "replace"))
        } catch (error: Exception) {
            currentFile = previous
            next.close()
            throw error
        }
        previous?.close()
    }

    @Synchronized fun destroy() {
        if (handle != 0L) {
            nativeDestroy(handle)
            handle = 0L
        }
        currentFile?.close()
        currentFile = null
    }

    fun command(arguments: Array<out String>) {
        val result = nativeCommand(requireHandle(), arguments)
        check(result >= 0) { "libmpv rechazó la orden '${arguments.firstOrNull() ?: "?"}': $result" }
    }
    fun setOptionString(name: String, value: String): Int = nativeSetOptionString(requireHandle(), name, value)
    fun getPropertyInt(name: String): Int? = nativeGetPropertyInt(requireHandle(), name)
    fun setPropertyInt(name: String, value: Int) = nativeSetPropertyInt(requireHandle(), name, value)
    fun getPropertyDouble(name: String): Double? = nativeGetPropertyDouble(requireHandle(), name)
    fun setPropertyDouble(name: String, value: Double) = nativeSetPropertyDouble(requireHandle(), name, value)
    fun getPropertyBoolean(name: String): Boolean? = nativeGetPropertyBoolean(requireHandle(), name)
    fun setPropertyBoolean(name: String, value: Boolean) = nativeSetPropertyBoolean(requireHandle(), name, value)
    fun getPropertyString(name: String): String? = nativeGetPropertyString(requireHandle(), name)
    fun setPropertyString(name: String, value: String) = nativeSetPropertyString(requireHandle(), name, value)

    private fun requireHandle(): Long = synchronized(this) {
        check(handle != 0L) { "MPM engine is not initialized" }
        handle
    }

    @JvmStatic private external fun nativeCreate(context: Context): Long
    @JvmStatic private external fun nativeInitialize(handle: Long): Int
    @JvmStatic private external fun nativeDestroy(handle: Long)
    @JvmStatic private external fun nativeSetOptionString(handle: Long, name: String, value: String): Int
    @JvmStatic private external fun nativeCommand(handle: Long, arguments: Array<out String>): Int
    @JvmStatic private external fun nativeGetPropertyInt(handle: Long, name: String): Int?
    @JvmStatic private external fun nativeSetPropertyInt(handle: Long, name: String, value: Int)
    @JvmStatic private external fun nativeGetPropertyDouble(handle: Long, name: String): Double?
    @JvmStatic private external fun nativeSetPropertyDouble(handle: Long, name: String, value: Double)
    @JvmStatic private external fun nativeGetPropertyBoolean(handle: Long, name: String): Boolean?
    @JvmStatic private external fun nativeSetPropertyBoolean(handle: Long, name: String, value: Boolean)
    @JvmStatic private external fun nativeGetPropertyString(handle: Long, name: String): String?
    @JvmStatic private external fun nativeSetPropertyString(handle: Long, name: String, value: String)
    @JvmStatic private external fun nativeSetRenderTarget(handle: Long, target: GLSurfaceView)
    @JvmStatic private external fun nativeInitializeRenderer(handle: Long): Int
    @JvmStatic private external fun nativeRenderFrame(handle: Long)
}
