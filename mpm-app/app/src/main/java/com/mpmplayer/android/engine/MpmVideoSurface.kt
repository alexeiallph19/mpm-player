package com.mpmplayer.android.engine

import android.content.Context
import android.opengl.GLSurfaceView
import android.util.AttributeSet
import android.opengl.GLES20
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class MpmVideoSurface @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : GLSurfaceView(context, attrs), GLSurfaceView.Renderer {
    init {
        setEGLContextClientVersion(2)
        preserveEGLContextOnPause = true
        setRenderer(this)
        renderMode = RENDERMODE_WHEN_DIRTY
        MpmEngine.setRenderTarget(this)
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        val result = MpmEngine.initializeRenderer()
        check(result >= 0) { "No se pudo crear el renderizador de MPM: $result" }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        MpmEngine.renderFrame()
    }
}
