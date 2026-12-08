package com.mpmplayer.android.engine

import android.content.Context
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.util.AttributeSet
import android.util.Log
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class MpmVideoSurface @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
    private val onRendererError: (Int) -> Unit = {},
    private val onRendererReady: () -> Unit = {}
) : GLSurfaceView(context, attrs), GLSurfaceView.Renderer {
    private val rendererReady = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)
    @Volatile private var rendererErrorReported = false

    init {
        setEGLContextClientVersion(2)
        preserveEGLContextOnPause = true
        // Register the JNI target before GLSurfaceView starts its GL thread.
        MpmEngine.setRenderTarget(this)
        setRenderer(this)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    private fun initializeRendererOnGlThread() {
        if (paused.get() || rendererReady.get()) return
        val result = try {
            MpmEngine.initializeRenderer()
        } catch (error: Throwable) {
            Log.e("MPMPlayer", "Excepción al inicializar OpenGL/libmpv", error)
            -10000
        }
        if (result < 0) {
            if (!rendererErrorReported) {
                rendererErrorReported = true
                Log.e("MPMPlayer", "No se pudo crear el renderizador de MPM: $result")
                post { onRendererError(result) }
            }
        } else {
            rendererReady.set(true)
            rendererErrorReported = false
            Log.i("MPMPlayer", "Contexto de renderizado libmpv creado correctamente")
            post { if (!paused.get()) onRendererReady() }
        }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        rendererReady.set(false)
        initializeRendererOnGlThread()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        if (!rendererReady.get() || paused.get()) return
        try {
            MpmEngine.renderFrame()
        } catch (error: Throwable) {
            Log.e("MPMPlayer", "Error al renderizar un frame", error)
            if (!rendererErrorReported) {
                rendererErrorReported = true
                post { onRendererError(-10001) }
            }
        }
    }

    /**
     * Stop native rendering while this GLSurfaceView EGL context is still current.
     * Call this before GLSurfaceView.onPause() and before destroying MpmEngine.
     */
    fun releaseRendererBeforePause(): Boolean {
        paused.set(true)
        // Always enqueue the release behind any in-flight onSurfaceCreated/init call.
        // This closes the race where Activity.onPause observes rendererActive=false just
        // before the GL thread finishes creating the native render context.
        val latch = CountDownLatch(1)
        queueEvent {
            try {
                MpmEngine.releaseRenderer()
                rendererReady.set(false)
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
        val released = completed && !MpmEngine.isRendererActive()
        if (!released) {
            Log.e("MPMPlayer", "No se confirmó la liberación del renderizador antes de pausar")
        }
        return released
    }

    override fun onResume() {
        super.onResume()
        paused.set(false)
        queueEvent { initializeRendererOnGlThread() }
    }
}
