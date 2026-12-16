package com.mpmplayer.android.engine

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.opengl.GLSurfaceView
import android.util.Log
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicInteger

/**
 * Process-wide owner of the libmpv handle.
 *
 * All JNI access is serialized on this object's monitor. Renderer calls originate on
 * GLSurfaceView's GL thread; lifecycle teardown takes the same monitor before destroying
 * the native handle, so a GL operation cannot race native destruction.
 */
object MpmEngine {
    @Volatile private var handle: Long = 0L
    private var currentFile: ParcelFileDescriptor? = null
    private val subtitleFiles = mutableListOf<ParcelFileDescriptor>()
    @Volatile private var rendererActive = false
    @Volatile private var rendererOperationInProgress = false

    // Frame stepping can require precise decoding/seeking. Never run it on Android's UI thread.
    // Keep a short ordered queue so quick repeated taps are not silently discarded.
    // The limit bounds decoder work and prevents an unbounded backlog on slower phones.
    private const val MAX_PENDING_FRAME_COMMANDS = 6
    private val pendingFrameCommands = AtomicInteger(0)
    private val frameCommandExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "MPM-frame-step").apply { isDaemon = true }
    }

    init {
        System.loadLibrary("mpv")
        System.loadLibrary("mpmplayer")
    }

    @Synchronized fun create(context: Context) {
        check(handle == 0L) { "MPM engine is already created" }
        val created = nativeCreate(context.applicationContext)
        check(created != 0L) { "Could not create libmpv instance" }
        handle = created
        rendererActive = false
        rendererOperationInProgress = false
    }

    @Synchronized fun init() {
        check(handle != 0L) { "Create the MPM engine before initialization" }
        val result = nativeInitialize(handle)
        check(result >= 0) { "libmpv no pudo inicializarse: $result" }
    }

    @Synchronized fun setRenderTarget(view: GLSurfaceView) {
        nativeSetRenderTarget(requireHandleLocked(), view)
    }

    /** Must run on the GLSurfaceView GL thread while its EGL context is current. */
    @Synchronized fun initializeRenderer(): Int {
        check(handle != 0L) { "MPM engine is not initialized" }
        rendererOperationInProgress = true
        try {
            val result = nativeInitializeRenderer(handle)
            rendererActive = result >= 0
            return result
        } finally {
            rendererOperationInProgress = false
        }
    }

    /** Must run on the same GL thread/context used by initializeRenderer(). */
    @Synchronized fun renderFrame() {
        if (handle != 0L && rendererActive && !rendererOperationInProgress) {
            nativeRenderFrame(handle)
        }
    }

    /** Must run on the GLSurfaceView GL thread before the engine is destroyed. */
    @Synchronized fun releaseRenderer() {
        if (handle == 0L || !rendererActive) return
        rendererOperationInProgress = true
        try {
            nativeReleaseRenderer(handle)
            rendererActive = false
        } finally {
            rendererOperationInProgress = false
        }
    }

    fun isRendererActive(): Boolean = rendererActive

    @Synchronized fun loadUri(context: Context, uri: Uri) {
        if (uri.scheme == "http" || uri.scheme == "https") {
            val previous = currentFile
            currentFile = null
            try {
                commandLocked(arrayOf("loadfile", uri.toString(), "replace"))
            } catch (error: Exception) {
                currentFile = previous
                throw error
            }
            previous?.close()
            return
        }
        val next = context.contentResolver.openFileDescriptor(uri, "r")
            ?: throw IllegalArgumentException("Android no pudo abrir el archivo")
        val previous = currentFile
        currentFile = next
        try {
            // Keep the descriptor alive after loadfile returns: mpv opens the URL asynchronously.
            commandLocked(arrayOf("loadfile", "/proc/self/fd/${next.fd}", "replace"))
        } catch (error: Exception) {
            currentFile = previous
            next.close()
            throw error
        }
        previous?.close()
    }

    @Synchronized fun addSubtitleUri(context: Context, uri: Uri) {
        val descriptor = context.contentResolver.openFileDescriptor(uri, "r")
            ?: throw IllegalArgumentException("Android no pudo abrir el subtítulo")
        try {
            commandLocked(arrayOf("sub-add", "/proc/self/fd/" + descriptor.fd, "select"))
            subtitleFiles.add(descriptor)
        } catch (error: Exception) {
            descriptor.close()
            throw error
        }
    }

    @Synchronized fun destroy() {
        if (handle != 0L) {
            check(!rendererActive && !rendererOperationInProgress) {
                "El renderizador debe liberarse desde el hilo OpenGL antes de destruir libmpv"
            }
            check(nativeDestroy(handle)) {
                "libmpv rechazó la destrucción porque el renderizador nativo sigue activo"
            }
            handle = 0L
        }
        currentFile?.close()
        currentFile = null
        subtitleFiles.forEach { try { it.close() } catch (_: Exception) {} }
        subtitleFiles.clear()
    }

    @Synchronized fun command(arguments: Array<out String>) = commandLocked(arguments)

    // Queue expensive commands (such as screenshots) on libmpv's core thread.
    // Unlike mpv_command(), this returns immediately so the GL render loop is not held.
    @Synchronized fun commandAsync(arguments: Array<out String>) {
        val result = nativeCommandAsync(requireHandleLocked(), arguments)
        check(result >= 0) { "libmpv rechazó la orden asíncrona '${arguments.firstOrNull() ?: "?"}': $result" }
    }

    /**
     * Run frame stepping away from the UI thread.
     * A small single-threaded queue preserves rapid taps and their order without
     * allowing an unbounded backlog of decoder work.
     */
    fun commandFrameStep(arguments: Array<out String>): Boolean {
        while (true) {
            val pending = pendingFrameCommands.get()
            if (pending >= MAX_PENDING_FRAME_COMMANDS) return false
            if (pendingFrameCommands.compareAndSet(pending, pending + 1)) break
        }

        return try {
            frameCommandExecutor.execute {
                try {
                    command(arguments)
                } catch (error: Throwable) {
                    Log.e("MPMEngine", "Frame-step command failed: ${arguments.firstOrNull()}", error)
                } finally {
                    pendingFrameCommands.decrementAndGet()
                }
            }
            true
        } catch (error: RejectedExecutionException) {
            pendingFrameCommands.decrementAndGet()
            Log.e("MPMEngine", "Frame-step command queue rejected a command", error)
            false
        }
    }

    private fun commandLocked(arguments: Array<out String>) {
        val result = nativeCommand(requireHandleLocked(), arguments)
        check(result >= 0) { "libmpv rechazó la orden '${arguments.firstOrNull() ?: "?"}': $result" }
    }

    @Synchronized fun setOptionString(name: String, value: String): Int =
        nativeSetOptionString(requireHandleLocked(), name, value)

    @Synchronized fun getPropertyInt(name: String): Int? = nativeGetPropertyInt(requireHandleLocked(), name)
    @Synchronized fun setPropertyInt(name: String, value: Int) = nativeSetPropertyInt(requireHandleLocked(), name, value)
    @Synchronized fun getPropertyDouble(name: String): Double? = nativeGetPropertyDouble(requireHandleLocked(), name)
    @Synchronized fun setPropertyDouble(name: String, value: Double) = nativeSetPropertyDouble(requireHandleLocked(), name, value)
    @Synchronized fun getPropertyBoolean(name: String): Boolean? = nativeGetPropertyBoolean(requireHandleLocked(), name)
    @Synchronized fun setPropertyBoolean(name: String, value: Boolean) = nativeSetPropertyBoolean(requireHandleLocked(), name, value)
    @Synchronized fun getPropertyString(name: String): String? = nativeGetPropertyString(requireHandleLocked(), name)
    @Synchronized fun setPropertyString(name: String, value: String) = nativeSetPropertyString(requireHandleLocked(), name, value)

    private fun requireHandleLocked(): Long {
        check(handle != 0L) { "MPM engine is not initialized" }
        return handle
    }

    @JvmStatic private external fun nativeCreate(context: Context): Long
    @JvmStatic private external fun nativeInitialize(handle: Long): Int
    @JvmStatic private external fun nativeDestroy(handle: Long): Boolean
    @JvmStatic private external fun nativeSetOptionString(handle: Long, name: String, value: String): Int
    @JvmStatic private external fun nativeCommand(handle: Long, arguments: Array<out String>): Int
    @JvmStatic private external fun nativeCommandAsync(handle: Long, arguments: Array<out String>): Int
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
    @JvmStatic private external fun nativeReleaseRenderer(handle: Long)
}
