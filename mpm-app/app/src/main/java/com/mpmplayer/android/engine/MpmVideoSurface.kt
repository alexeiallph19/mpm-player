package com.mpmplayer.android.engine

import android.content.Context
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.util.AttributeSet
import android.util.Log
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * GL-thread owner for the libmpv render context.
 *
 * libmpv's render context is released before Activity pause. EGL may be preserved
 * by Android or recreated, so renderer setup is retried from surface creation,
 * surface change, and Activity resume on the GL thread.
 */
class MpmVideoSurface @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
    private val onRendererError: (Int) -> Unit = {},
    private val onRendererReady: () -> Unit = {}
) : GLSurfaceView(context, attrs), GLSurfaceView.Renderer {
    private val rendererReady = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)
    private val surfaceEpoch = AtomicLong(0L)
    @Volatile private var rendererErrorReported = false

    init {
        setEGLContextClientVersion(2)
        // Settings is a separate Activity. Keep the EGL context alive so libmpv's
        // mpv_render_context remains attached to the same current GL context.
        preserveEGLContextOnPause = true
        MpmEngine.setRenderTarget(this)
        setRenderer(this)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    private fun initializeRendererOnGlThread(epoch: Long) {
        if (paused.get() || epoch != surfaceEpoch.get() || rendererReady.get()) return
        val result = try {
            MpmEngine.initializeRenderer()
        } catch (error: Throwable) {
            Log.e("MPMPlayer", "Excepción al inicializar OpenGL/libmpv", error)
            -10000
        }
        if (epoch != surfaceEpoch.get() || paused.get()) {
            runCatching { MpmEngine.releaseRenderer() }
            rendererReady.set(false)
            return
        }
        if (result < 0) {
            if (!rendererErrorReported) {
                rendererErrorReported = true
                Log.e("MPMPlayer", "No se pudo crear el renderizador de MPM: $result")
                post { if (epoch == surfaceEpoch.get() && !paused.get()) onRendererError(result) }
            }
        } else {
            rendererReady.set(true)
            rendererErrorReported = false
            Log.i("MPMPlayer", "Contexto de renderizado libmpv creado correctamente; epoch=$epoch")
            post {
                if (epoch == surfaceEpoch.get() && !paused.get()) onRendererReady()
            }
        }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        val epoch = surfaceEpoch.incrementAndGet()
        rendererReady.set(false)
        rendererErrorReported = false
        initializeRendererOnGlThread(epoch)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        // Some Android versions preserve the EGL surface and do not call
        // onSurfaceCreated again after returning from another Activity.
        if (!rendererReady.get() && !paused.get()) {
            initializeRendererOnGlThread(surfaceEpoch.get())
        }
    }

    override fun onDrawFrame(gl: GL10?) {
        if (!rendererReady.get() || paused.get()) return
        try {
            MpmEngine.renderFrame()
        } catch (error: Throwable) {
            Log.e("MPMPlayer", "Error al renderizar un frame", error)
            if (!rendererErrorReported) {
                rendererErrorReported = true
                val epoch = surfaceEpoch.get()
                post { if (epoch == surfaceEpoch.get() && !paused.get()) onRendererError(-10001) }
            }
        }
    }

    /**
     * Drain GL work and release the native renderer before GLSurfaceView pauses EGL.
     * Never destroy the libmpv handle if this handoff has not been confirmed.
     */
    fun releaseRendererBeforePause(): Boolean {
        paused.set(true)
        surfaceEpoch.incrementAndGet()
        val latch = CountDownLatch(1)
        val releaseSucceeded = AtomicBoolean(false)
        queueEvent {
            try {
                MpmEngine.releaseRenderer()
                rendererReady.set(false)
                releaseSucceeded.set(!MpmEngine.isRendererActive())
            } catch (error: Throwable) {
                Log.e("MPMPlayer", "No se pudo liberar el renderizador en el hilo GL", error)
            } finally {
                latch.countDown()
            }
        }

        val completed = try {
            latch.await(4, TimeUnit.SECONDS)
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        val released = completed && releaseSucceeded.get()
        if (!released) {
            Log.e("MPMPlayer", "No se confirmó la liberación del renderizador antes de pausar")
        }
        return released
    }

    /**
     * Keep the libmpv render context alive while another Activity (such as Settings)
     * is shown. EGL preservation keeps that context bound to the same GL context.
     * Release it only when the player Activity is actually finishing.
     */
    fun pauseSurface(releaseNativeRenderer: Boolean): Boolean {
        paused.set(true)
        val released = if (releaseNativeRenderer) releaseRendererBeforePause() else true
        super.onPause()
        return released
    }

    override fun onResume() {
        // The EGL context and libmpv render context are intentionally retained while
        // Settings is in front. Resume the existing renderer instead of destroying
        // and recreating it on every Activity transition.
        paused.set(false)
        super.onResume()
        runCatching { requestRender() }
        Log.i("MPMPlayer", "GLSurfaceView reanudada; libmpv renderer ready=" + rendererReady.get())
    }
}
