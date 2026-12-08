package com.mpmplayer.android.engine

import android.content.Context
import android.opengl.GLSurfaceView
import android.util.AttributeSet
import android.opengl.GLES20
import android.util.Log
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class MpmVideoSurface @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
    private val onRendererError: (Int) -> Unit = {},
    private val onRendererReady: () -> Unit = {}
) : GLSurfaceView(context, attrs), GLSurfaceView.Renderer {
    init {
        setEGLContextClientVersion(2)
        preserveEGLContextOnPause = true
        // Register the JNI render target before GLSurfaceView starts its GL thread.
        MpmEngine.setRenderTarget(this)
        setRenderer(this)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    @Volatile private var rendererErrorReported = false

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        val result = try { MpmEngine.initializeRenderer() } catch (error: Throwable) {
            Log.e("MPMPlayer", "Excepción al inicializar OpenGL/libmpv", error)
            -10000
        }
        if (result < 0 && !rendererErrorReported) {
            rendererErrorReported = true
            Log.e("MPMPlayer", "No se pudo crear el renderizador de MPM: $result")
            post { onRendererError(result) }
        } else if (result >= 0) {
            Log.i("MPMPlayer", "Contexto de renderizado libmpv creado correctamente")
            post { onRendererReady() }
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        try {
            MpmEngine.renderFrame()
        } catch (error: Throwable) {
            Log.e("MPMPlayer", "Error nativo al renderizar un frame", error)
            if (!rendererErrorReported) {
                rendererErrorReported = true
                post { onRendererError(-10001) }
            }
        }
    }
}
