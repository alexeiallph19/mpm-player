package com.mpmplayer.android

import android.content.ContentValues
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.app.PictureInPictureParams
import android.media.AudioManager
import android.net.Uri
import android.provider.OpenableColumns
import android.provider.MediaStore
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Environment
import android.view.Gravity
import android.view.PixelCopy
import android.view.View
import android.util.Log
import android.util.Rational
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import androidx.appcompat.app.AppCompatActivity
import com.mpmplayer.android.engine.MpmEngine
import com.mpmplayer.android.engine.MpmVideoSurface
import java.util.Locale
import java.util.concurrent.Executors

class PlayerActivity : AppCompatActivity() {
    private lateinit var surface: MpmVideoSurface
    private lateinit var playerRoot: FrameLayout
    private var trackOverlay: View? = null
    companion object { private const val REQUEST_EXTERNAL_SUBTITLE = 7314 }
    private lateinit var controls: LinearLayout
    private lateinit var title: TextView
    private lateinit var position: TextView
    private lateinit var duration: TextView
    private lateinit var seek: SeekBar
    private lateinit var play: Button
    @Volatile private var initialized = false
    @Volatile private var seeking = false
    private var resumeApplied = false
    private var trackPreferencesRestored = false
    private var trackRestoreAttempts = 0
    private var abLoopStart: Double? = null
    private var controlsLocked = false
    private var sleepTimer: Runnable? = null
    private var lastSurfaceTapAt = 0L
    private var gestureStartX = 0f
    private var gestureStartY = 0f
    private var gestureStartBrightness = 0.5f
    private var gestureStartVolume = 0
    private var gestureMode = 0
    private var topBarView: View? = null
    private var centerControlsView: View? = null
    private var captureButtonView: View? = null
    private val seekStepLabels = mutableListOf<TextView>()
    private var pipControlsWereVisible = true
    private val scrubSeekLock = Any()
    private var pendingScrubTarget: Int? = null
    private var scrubSeekWorkerRunning = false
    private val captureExecutor = Executors.newSingleThreadExecutor()
    private val scrubSeekExecutor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private val mediaUri: Uri by lazy { requireNotNull(intent.data) }

    private class MpmToolbarGlyph(private val kind: String) : android.graphics.drawable.Drawable() {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFF2F2F2.toInt()
            style = android.graphics.Paint.Style.FILL
            strokeWidth = 2.1f
            strokeCap = android.graphics.Paint.Cap.SQUARE
            strokeJoin = android.graphics.Paint.Join.MITER
        }
        override fun draw(canvas: android.graphics.Canvas) {
            val b = bounds
            canvas.save()
            canvas.translate(b.left.toFloat(), b.top.toFloat())
            canvas.scale(b.width() / 32f, b.height() / 32f)
            fun triangle(points: FloatArray) {
                val path = android.graphics.Path().apply {
                    moveTo(points[0], points[1]); lineTo(points[2], points[3])
                    lineTo(points[4], points[5]); close()
                }
                canvas.drawPath(path, paint)
            }
            fun bar(x: Float) { canvas.drawRect(x, 7f, x + 2.2f, 25f, paint) }
            when (kind) {
                "frame-back" -> { triangle(floatArrayOf(7f,16f,23f,7f,23f,25f)); bar(25f) }
                "frame-next" -> { bar(5f); triangle(floatArrayOf(25f,16f,9f,7f,9f,25f)) }
                "seek-back" -> { bar(4f); triangle(floatArrayOf(15f,16f,27f,7f,27f,25f)); triangle(floatArrayOf(3f,16f,15f,7f,15f,25f)) }
                "seek-forward" -> { bar(28f); triangle(floatArrayOf(17f,16f,5f,7f,5f,25f)); triangle(floatArrayOf(29f,16f,17f,7f,17f,25f)) }
            }
            canvas.restore()
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) { paint.colorFilter = colorFilter }
        @Deprecated("Deprecated in Android")
        override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
    }



    private val updater = object : Runnable {
        override fun run() {
            if (initialized && !seeking) {
                val pos = MpmEngine.getPropertyDouble("time-pos") ?: 0.0
                val dur = MpmEngine.getPropertyDouble("duration") ?: 0.0
                if (!resumeApplied && dur > 0.0) {
                    resumeApplied = true
                    val prefs = getSharedPreferences("mpm_settings", MODE_PRIVATE)
                    if (prefs.getBoolean("resume", true)) {
                        val saved = prefs.getFloat("resume:${mediaUri}", 0f).toDouble()
                        if (saved > 5.0 && saved < dur - 10.0) {
                            MpmEngine.command(arrayOf("seek", saved.toString(), "absolute"))
                        }
                    }
                }
                restoreTrackPreferencesIfReady()
                position.text = time(pos)
                duration.text = time(dur)
                seek.max = dur.toInt().coerceAtLeast(1)
                seek.progress = pos.toInt().coerceAtLeast(0)
                play.text = if (MpmEngine.getPropertyBoolean("pause") == true) "▶" else "Ⅱ"
            }
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val preferences = getSharedPreferences("mpm_settings", MODE_PRIVATE)
        requestedOrientation = if (preferences.getBoolean("rotate", true))
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        if (preferences.getBoolean("keep_screen", true)) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        try {
            Log.i("MPMPlayer", "Abriendo archivo; esquema=${mediaUri.scheme}, tipo=${contentResolver.getType(mediaUri)}")
            initializeEngine()
            buildPlayerUi()
        } catch (error: Throwable) {
            Log.e("MPMPlayer", "Falló el inicio del reproductor", error)
            // Object initialization can fail before MpmEngine becomes usable (for
            // example, if Android cannot load a native .so). In that case Kotlin
            // throws NoClassDefFoundError on every later access; catch Throwable
            // here so cleanup never masks the original native loading exception.
            try { MpmEngine.destroy() } catch (cleanup: Throwable) {
                Log.e("MPMPlayer", "Falló la limpieza del motor tras el error de inicio", cleanup)
            }
            initialized = false
            showPlayerError("No se pudo iniciar el video. Detalle: ${error.message ?: error.javaClass.simpleName}")
        }
    }

    private fun buildPlayerUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        playerRoot = root
        surface = MpmVideoSurface(this, onRendererError = { code ->
            showPlayerError("No se pudo iniciar el renderizador de video (código $code). Revisa el registro MPMPlayer.")
        }, onRendererReady = {
            runOnUiThread { startPlaybackAfterRendererReady() }
        })
        root.addView(surface, FrameLayout.LayoutParams(-1, -1))
        surface.setOnTouchListener { _, event ->
            val prefs = getSharedPreferences("mpm_settings", MODE_PRIVATE)
            val doubleTapEnabled = prefs.getBoolean("gestures", true)
            val brightnessGestureEnabled = prefs.getBoolean("brightness_gesture", true)
            val volumeGestureEnabled = prefs.getBoolean("volume_gesture", true)
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    gestureStartX = event.x
                    gestureStartY = event.y
                    gestureStartBrightness = window.attributes.screenBrightness.takeIf { it >= 0f } ?: 0.5f
                    val audio = getSystemService(AUDIO_SERVICE) as AudioManager
                    gestureStartVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                    gestureMode = 0
                    true
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val dx = event.x - gestureStartX
                    val dy = event.y - gestureStartY
                    if (gestureMode == 0 &&
                        kotlin.math.abs(dy) > dp(14) && kotlin.math.abs(dy) > kotlin.math.abs(dx) * 1.15f) {
                        val onLeft = gestureStartX < surface.width / 2f
                        gestureMode = when {
                            onLeft && brightnessGestureEnabled -> 1
                            !onLeft && volumeGestureEnabled -> 2
                            else -> 0
                        }
                    }
                    if (gestureMode != 0) {
                        val sensitivity = prefs.getInt("gesture_sensitivity", 100).coerceIn(50, 200) / 100f
                        val fraction = ((gestureStartY - event.y) / surface.height.coerceAtLeast(1)) * 1.35f * sensitivity
                        if (gestureMode == 1) {
                            val brightness = (gestureStartBrightness + fraction).coerceIn(0.05f, 1f)
                            val attributes = window.attributes
                            attributes.screenBrightness = brightness
                            window.attributes = attributes
                        } else {
                            val audio = getSystemService(AUDIO_SERVICE) as AudioManager
                            val maxVolume = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                            val next = (gestureStartVolume + (fraction * maxVolume).toInt()).coerceIn(0, maxVolume)
                            audio.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                        }
                    }
                    gestureMode != 0
                }
                android.view.MotionEvent.ACTION_UP -> {
                    if (gestureMode != 0) {
                        gestureMode = 0
                        lastSurfaceTapAt = 0L
                        true
                    } else {
                        val now = System.currentTimeMillis()
                        if (doubleTapEnabled && now - lastSurfaceTapAt in 1..320) {
                            val step = prefs.getInt("seek_seconds", 10).coerceIn(5, 60)
                            val direction = if (event.x < surface.width / 2f) -step else step
                            MpmEngine.command(arrayOf("seek", direction.toString(), "relative"))
                            lastSurfaceTapAt = 0L
                        } else {
                            lastSurfaceTapAt = if (doubleTapEnabled) now else 0L
                            root.performClick()
                        }
                        true
                    }
                }
                android.view.MotionEvent.ACTION_CANCEL -> {
                    gestureMode = 0
                    true
                }
                else -> gestureMode != 0
            }
        }

        fun panelBackground(top: Int, bottom: Int, radius: Float) =
            android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(top, bottom)
            ).apply { cornerRadius = dp(radius.toInt()).toFloat() }

        fun overlayButton(textValue: String, prominent: Boolean = false, action: () -> Unit) =
            Button(this).apply {
                text = textValue
                textSize = if (prominent) 23f else 12f
                isAllCaps = false
                setTextColor(if (prominent) 0xFF101010.toInt() else 0xFFF5F5F5.toInt())
                background = if (prominent) android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(0xFFF1F1F1.toInt())
                } else android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
                minHeight = 0
                minimumHeight = 0
                minWidth = dp(if (prominent) 56 else 54)
                setPadding(dp(8), 0, dp(8), 0)
                stateListAnimator = null
                setOnClickListener { action() }
            }

        fun graphicTool(kind: String, caption: String, action: () -> Unit) =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                setPadding(dp(8), dp(4), dp(8), dp(3))
                addView(ImageView(this@PlayerActivity).apply {
                    setImageDrawable(MpmToolbarGlyph(kind))
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    contentDescription = caption
                }, LinearLayout.LayoutParams(dp(32), dp(26)))
                addView(TextView(this@PlayerActivity).apply {
                    text = caption
                    textSize = 10f
                    gravity = Gravity.CENTER
                    setTextColor(0xFFBDBDBD.toInt())
                })
                setOnClickListener { action() }
            }

        fun flatTool(icon: String, caption: String, action: () -> Unit) =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                setPadding(dp(8), dp(4), dp(8), dp(3))
                addView(TextView(this@PlayerActivity).apply {
                    text = icon
                    textSize = 19f
                    gravity = Gravity.CENTER
                    setTextColor(0xFFF5F5F5.toInt())
                })
                addView(TextView(this@PlayerActivity).apply {
                    text = caption
                    textSize = 10f
                    gravity = Gravity.CENTER
                    setTextColor(0xFFBDBDBD.toInt())
                })
                setOnClickListener { action() }
            }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(8), dp(12), dp(8))
            background = panelBackground(0xCC080808.toInt(), 0x00000000, 0f)
        }
        title = TextView(this).apply {
            setTextColor(0xFFF5F5F5.toInt())
            textSize = 15f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        }
        topBar.addView(title, LinearLayout.LayoutParams(0, dp(42), 1f))
        topBar.addView(overlayButton("⋮") { showPlayerMenu() }, LinearLayout.LayoutParams(dp(48), dp(42)))
        val topParams = FrameLayout.LayoutParams(-1, -2, Gravity.TOP)
        root.addView(topBar, topParams)

        val center = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun skipControl(kind: String, labelText: String, backwards: Boolean) =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                addView(ImageView(this@PlayerActivity).apply {
                    setImageDrawable(MpmToolbarGlyph(kind))
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setPadding(dp(9), dp(3), dp(9), dp(3))
                    contentDescription = labelText
                }, LinearLayout.LayoutParams(dp(58), dp(38)))
                val stepLabel = TextView(this@PlayerActivity).apply {
                    text = labelText
                    textSize = 10f
                    gravity = Gravity.CENTER
                    setTextColor(0xFFE0E0E0.toInt())
                }
                seekStepLabels.add(stepLabel)
                addView(stepLabel)
                setOnClickListener {
                    val currentStep = getSharedPreferences("mpm_settings", MODE_PRIVATE)
                        .getInt("seek_seconds", 10).coerceIn(5, 60)
                    val direction = if (backwards) -currentStep else currentStep
                    MpmEngine.command(arrayOf("seek", direction.toString(), "relative"))
                }
            }
        val seekStep = getSharedPreferences("mpm_settings", MODE_PRIVATE)
            .getInt("seek_seconds", 10).coerceIn(5, 60)
        center.addView(skipControl("seek-back", seekStep.toString() + " s", true),
            LinearLayout.LayoutParams(dp(70), dp(66)).apply { marginEnd = dp(25) })
        play = overlayButton("▶", true) { MpmEngine.command(arrayOf("cycle", "pause")) }
        center.addView(play, LinearLayout.LayoutParams(dp(58), dp(58)))
        center.addView(skipControl("seek-forward", seekStep.toString() + " s", false),
            LinearLayout.LayoutParams(dp(70), dp(66)).apply { marginStart = dp(25) })
        val centerParams = FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)
        root.addView(center, centerParams)

        val captureButton = ImageView(this).apply {
            contentDescription = "Captura"
            isClickable = true
            isFocusable = true
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(0x88090909.toInt())
                setStroke(dp(1), 0x66FFFFFF)
            }
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setImageDrawable(object : android.graphics.drawable.Drawable() {
                private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFFF5F5F5.toInt()
                    style = android.graphics.Paint.Style.STROKE
                    strokeWidth = dp(2).toFloat()
                    strokeCap = android.graphics.Paint.Cap.ROUND
                    strokeJoin = android.graphics.Paint.Join.ROUND
                }
                override fun draw(canvas: android.graphics.Canvas) {
                    val w = bounds.width().toFloat()
                    val h = bounds.height().toFloat()
                    canvas.drawRoundRect(android.graphics.RectF(w * 0.08f, h * 0.25f, w * 0.92f, h * 0.82f), h * 0.09f, h * 0.09f, paint)
                    canvas.drawRoundRect(android.graphics.RectF(w * 0.28f, h * 0.12f, w * 0.48f, h * 0.29f), h * 0.04f, h * 0.04f, paint)
                    canvas.drawCircle(w * 0.51f, h * 0.53f, h * 0.19f, paint)
                }
                override fun setAlpha(alpha: Int) { paint.alpha = alpha }
                override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) { paint.colorFilter = colorFilter }
                @Deprecated("Deprecated in Android")
                override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
            })
            setOnClickListener { captureFrame() }
        }
        captureButtonView = captureButton
        val captureParams = FrameLayout.LayoutParams(dp(40), dp(40), Gravity.END or Gravity.CENTER_VERTICAL).apply {
            marginEnd = dp(16)
            topMargin = -dp(44)
        }
        root.addView(captureButton, captureParams)
        captureButton.visibility = if (getSharedPreferences("mpm_settings", MODE_PRIVATE)
            .getBoolean("show_capture_button", true)) View.VISIBLE else View.GONE

        controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(12))
            background = panelBackground(0x00000000, 0xE6090909.toInt(), 0f)
        }
        val progressRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        position = label("00:00")
        duration = label("00:00")
        seek = SeekBar(this).apply {
            max = 1
            progressTintList = android.content.res.ColorStateList.valueOf(0xFFF2F2F2.toInt())
            thumbTintList = android.content.res.ColorStateList.valueOf(0xFFFFFFFF.toInt())
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0x66FFFFFF)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                    if (fromUser) {
                        position.text = time(value.toDouble())
                        scheduleScrubSeek(value)
                    }
                }
                override fun onStartTrackingTouch(bar: SeekBar?) {
                    seeking = true
                    scheduleScrubSeek(bar?.progress ?: 0)
                }
                override fun onStopTrackingTouch(bar: SeekBar?) {
                    val target = bar?.progress ?: 0
                    seeking = false
                    synchronized(scrubSeekLock) { pendingScrubTarget = null }
                    // Queue the precise seek behind any fast scrub seek already in progress.
                    scrubSeekExecutor.execute {
                        try {
                            if (initialized && !isFinishing && !isDestroyed) {
                                MpmEngine.command(arrayOf("seek", target.toString(), "absolute"))
                            }
                        } catch (error: Exception) {
                            Log.w("MPMPlayer", "No se pudo completar la búsqueda final", error)
                        }
                    }
                }
            })
        }
        progressRow.addView(position)
        progressRow.addView(seek, LinearLayout.LayoutParams(0, dp(38), 1f))
        progressRow.addView(duration)
        controls.addView(progressRow)

        val tools = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            orientation = LinearLayout.HORIZONTAL
            weightSum = 5f
        }
        tools.addView(graphicTool("seek-back", "−10 s") {
            MpmEngine.command(arrayOf("seek", "-10", "relative"))
        }, LinearLayout.LayoutParams(0, dp(54), 1f))
        tools.addView(graphicTool("seek-forward", "+10 s") {
            MpmEngine.command(arrayOf("seek", "10", "relative"))
        }, LinearLayout.LayoutParams(0, dp(54), 1f))
        tools.addView(flatTool("♫", "Audio") { showTracks("audio") },
            LinearLayout.LayoutParams(0, dp(54), 1f))
        tools.addView(flatTool("CC", "Subtítulos") { showTracks("sub") },
            LinearLayout.LayoutParams(0, dp(54), 1f))
        tools.addView(flatTool("⋯", "Más") { showPlayerMenu() },
            LinearLayout.LayoutParams(0, dp(54), 1f))
        controls.addView(tools)
        val bottomParams = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)
        root.addView(controls, bottomParams)

        title.text = resolveMediaTitle()
        topBarView = topBar
        centerControlsView = center
        var controlsVisible = true
        root.setOnClickListener {
            if (controlsLocked) {
                controlsLocked = false
                controlsVisible = true
                android.widget.Toast.makeText(this, "Controles desbloqueados", android.widget.Toast.LENGTH_SHORT).show()
            } else controlsVisible = !controlsVisible
            val visibility = if (controlsVisible) View.VISIBLE else View.GONE
            topBar.visibility = visibility
            center.visibility = visibility
            controls.visibility = visibility
            captureButton.visibility = if (controlsVisible &&
                getSharedPreferences("mpm_settings", MODE_PRIVATE).getBoolean("show_capture_button", true))
                View.VISIBLE else View.GONE
        }
        setContentView(root)
    }

        private var playbackStartRequested = false
    private var rendererReleaseConfirmed = true

    private fun startPlaybackAfterRendererReady() {
        if (playbackStartRequested || isFinishing || isDestroyed) return
        playbackStartRequested = true
        try {
            Log.i("MPMPlayer", "Renderizador listo; iniciando carga del archivo")
            MpmEngine.loadUri(this, mediaUri)
            recordPlaybackHistory()
            handler.post(updater)
        } catch (error: Exception) {
            Log.e("MPMPlayer", "Falló la carga del archivo", error)
            showPlayerError("No se pudo cargar el video. Detalle: ${error.message ?: error.javaClass.simpleName}")
        }
    }

    private fun showPlayerError(message: String) {
        if (isFinishing || isDestroyed) return
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            MaterialAlertDialogBuilder(this)
                .setTitle("MPM Player")
                .setMessage(message)
                .setCancelable(false)
                .setPositiveButton("Volver a la biblioteca") { _, _ -> finish() }
                .show()
        }
    }

    private fun initializeEngine() {
        MpmEngine.create(applicationContext)
        fun option(name: String, value: String) {
            val result = MpmEngine.setOptionString(name, value)
            check(result >= 0) {
                "No se pudo configurar libmpv ($name=$value): $result"
            }
        }
        option("config", "no")
        option("vo", "libmpv")
        option("opengl-es", "yes")
        // Let mpv select hardware decoding per device and codec; AV1 falls back when unsupported.
        val decoderMode = getSharedPreferences("mpm_settings", MODE_PRIVATE)
            .getString("decoder_mode", null)
            ?: if (getSharedPreferences("mpm_settings", MODE_PRIVATE).getBoolean("hwdec", true)) "auto-safe" else "no"
        Log.i("MPMPlayer", "Modo de decodificación solicitado: $decoderMode")
        option("hwdec", decoderMode)
        option("ao", "audiotrack")
        option("user-agent", "Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
        option("network-timeout", "30")
        option("input-default-bindings", "no")
        // OSC is a Lua script option; this build disables Lua and uses MPM controls.
        option("osd-level", "0")
        // Keep styled anime subtitles intact: ASS/SSA fonts, colors, outlines, signs and positioning.
        option("embeddedfonts", "yes")
        // Apply only libmpv's scale override to ASS/SSA so the size control works
        // while keeping script fonts, colors, outlines and positioning wherever possible.
        option("sub-ass-override", "scale")
        option("sub-use-margins", "yes")
        option("sub-ass-force-margins", "yes")
        option("sub-scale", "1.0")
        option("keep-open", "yes")
        option("save-position-on-quit", "no")
        MpmEngine.init()
        initialized = true
    }

    private data class PlayerTrack(val id: Int, val title: String, val detail: String, val signature: String, val selected: Boolean)

    private fun mediaTrackKey(type: String) = "track:${mediaUri}:$type"

    private fun readTracks(type: String): List<PlayerTrack> {
        val result = mutableListOf<PlayerTrack>()
        val count = MpmEngine.getPropertyInt("track-list/count") ?: 0
        for (index in 0 until count) {
            if (MpmEngine.getPropertyString("track-list/$index/type") != type) continue
            val id = MpmEngine.getPropertyInt("track-list/$index/id") ?: continue
            val lang = MpmEngine.getPropertyString("track-list/$index/lang").orEmpty()
            val title = MpmEngine.getPropertyString("track-list/$index/title").orEmpty()
            val codec = MpmEngine.getPropertyString("track-list/$index/codec").orEmpty()
            val channels = MpmEngine.getPropertyInt("track-list/$index/demux-channel-count")
            val signature = listOf(lang.trim().lowercase(Locale.ROOT), title.trim().lowercase(Locale.ROOT),
                codec.trim().lowercase(Locale.ROOT)).joinToString("|")
            val label = title.ifBlank { lang.ifBlank { (if (type == "audio") "Audio " else "Subtítulo ") + id } }
            val detail = listOf(lang.uppercase(Locale.ROOT), codec.uppercase(Locale.ROOT),
                channels?.let { "$it canales" }).filterNotNull().filter { it.isNotBlank() }.joinToString("  ·  ")
            val selected = MpmEngine.getPropertyBoolean("track-list/$index/selected") == true
            result.add(PlayerTrack(id, label, detail, signature, selected))
        }
        return result
    }

    private fun restoreTrackPreferencesIfReady() {
        if (trackPreferencesRestored || !initialized) return
        trackRestoreAttempts++
        if (readTracks("audio").isEmpty()) {
            if (trackRestoreAttempts > 40) trackPreferencesRestored = true
            return
        }
        val prefs = getSharedPreferences("mpm_settings", MODE_PRIVATE)
        if (prefs.getBoolean("remember_tracks", true)) for (type in listOf("audio", "sub")) {
            val saved = prefs.getString(mediaTrackKey(type), null) ?: continue
            if (type == "sub" && saved == "__off__") {
                MpmEngine.setPropertyInt("sid", -1)
                continue
            }
            val available = readTracks(type)
            val match = available.firstOrNull { it.signature == saved }
                ?: available.firstOrNull { it.id.toString() == prefs.getString(mediaTrackKey(type) + ":id", null) }
            if (match != null) MpmEngine.setPropertyInt(if (type == "audio") "aid" else "sid", match.id)
        }
        val delay = prefs.getFloat("subtitle-delay:${mediaUri}", Float.NaN)
        val scale = prefs.getFloat("subtitle-scale:${mediaUri}", Float.NaN)
        val position = prefs.getInt("subtitle-position:${mediaUri}", -1)
        if (!delay.isNaN()) MpmEngine.setPropertyDouble("sub-delay", delay.toDouble())
        if (!scale.isNaN()) MpmEngine.setPropertyDouble("sub-scale", scale.toDouble())
        if (position >= 0) MpmEngine.setPropertyInt("sub-pos", position)
        trackPreferencesRestored = true
    }

    private fun saveTrackPreference(type: String, id: Int) {
        val prefs = getSharedPreferences("mpm_settings", MODE_PRIVATE)
        if (!prefs.getBoolean("remember_tracks", true)) return
        if (type == "sub" && id < 0) {
            prefs.edit().putString(mediaTrackKey(type), "__off__").apply()
            return
        }
        val track = readTracks(type).firstOrNull { it.id == id } ?: return
        prefs.edit().putString(mediaTrackKey(type), track.signature)
            .putString(mediaTrackKey(type) + ":id", id.toString()).apply()
    }

    private fun showTracks(kind: String) {
        if (!initialized || !::playerRoot.isInitialized) return
        closeTrackOverlay()
        val audio = kind == "audio"
        val tracks = readTracks(kind)
        val overlay = FrameLayout(this).apply {
            setBackgroundColor(0x99000000.toInt())
            setOnClickListener { closeTrackOverlay() }
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(20), dp(22), dp(14))
            background = android.graphics.drawable.GradientDrawable().apply { setColor(0xF216171A.toInt()); cornerRadius = dp(24).toFloat(); setStroke(dp(1), 0xFF34383F.toInt()) }
            isClickable = true
            setOnClickListener { }
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val heading = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        heading.addView(TextView(this).apply {
            text = if (audio) "Audio" else "Subtítulos"
            textSize = 20f; letterSpacing = 0.01f
            typeface = android.graphics.Typeface.create("sans-serif-medium", 0)
            setTextColor(0xFFFFFFFF.toInt())
        })
        heading.addView(TextView(this).apply {
            text = if (audio) "Selecciona una pista de sonido" else "Pistas, sincronización y apariencia"
            textSize = 10f; setTextColor(0xFF969696.toInt()); setPadding(0, dp(3), 0, 0)
        })
        header.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(TextView(this).apply {
            text = "×"; textSize = 25f; gravity = Gravity.CENTER
            setTextColor(0xFFBDBDBD.toInt()); setPadding(dp(12), dp(4), dp(4), dp(4))
            setOnClickListener { closeTrackOverlay() }
        })
        panel.addView(header)
        panel.addView(View(this).apply { setBackgroundColor(0xFF3A3A3A.toInt()) },
            LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(14); bottomMargin = dp(4) })

        // Track list and ALL subtitle controls share one scroll container.
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun section(text: String) {
            body.addView(TextView(this).apply {
                this.text = text; textSize = 9f; letterSpacing = 0.15f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(0xFF969696.toInt()); setPadding(0, dp(16), 0, dp(7))
            })
        }
        fun addTrackRow(track: PlayerTrack) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(2), dp(12), dp(3), dp(12)); isClickable = true; isFocusable = true
                background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x22FFFFFF), null, null)
            }
            val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            labels.addView(TextView(this).apply {
                text = track.title; textSize = 13f; maxLines = 2
                typeface = android.graphics.Typeface.create("sans-serif",
                    if (track.selected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                setTextColor(if (track.selected) 0xFFFFFFFF.toInt() else 0xFFE0E0E0.toInt())
            })
            if (track.detail.isNotBlank()) labels.addView(TextView(this).apply {
                text = track.detail; textSize = 9f; setTextColor(0xFF929292.toInt())
                setPadding(0, dp(3), 0, 0)
            })
            row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(TextView(this).apply {
                text = if (track.selected) "●" else "○"; textSize = 13f
                setTextColor(if (track.selected) -1 else 0xFF777777.toInt())
                setPadding(dp(10), 0, dp(3), 0)
            })
            row.setOnClickListener {
                MpmEngine.setPropertyInt(if (audio) "aid" else "sid", track.id)
                saveTrackPreference(kind, track.id)
                closeTrackOverlay()
            }
            body.addView(row)
            body.addView(View(this).apply { setBackgroundColor(0xFF292929.toInt()) },
                LinearLayout.LayoutParams(-1, dp(1)))
        }
        section(if (audio) "PISTAS DE AUDIO" else "PISTAS DISPONIBLES")
        if (!audio) {
            val disabled = MpmEngine.getPropertyInt("sid") == -1
            addTrackRow(PlayerTrack(-1, "Desactivar subtítulos", "No mostrar ninguna pista", "__off__", disabled))
        }
        if (tracks.isEmpty()) body.addView(TextView(this).apply {
            text = "No hay pistas de ${if (audio) "audio" else "subtítulos"} integradas en este archivo."
            textSize = 11f; setTextColor(0xFFAAAAAA.toInt()); setPadding(0, dp(12), 0, dp(12))
        })
        tracks.forEach { addTrackRow(it) }

        if (!audio) {
            val prefs = getSharedPreferences("mpm_settings", MODE_PRIVATE)
            section("SINCRONIZACIÓN")
            fun adjustment(title: String, key: String, step: Double, min: Double, max: Double,
                           suffix: String, multiplier: Double, initial: Double) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(4), 0, dp(4))
                }
                row.addView(TextView(this).apply {
                    text = title; textSize = 12f; setTextColor(0xFFE0E0E0.toInt())
                }, LinearLayout.LayoutParams(0, dp(40), 1f))
                val value = TextView(this).apply {
                    text = String.format(Locale.US, if (suffix == " s") "%.1f%s" else "%.0f%s", initial * multiplier, suffix)
                    textSize = 11f; gravity = Gravity.CENTER; minWidth = dp(65); setTextColor(-1)
                }
                fun change(direction: Int) {
                    val next = ((MpmEngine.getPropertyDouble(key) ?: initial) + step * direction).coerceIn(min, max)
                    MpmEngine.setPropertyDouble(key, next)
                    value.text = String.format(Locale.US, if (suffix == " s") "%.1f%s" else "%.0f%s", next * multiplier, suffix)
                    when (key) {
                        "sub-delay" -> prefs.edit().putFloat("subtitle-delay:${mediaUri}", next.toFloat()).apply()
                        "sub-scale" -> prefs.edit().putFloat("subtitle-scale:${mediaUri}", next.toFloat()).apply()
                    }
                }
                row.addView(TextView(this).apply {
                    text = "−"; textSize = 21f; gravity = Gravity.CENTER; setTextColor(-1)
                    setPadding(dp(12), 0, dp(12), 0); setOnClickListener { change(-1) }
                })
                row.addView(value)
                row.addView(TextView(this).apply {
                    text = "+"; textSize = 21f; gravity = Gravity.CENTER; setTextColor(-1)
                    setPadding(dp(12), 0, dp(3), 0); setOnClickListener { change(1) }
                })
                body.addView(row)
            }
            adjustment("Retraso / adelanto", "sub-delay", 0.1, -10.0, 10.0, " s", 1.0,
                MpmEngine.getPropertyDouble("sub-delay") ?: 0.0)
            section("APARIENCIA")
            adjustment("Tamaño del subtítulo", "sub-scale", 0.05, 0.5, 2.0, "%", 100.0,
                MpmEngine.getPropertyDouble("sub-scale") ?: 1.0)
            val posRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(4))
            }
            posRow.addView(TextView(this).apply {
                text = "Posición vertical"; textSize = 12f; setTextColor(0xFFE0E0E0.toInt())
            }, LinearLayout.LayoutParams(0, dp(40), 1f))
            val posValue = TextView(this).apply {
                text = "${MpmEngine.getPropertyInt("sub-pos") ?: 100}%"
                textSize = 11f; gravity = Gravity.CENTER; minWidth = dp(65); setTextColor(-1)
            }
            fun changePosition(direction: Int) {
                val next = ((MpmEngine.getPropertyInt("sub-pos") ?: 100) + direction * 2).coerceIn(0, 100)
                MpmEngine.setPropertyInt("sub-pos", next)
                prefs.edit().putInt("subtitle-position:${mediaUri}", next).apply()
                posValue.text = "$next%"
            }
            posRow.addView(TextView(this).apply {
                text = "−"; textSize = 21f; gravity = Gravity.CENTER; setTextColor(-1)
                setPadding(dp(12), 0, dp(12), 0); setOnClickListener { changePosition(-1) }
            })
            posRow.addView(posValue)
            posRow.addView(TextView(this).apply {
                text = "+"; textSize = 21f; gravity = Gravity.CENTER; setTextColor(-1)
                setPadding(dp(12), 0, dp(3), 0); setOnClickListener { changePosition(1) }
            })
            body.addView(posRow)
            body.addView(TextView(this).apply {
                text = "ASS/SSA conserva las fuentes, colores, contornos, carteles, karaoke y posiciones del anime. El tamaño general puede alterar su escala."
                textSize = 10f; setLineSpacing(dp(3).toFloat(), 1f)
                setTextColor(0xFF929292.toInt()); setPadding(0, dp(8), 0, dp(8))
            })
            body.addView(TextView(this).apply {
                text = "＋  CARGAR ARCHIVO DE SUBTÍTULOS"
                textSize = 11f; letterSpacing = 0.05f; setTextColor(-1)
                setPadding(0, dp(15), 0, dp(15)); isClickable = true; isFocusable = true
                setOnClickListener {
                    closeTrackOverlay()
                    val pick = android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(android.content.Intent.CATEGORY_OPENABLE); type = "*/*"
                    }
                    startActivityForResult(pick, REQUEST_EXTERNAL_SUBTITLE)
                }
            })
            body.addView(TextView(this).apply {
                text = "RESTABLECER AJUSTES DE SUBTÍTULOS"
                textSize = 10f; letterSpacing = 0.06f; setTextColor(0xFFBDBDBD.toInt())
                setPadding(0, dp(10), 0, dp(14))
                setOnClickListener {
                    MpmEngine.setPropertyDouble("sub-delay", 0.0)
                    MpmEngine.setPropertyDouble("sub-scale", 1.0)
                    MpmEngine.setPropertyInt("sub-pos", 100)
                    prefs.edit().remove("subtitle-delay:${mediaUri}")
                        .remove("subtitle-scale:${mediaUri}")
                        .remove("subtitle-position:${mediaUri}").apply()
                    closeTrackOverlay(); showTracks("sub")
                }
            })
        }

        val scroll = android.widget.ScrollView(this).apply {
            isFillViewport = false; overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = true
            addView(body, android.widget.FrameLayout.LayoutParams(-1, -2))
        }
        val landscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val screenHeight = resources.displayMetrics.heightPixels
        val scrollHeight = (screenHeight * (if (landscape) 0.66f else 0.58f)).toInt()
        panel.addView(scroll, LinearLayout.LayoutParams(-1, scrollHeight.coerceAtLeast(dp(150))))
        panel.addView(TextView(this).apply {
            text = "CERRAR"; textSize = 10f; letterSpacing = 0.16f; gravity = Gravity.CENTER
            setTextColor(0xFFAAAAAA.toInt()); setPadding(0, dp(12), 0, dp(3))
            setOnClickListener { closeTrackOverlay() }
        })
        val params = FrameLayout.LayoutParams(if (landscape) dp(430) else -1, -2,
            if (landscape) Gravity.END or Gravity.CENTER_VERTICAL else Gravity.BOTTOM)
        if (landscape) params.setMargins(0, dp(12), dp(12), dp(12))
        else params.setMargins(dp(8), 0, dp(8), dp(8))
        overlay.addView(panel, params)
        playerRoot.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        trackOverlay = overlay
    }

    private fun closeTrackOverlay() {
        trackOverlay?.let { if (::playerRoot.isInitialized) playerRoot.removeView(it) }
        trackOverlay = null
    }

    @Deprecated("Deprecated API retained for minSdk 30")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_EXTERNAL_SUBTITLE && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try { contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            catch (_: Exception) { }
            try {
                MpmEngine.addSubtitleUri(this, uri)
                handler.postDelayed({ if (!isFinishing) showTracks("sub") }, 400)
            } catch (error: Exception) {
                showPlayerError("No se pudo cargar el subtítulo: " + (error.message ?: error.javaClass.simpleName))
            }
        }
    }


    private fun resolveMediaTitle(): String {
        var name: String? = null
        try {
            contentResolver.query(mediaUri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (i >= 0) name = c.getString(i)
                }
            }
        } catch (_: Exception) { }
        if (name.isNullOrBlank()) name = mediaUri.lastPathSegment?.substringAfterLast('/')?.takeUnless { v -> v.all { it.isDigit() } }
        return name?.substringBeforeLast('.', name ?: "")?.takeIf { it.isNotBlank() } ?: "MPM Player"
    }

    private fun recordPlaybackHistory() {
        val prefs = getSharedPreferences("mpm_settings", MODE_PRIVATE)
        val old = prefs.getString("library_history", "").orEmpty().split("\n").filter { it.isNotBlank() && it != mediaUri.toString() }
        prefs.edit().putString("library_history", (listOf(mediaUri.toString()) + old).take(100).joinToString("\n")).apply()
    }

    private fun isFavorite(): Boolean = getSharedPreferences("mpm_settings", MODE_PRIVATE)
        .getString("library_favorites", "").orEmpty().split("\n").contains(mediaUri.toString())

    private fun toggleFavorite() {
        val prefs = getSharedPreferences("mpm_settings", MODE_PRIVATE)
        val items = prefs.getString("library_favorites", "").orEmpty().split("\n").filter { it.isNotBlank() }.toMutableList()
        val added = if (items.remove(mediaUri.toString())) false else { items.add(0, mediaUri.toString()); true }
        prefs.edit().putString("library_favorites", items.joinToString("\n")).apply()
        android.widget.Toast.makeText(this, if (added) "Añadido a Favoritos" else "Quitado de Favoritos", android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun showPlayerMenu() {
        val items = arrayOf("Reproducción", "Audio", "Subtítulos", "Vídeo", "Interfaz",
            "Información del archivo", if (isFavorite()) "Quitar de Favoritos" else "Añadir a Favoritos",
            "Marcadores", "Capítulos", "Configuración general", "Salir")
        MaterialAlertDialogBuilder(this).setTitle("MPM Player").setItems(items) { _, which ->
            when (which) {
                0 -> showPlaybackTools()
                1 -> showAudioTools()
                2 -> showSubtitleTools()
                3 -> showVideoTools()
                4 -> showInterfaceTools()
                5 -> showMediaInfo()
                6 -> toggleFavorite()
                7 -> showBookmarks()
                8 -> showChapters()
                9 -> startActivity(android.content.Intent(this, SettingsActivity::class.java))
                10 -> finish()
            }
        }.show()
    }

    private fun showDecoderMode() {
        val prefs = getSharedPreferences("mpm_settings", MODE_PRIVATE)
        val modes = arrayOf("Automático (recomendado)", "Hardware", "Software")
        val values = arrayOf("auto-safe", "mediacodec-copy", "no")
        val current = prefs.getString("decoder_mode", if (prefs.getBoolean("hwdec", true)) "auto-safe" else "no") ?: "auto-safe"
        val selected = values.indexOf(current).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle("Decodificación de vídeo")
            .setSingleChoiceItems(modes, selected) { dialog, which ->
                val mode = values[which]
                prefs.edit().putString("decoder_mode", mode).putBoolean("hwdec", mode != "no").apply()
                try {
                    MpmEngine.setPropertyString("hwdec", mode)
                    android.widget.Toast.makeText(
                        this,
                        if (mode == "auto-safe") "Decodificación automática activada"
                        else if (mode == "no") "Decodificación por software seleccionada"
                        else "Decodificación por hardware seleccionada",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                } catch (error: Exception) {
                    android.widget.Toast.makeText(this, "Se aplicará al abrir el siguiente vídeo", android.widget.Toast.LENGTH_SHORT).show()
                }
                dialog.dismiss()
            }
            .setNegativeButton("Cerrar", null)
            .show()
    }


    private fun showChapters() {
        val count = MpmEngine.getPropertyInt("chapter-list/count") ?: 0
        if (count <= 0) {
            MaterialAlertDialogBuilder(this).setTitle("CAPÍTULOS")
                .setMessage("Este archivo no contiene capítulos detectables.")
                .setPositiveButton("Aceptar", null).show()
            return
        }
        val chapters = (0 until count).mapNotNull { chapterIndex ->
            val start = MpmEngine.getPropertyDouble("chapter-list/$chapterIndex/time") ?: return@mapNotNull null
            val label = MpmEngine.getPropertyString("chapter-list/$chapterIndex/title")
                ?.takeIf { it.isNotBlank() } ?: "Capítulo " + (chapterIndex + 1)
            Triple(chapterIndex, start, label)
        }
        MaterialAlertDialogBuilder(this).setTitle("CAPÍTULOS")
            .setItems(chapters.map { (chapterIndex, chapterTime, chapterTitle) -> (chapterIndex + 1).toString() + ". " + chapterTitle + "  ·  " + time(chapterTime) }.toTypedArray()) { _, which ->
                chapters.getOrNull(which)?.let { MpmEngine.command(arrayOf("seek", it.second.toString(), "absolute")) }
            }.setNegativeButton("Cerrar", null).show()
    }

    private fun showBookmarks() {
        val prefs = getSharedPreferences("mpm_settings", MODE_PRIVATE)
        val key = "bookmarks:${mediaUri}"
        fun readBookmarks(): MutableList<Int> = prefs.getString(key, "").orEmpty()
            .split("\n").mapNotNull { it.toIntOrNull() }.filter { it >= 0 }.toMutableList()
        val saved = readBookmarks()
        val labels = saved.mapIndexed { index, seconds -> "${time(seconds.toDouble())}  ·  Marcador ${index + 1}" }.toTypedArray()
        val builder = MaterialAlertDialogBuilder(this).setTitle("MARCADORES")
        if (labels.isEmpty()) {
            builder.setMessage("Todavía no hay marcadores para este archivo.")
        } else {
            builder.setItems(labels) { _, which ->
                val target = saved.getOrNull(which) ?: return@setItems
                MpmEngine.command(arrayOf("seek", target.toString(), "absolute"))
            }
        }
        builder.setPositiveButton("Añadir aquí") { _, _ ->
            val current = (MpmEngine.getPropertyDouble("time-pos") ?: 0.0).toInt().coerceAtLeast(0)
            val updated = readBookmarks()
            if (updated.none { kotlin.math.abs(it - current) < 3 }) updated.add(current)
            prefs.edit().putString(key, updated.sorted().joinToString("\n")).apply()
            android.widget.Toast.makeText(this, "Marcador guardado en ${time(current.toDouble())}", android.widget.Toast.LENGTH_SHORT).show()
        }
        if (saved.isNotEmpty()) {
            builder.setNeutralButton("Borrar todos") { _, _ ->
                prefs.edit().remove(key).apply()
                android.widget.Toast.makeText(this, "Marcadores eliminados", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        builder.setNegativeButton("Cerrar", null).show()
    }

    private fun showMediaInfo() {
        fun prop(name: String, fallback: String = "—"): String =
            MpmEngine.getPropertyString(name)?.takeIf { it.isNotBlank() && it != "N/A" } ?: fallback
        val width = MpmEngine.getPropertyInt("video-params/w") ?: MpmEngine.getPropertyInt("width") ?: 0
        val height = MpmEngine.getPropertyInt("video-params/h") ?: MpmEngine.getPropertyInt("height") ?: 0
        val fps = MpmEngine.getPropertyDouble("container-fps") ?: MpmEngine.getPropertyDouble("estimated-vf-fps")
        val size = MpmEngine.getPropertyInt("file-size") ?: 0
        val sampleRate = MpmEngine.getPropertyInt("audio-params/samplerate") ?: 0
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(12), dp(15), dp(14))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xFF090909.toInt())
                cornerRadius = dp(14).toFloat()
            }
        }
        val scroll = android.widget.ScrollView(this).apply {
            isFillViewport = true
            addView(root)
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
        }
        val dialog = android.app.Dialog(this)
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(TextView(this).apply {
            text = resolveMediaTitle()
            textSize = 16f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setTextColor(0xFFFFFFFF.toInt())
        }, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(TextView(this).apply {
            text = "✕"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(0xFFBBBBBB.toInt())
            setPadding(dp(12), dp(3), dp(2), dp(3))
            setOnClickListener { dialog.dismiss() }
        })
        root.addView(header)
        root.addView(TextView(this).apply {
            text = "libmpv  ·  Información del archivo"
            textSize = 10f
            setTextColor(0xFF888888.toInt())
            setPadding(0, dp(2), 0, dp(9))
        })
        fun addSection(title: String, values: List<Pair<String, String>>) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), dp(8), dp(10), dp(7))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(0xFF171717.toInt())
                    cornerRadius = dp(9).toFloat()
                }
            }
            card.addView(TextView(this).apply {
                text = title.uppercase(Locale.getDefault())
                textSize = 9f
                letterSpacing = 0.09f
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                setTextColor(0xFFBDBDBD.toInt())
                setPadding(0, 0, 0, dp(5))
            })
            val grid = android.widget.GridLayout(this).apply { columnCount = 2 }
            values.forEach { (label, value) ->
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(2), dp(3), dp(5), dp(4))
                }
                cell.addView(TextView(this).apply {
                    text = label
                    textSize = 9f
                    setTextColor(0xFF888888.toInt())
                    maxLines = 1
                })
                cell.addView(TextView(this).apply {
                    text = value
                    textSize = 12f
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                    setTextColor(0xFFF0F0F0.toInt())
                    setPadding(0, dp(1), 0, 0)
                })
                grid.addView(cell)
            }
            card.addView(grid)
            root.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        }
        addSection("Vídeo", listOf(
            "Códec" to prop("video-codec"),
            "Resolución" to if (width > 0 && height > 0) "$width × $height" else "—",
            "FPS" to (fps?.let { String.format(Locale.US, "%.2f", it) } ?: "—"),
            "Decodificador" to prop("hwdec-current", "Automático")
        ))
        addSection("Audio", listOf(
            "Códec" to prop("audio-codec"),
            "Canales" to prop("audio-params/channel-count"),
            "Muestreo" to if (sampleRate > 0) "${sampleRate / 1000} kHz" else "—",
            "Idioma" to prop("current-tracks/audio/lang")
        ))
        addSection("Subtítulos y archivo", listOf(
            "Subtítulo" to prop("current-tracks/sub/lang", "Desactivado"),
            "Formato" to prop("file-format", prop("demuxer")),
            "Tamaño" to if (size > 0) String.format(Locale.US, "%.0f MB", size / 1048576.0) else "—",
            "Pista" to prop("sid")
        ))
        dialog.setContentView(scroll)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.show()
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.94).toInt(), (resources.displayMetrics.heightPixels * 0.78).toInt())
    }

    private fun showPlaybackTools() {
        val items = arrayOf("Velocidad", "Repetición A-B", "Repetir archivo", "Temporizador", "Reanudar al abrir", "Capturar fotograma")
        MaterialAlertDialogBuilder(this).setTitle("REPRODUCCIÓN").setItems(items) { _, which ->
            when (which) {
                0 -> showPlaybackSpeed()
                1 -> {
                    val now = MpmEngine.getPropertyDouble("time-pos") ?: 0.0
                    if (abLoopStart == null) {
                        abLoopStart = now
                        MpmEngine.command(arrayOf("set", "ab-loop-a", now.toString()))
                        android.widget.Toast.makeText(this, "Punto A guardado. Pulsa otra vez para marcar B.", android.widget.Toast.LENGTH_LONG).show()
                    } else if (now > (abLoopStart ?: 0.0) + 0.5) {
                        MpmEngine.command(arrayOf("set", "ab-loop-b", now.toString()))
                        android.widget.Toast.makeText(this, "Repetición A-B activada.", android.widget.Toast.LENGTH_SHORT).show()
                    } else {
                        MpmEngine.command(arrayOf("set", "ab-loop-a", "no"))
                        MpmEngine.command(arrayOf("set", "ab-loop-b", "no"))
                        abLoopStart = null
                    }
                }
                2 -> {
                    val enabled = MpmEngine.getPropertyString("loop-file") == "inf"
                    MpmEngine.setPropertyString("loop-file", if (enabled) "no" else "inf")
                    android.widget.Toast.makeText(this, if (enabled) "Repetición desactivada" else "Repetir archivo activado", android.widget.Toast.LENGTH_SHORT).show()
                }
                3 -> showSleepTimer()
                4 -> {
                    val prefs = getSharedPreferences("mpm_settings", MODE_PRIVATE)
                    val enabled = !prefs.getBoolean("resume", true)
                    prefs.edit().putBoolean("resume", enabled).apply()
                    android.widget.Toast.makeText(this, if (enabled) "Reanudar activado" else "Reanudar desactivado", android.widget.Toast.LENGTH_SHORT).show()
                }
                5 -> captureFrame()
            }
        }.show()
    }

    private fun showSleepTimer() {
        val mins = intArrayOf(0, 15, 30, 45, 60, 90)
        MaterialAlertDialogBuilder(this).setTitle("Pausar reproducción después de")
            .setItems(arrayOf("Desactivar", "15 minutos", "30 minutos", "45 minutos", "60 minutos", "90 minutos")) { _, which ->
                sleepTimer?.let { handler.removeCallbacks(it) }
                sleepTimer = null
                if (mins[which] > 0) {
                    val task = Runnable {
                        if (initialized) MpmEngine.setPropertyBoolean("pause", true)
                        android.widget.Toast.makeText(this, "Temporizador: reproducción pausada", android.widget.Toast.LENGTH_LONG).show()
                    }
                    sleepTimer = task
                    handler.postDelayed(task, mins[which] * 60000L)
                }
            }.show()
    }

    private fun captureFrame() {
        if (!initialized || isFinishing || isDestroyed) return
        val stamp = System.currentTimeMillis()

        // Show a screen-sized preview immediately. PixelCopy reads the displayed
        // SurfaceView asynchronously and does not issue pause/seek commands to mpv.
        if (surface.width > 0 && surface.height > 0) {
            val previewBitmap = try {
                android.graphics.Bitmap.createBitmap(
                    surface.width.coerceAtMost(960),
                    surface.height.coerceAtMost(540),
                    android.graphics.Bitmap.Config.ARGB_8888
                )
            } catch (_: Exception) { null }
            if (previewBitmap != null) {
                try {
                    PixelCopy.request(surface, previewBitmap, { result ->
                        if (result == PixelCopy.SUCCESS && !isFinishing && !isDestroyed) {
                            showCapturePreview(null, previewBitmap)
                        } else {
                            previewBitmap.recycle()
                        }
                    }, handler)
                } catch (_: Exception) {
                    previewBitmap.recycle()
                }
            }
        }

        captureExecutor.execute {
            val tempFile = java.io.File(cacheDir, "mpm-capture-$stamp.png")
            try {
                if (tempFile.exists()) tempFile.delete()
                if (!initialized || isFinishing || isDestroyed) return@execute

                // mpv_command_async queues the screenshot on mpv's core thread;
                // the GL render thread is not held while the full-resolution PNG is encoded.
                MpmEngine.commandAsync(arrayOf("screenshot-to-file", tempFile.absolutePath, "video"))

                // screenshot-to-file completes asynchronously. Wait for a stable,
                // non-empty file on this worker only; never block playback/UI.
                var previousLength = -1L
                var stableChecks = 0
                val deadline = System.currentTimeMillis() + 10000L
                while (System.currentTimeMillis() < deadline) {
                    if (!initialized || isFinishing || isDestroyed) return@execute
                    val length = if (tempFile.isFile) tempFile.length() else 0L
                    if (length > 0L && length == previousLength) stableChecks++ else stableChecks = 0
                    if (stableChecks >= 3) break
                    previousLength = length
                    Thread.sleep(90L)
                }
                if (!tempFile.isFile || tempFile.length() <= 0L || stableChecks < 3) {
                    throw IllegalStateException("La captura no terminó de guardarse")
                }

                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, "MPM-$stamp.png")
                    put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("No se pudo crear el archivo en Descargas")
                try {
                    contentResolver.openOutputStream(uri, "w")?.use { output ->
                        tempFile.inputStream().use { input -> input.copyTo(output) }
                    } ?: throw IllegalStateException("No se pudo escribir la captura")
                    val previewOptions = android.graphics.BitmapFactory.Options().apply {
                        inSampleSize = 4
                        inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
                    }
                    val thumbnail = android.graphics.BitmapFactory.decodeFile(tempFile.absolutePath, previewOptions)
                    val completed = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                    contentResolver.update(uri, completed, null, null)
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) showCapturePreview(uri, thumbnail)
                        else thumbnail?.recycle()
                    }
                } catch (error: Exception) {
                    contentResolver.delete(uri, null, null)
                    throw error
                }
            } catch (error: Exception) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        android.widget.Toast.makeText(this, "No se pudo guardar la captura: ${error.message}", android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            } finally {
                tempFile.delete()
            }
        }
    }

    private fun showCapturePreview(uri: Uri?, thumbnail: android.graphics.Bitmap?) {
        val preview = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(14), dp(8))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xEE17191D.toInt())
                setStroke(dp(1), 0xFF42464D.toInt())
                cornerRadius = dp(12).toFloat()
            }
            elevation = dp(10).toFloat()
            isClickable = uri != null
            setOnClickListener {
                val savedUri = uri ?: return@setOnClickListener
                try {
                    val view = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(savedUri, "image/png")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(view)
                } catch (_: Exception) { }
            }
        }
        val thumb = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = "Vista previa de la captura"
            setImageBitmap(thumbnail)
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(7).toFloat() }
            clipToOutline = true
        }
        preview.addView(thumb, LinearLayout.LayoutParams(dp(104), dp(64)))
        val label = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, 0, 0)
            addView(TextView(this@PlayerActivity).apply {
                text = if (uri == null) "Capturando…" else "Captura guardada"
                textSize = 12f
                setTextColor(0xFFF4F4F4.toInt())
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            })
            addView(TextView(this@PlayerActivity).apply {
                text = if (uri == null) "Vista previa · Guardando original" else "Toca para ver · Descargas"
                textSize = 10f
                setTextColor(0xFFB0B4BA.toInt())
                setPadding(0, dp(3), 0, 0)
            })
        }
        preview.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
        val params = FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply {
            setMargins(dp(14), 0, dp(14), dp(30))
        }
        val old = playerRoot.findViewWithTag<View>("mpm_capture_preview")
        if (old != null) playerRoot.removeView(old)
        preview.tag = "mpm_capture_preview"
        playerRoot.addView(preview, params)
        handler.postDelayed({
            if (!isFinishing && !isDestroyed && preview.parent === playerRoot) {
                preview.animate().alpha(0f).setDuration(220).withEndAction { playerRoot.removeView(preview) }.start()
            }
        }, 2600L)
    }

    /**
     * VLC-style continuous scrubbing: dispatch fast keyframe seeks while dragging,
     * coalesce intermediate positions, and keep native seek calls off the UI thread.
     * The exact seek is queued after this worker when the finger is released.
     */
    private fun scheduleScrubSeek(seconds: Int) {
        synchronized(scrubSeekLock) {
            pendingScrubTarget = seconds.coerceAtLeast(0)
            if (scrubSeekWorkerRunning) return
            scrubSeekWorkerRunning = true
        }
        scrubSeekExecutor.execute { drainScrubSeeks() }
    }

    private fun drainScrubSeeks() {
        while (true) {
            val target = synchronized(scrubSeekLock) {
                if (!seeking || pendingScrubTarget == null || !initialized) {
                    pendingScrubTarget = null
                    scrubSeekWorkerRunning = false
                    null
                } else {
                    pendingScrubTarget.also { pendingScrubTarget = null }
                }
            } ?: return

            try {
                MpmEngine.command(arrayOf("seek", target.toString(), "absolute+keyframes"))
            } catch (error: Exception) {
                Log.w("MPMPlayer", "No se pudo actualizar el fotograma durante el desplazamiento", error)
            }

            // Slightly increase preview update frequency; stale targets are still coalesced.
            try {
                Thread.sleep(55L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                synchronized(scrubSeekLock) { scrubSeekWorkerRunning = false }
                return
            }
        }
    }

    private fun showEqualizer() {
        val frequencies = intArrayOf(60, 230, 910, 3600, 14000)
        val names = arrayOf("Graves · 60 Hz", "Bajos medios · 230 Hz", "Medios · 910 Hz", "Agudos medios · 3.6 kHz", "Agudos · 14 kHz")
        val prefs = getSharedPreferences("mpm_settings", MODE_PRIVATE)
        val gains = frequencies.indices.map { prefs.getInt("eq_band_${it}", 0).coerceIn(-12, 12) }.toMutableList()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        fun applyBands() {
            try {
                if (gains.all { it == 0 }) {
                    MpmEngine.command(arrayOf("af", "clr"))
                } else {
                    val filters = frequencies.indices.joinToString(",") { i ->
                        "equalizer=f=${frequencies[i]}:t=q:w=1:g=${gains[i]}"
                    }
                    MpmEngine.command(arrayOf("af", "set", filters))
                }
                prefs.edit().apply {
                    gains.forEachIndexed { i, gain -> putInt("eq_band_${i}", gain) }
                }.apply()
            } catch (error: Exception) {
                android.widget.Toast.makeText(this@PlayerActivity, "El ecualizador no está disponible: ${error.message}", android.widget.Toast.LENGTH_LONG).show()
            }
        }
        frequencies.indices.forEach { i ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(5), 0, dp(5))
            }
            val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            header.addView(TextView(this).apply {
                text = names[i]
                textSize = 11f
                setTextColor(0xFFEAEAEA.toInt())
            }, LinearLayout.LayoutParams(0, -2, 1f))
            val value = TextView(this).apply {
                text = "${gains[i]} dB"
                textSize = 11f
                setTextColor(0xFFFFFFFF.toInt())
            }
            header.addView(value)
            row.addView(header)
            row.addView(SeekBar(this).apply {
                max = 24
                progress = gains[i] + 12
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                        if (!fromUser) return
                        gains[i] = progress - 12
                        value.text = "${gains[i]} dB"
                        applyBands()
                    }
                    override fun onStartTrackingTouch(bar: SeekBar?) {}
                    override fun onStopTrackingTouch(bar: SeekBar?) {}
                })
            })
            layout.addView(row)
        }
        MaterialAlertDialogBuilder(this).setTitle("ECUALIZADOR · 5 BANDAS")
            .setView(layout)
            .setNeutralButton("Restablecer") { _, _ ->
                gains.indices.forEach { gains[it] = 0 }
                prefs.edit().apply { gains.indices.forEach { putInt("eq_band_${it}", 0) } }.apply()
                try { MpmEngine.command(arrayOf("af", "clr")) } catch (_: Exception) {}
            }
            .setPositiveButton("Listo", null)
            .show()
    }

    private fun showAudioTools() {
        val options = arrayOf("Ecualizador de 5 bandas", "Audio −0.1 s", "Audio +0.1 s", "Volumen máximo 125%", "Volumen máximo 150%", "Volumen máximo 200%", "Canales automáticos", "Estéreo", "5.1")
        MaterialAlertDialogBuilder(this).setTitle("AUDIO").setItems(options) { _, which ->
            when (which) {
                0 -> showEqualizer()
                1, 2 -> {
                    val current = MpmEngine.getPropertyDouble("audio-delay") ?: 0.0
                    val next = (current + if (which == 1) -0.1 else 0.1).coerceIn(-10.0, 10.0)
                    MpmEngine.setPropertyDouble("audio-delay", next)
                    android.widget.Toast.makeText(this, String.format(Locale.US, "Sincronización de audio: %.1f s", next), android.widget.Toast.LENGTH_SHORT).show()
                }
                3, 4, 5 -> {
                    val level = doubleArrayOf(125.0, 150.0, 200.0)[which - 3]
                    MpmEngine.command(arrayOf("set", "volume-max", level.toString()))
                    MpmEngine.setPropertyDouble("volume", level)
                    android.widget.Toast.makeText(this, "Volumen: " + level.toInt() + "%", android.widget.Toast.LENGTH_SHORT).show()
                }
                6 -> MpmEngine.setPropertyString("audio-channels", "auto")
                7 -> MpmEngine.setPropertyString("audio-channels", "stereo")
                8 -> MpmEngine.setPropertyString("audio-channels", "5.1")
            }
        }.show()
    }

    private fun showSubtitleTools() {
        MaterialAlertDialogBuilder(this).setTitle("SUBTÍTULOS")
            .setItems(arrayOf("Pistas y ajustes", "Fuente predeterminada", "Color blanco", "Color amarillo", "Contorno fino", "Contorno normal", "Contorno grueso")) { _, which ->
                when (which) {
                    0 -> showTracks("sub")
                    1 -> MpmEngine.setPropertyString("sub-font", "sans-serif")
                    2 -> MpmEngine.setPropertyString("sub-color", "#FFFFFF")
                    3 -> MpmEngine.setPropertyString("sub-color", "#FFFF00")
                    4, 5, 6 -> MpmEngine.setPropertyDouble("sub-border-size", doubleArrayOf(1.0, 2.0, 3.0)[which - 4])
                }
            }.show()
    }

    private fun showVideoTools() {
        MaterialAlertDialogBuilder(this).setTitle("VÍDEO")
            .setItems(arrayOf("Decodificación", "Brillo", "Contraste", "Saturación", "Relación de aspecto", "Rotación")) { _, which ->
                when (which) {
                    0 -> showDecoderMode()
                    1 -> showVideoAdjustment("Brillo", "brightness")
                    2 -> showVideoAdjustment("Contraste", "contrast")
                    3 -> showVideoAdjustment("Saturación", "saturation")
                    4 -> MaterialAlertDialogBuilder(this).setTitle("Relación de aspecto")
                        .setItems(arrayOf("Automático", "16:9", "4:3", "21:9")) { _, i ->
                            MpmEngine.setPropertyString("video-aspect-override", arrayOf("-1", "16:9", "4:3", "21:9")[i])
                        }.show()
                    5 -> MaterialAlertDialogBuilder(this).setTitle("Rotación")
                        .setItems(arrayOf("0°", "90°", "180°", "270°")) { _, i ->
                            MpmEngine.setPropertyInt("video-rotate", intArrayOf(0, 90, 180, 270)[i])
                        }.show()
                }
            }.show()
    }

    private fun showVideoAdjustment(label: String, property: String) {
        val initial = MpmEngine.getPropertyInt(property) ?: 0
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        val value = TextView(this).apply { text = initial.toString(); gravity = Gravity.CENTER }
        val slider = SeekBar(this).apply {
            max = 200
            progress = (initial + 100).coerceIn(0, 200)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val v = progress - 100
                    value.text = v.toString()
                    if (fromUser) MpmEngine.setPropertyInt(property, v)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) {}
            })
        }
        layout.addView(value); layout.addView(slider)
        MaterialAlertDialogBuilder(this).setTitle(label).setView(layout)
            .setPositiveButton("Restablecer") { _, _ -> MpmEngine.setPropertyInt(property, 0) }
            .setNegativeButton("Cerrar", null).show()
    }

    private fun showInterfaceTools() {
        val prefs = getSharedPreferences("mpm_settings", MODE_PRIVATE)
        val captureEnabled = prefs.getBoolean("show_capture_button", true)
        val doubleTapEnabled = prefs.getBoolean("gestures", true)
        val brightnessEnabled = prefs.getBoolean("brightness_gesture", true)
        val volumeEnabled = prefs.getBoolean("volume_gesture", true)
        val options = arrayOf(
            if (controlsLocked) "Desbloquear controles" else "Bloquear controles",
            "Mostrar controles",
            if (captureEnabled) "Ocultar botón de captura" else "Mostrar botón de captura",
            "Doble toque: " + if (doubleTapEnabled) "Activado" else "Desactivado",
            "Gesto de brillo: " + if (brightnessEnabled) "Activado" else "Desactivado",
            "Gesto de volumen: " + if (volumeEnabled) "Activado" else "Desactivado",
            "Intervalo de salto: " + prefs.getInt("seek_seconds", 10) + " s",
            "Pantalla completa",
            "Mantener pantalla encendida",
            "Imagen en imagen"
        )
        MaterialAlertDialogBuilder(this).setTitle("INTERFAZ").setItems(options) { _, which ->
            when (which) {
                0 -> {
                    controlsLocked = !controlsLocked
                    controls.visibility = if (controlsLocked) View.GONE else View.VISIBLE
                    play.visibility = if (controlsLocked) View.GONE else View.VISIBLE
                    title.visibility = if (controlsLocked) View.GONE else View.VISIBLE
                    captureButtonView?.visibility = if (!controlsLocked &&
                        getSharedPreferences("mpm_settings", MODE_PRIVATE).getBoolean("show_capture_button", true))
                        View.VISIBLE else View.GONE
                    android.widget.Toast.makeText(this, if (controlsLocked) "Controles bloqueados. Toca la pantalla para desbloquear." else "Controles desbloqueados", android.widget.Toast.LENGTH_SHORT).show()
                }
                1 -> {
                    controls.visibility = View.VISIBLE; play.visibility = View.VISIBLE; title.visibility = View.VISIBLE
                    captureButtonView?.visibility = if (captureEnabled && !controlsLocked) View.VISIBLE else View.GONE
                }
                2 -> {
                    val enabled = !captureEnabled
                    prefs.edit().putBoolean("show_capture_button", enabled).apply()
                    captureButtonView?.visibility = if (enabled && controls.visibility == View.VISIBLE && !controlsLocked)
                        View.VISIBLE else View.GONE
                }
                3 -> prefs.edit().putBoolean("gestures", !doubleTapEnabled).apply()
                4 -> prefs.edit().putBoolean("brightness_gesture", !brightnessEnabled).apply()
                5 -> prefs.edit().putBoolean("volume_gesture", !volumeEnabled).apply()
                6 -> {
                    val values = intArrayOf(5, 10, 15, 30, 60)
                    val current = prefs.getInt("seek_seconds", 10)
                    MaterialAlertDialogBuilder(this).setTitle("Intervalo de avance y retroceso")
                        .setSingleChoiceItems(arrayOf("5 segundos", "10 segundos", "15 segundos", "30 segundos", "60 segundos"),
                            values.indexOf(current).coerceAtLeast(0)) { dialog, selected ->
                            prefs.edit().putInt("seek_seconds", values[selected]).apply()
                            seekStepLabels.forEach { it.text = values[selected].toString() + " s" }
                            dialog.dismiss()
                        }.setNegativeButton("Cerrar", null).show()
                }
                7 -> requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                8 -> {
                    val enabled = !prefs.getBoolean("keep_screen", true)
                    prefs.edit().putBoolean("keep_screen", enabled).apply()
                    if (enabled) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                9 -> enterPlayerPictureInPicture()
            }
        }.show()
    }

    private fun showPlaybackSpeed() {
        val speeds = doubleArrayOf(0.25, 0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0, 2.5, 3.0, 4.0)
        val labels = speeds.map { "${it}×" }.toTypedArray()
        val current = MpmEngine.getPropertyDouble("speed") ?: 1.0
        val selected = speeds.indices.minByOrNull { kotlin.math.abs(speeds[it] - current) } ?: 3
        MaterialAlertDialogBuilder(this).setTitle("Velocidad")
            .setSingleChoiceItems(labels, selected) { dialog, which ->
                MpmEngine.setPropertyDouble("speed", speeds[which])
                dialog.dismiss()
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun label(value: String) = TextView(this).apply { text = value; setTextColor(-1); textSize = 11f; setPadding(dp(5), 0, dp(5), 0) }
    private fun button(text: String, action: () -> Unit) = Button(this).apply {
        this.text = text
        textSize = if (text == "Ⅱ" || text == "▶") 21f else 10f
        isAllCaps = false
        setTextColor(0xFFF4F4F4.toInt())
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        minHeight = 0
        minimumHeight = 0
        setPadding(dp(7), 0, dp(7), 0)
        setOnClickListener { action() }
    }
    private fun time(seconds: Double): String {
        val total = seconds.toLong().coerceAtLeast(0L)
        val hours = total / 3600L
        val minutes = (total % 3600L) / 60L
        val remainingSeconds = total % 60L
        return if (hours > 0L) String.format(Locale.US, "%d:%02d:%02d", hours, minutes, remainingSeconds)
        else String.format(Locale.US, "%02d:%02d", minutes, remainingSeconds)
    }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()


    private fun enterPlayerPictureInPicture() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            !packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            android.widget.Toast.makeText(this, "Este dispositivo no admite imagen en imagen.", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val width = MpmEngine.getPropertyInt("video-params/w") ?: 16
            val height = MpmEngine.getPropertyInt("video-params/h") ?: 9
            val safeWidth = width.coerceIn(1, 2400)
            val safeHeight = height.coerceIn(1, 2400)
            val ratio = if (safeWidth.toFloat() / safeHeight.toFloat() in 0.42f..2.39f)
                Rational(safeWidth, safeHeight) else Rational(16, 9)
            enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(ratio).build())
        } catch (error: Exception) {
            android.widget.Toast.makeText(this, "No se pudo activar imagen en imagen: ${error.message}", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (isInPictureInPictureMode) {
            pipControlsWereVisible = controls.visibility == View.VISIBLE
            closeTrackOverlay()
            controls.visibility = View.GONE
            topBarView?.visibility = View.GONE
            centerControlsView?.visibility = View.GONE
            captureButtonView?.visibility = View.GONE
        } else {
            controls.visibility = if (pipControlsWereVisible) View.VISIBLE else View.GONE
            topBarView?.visibility = if (pipControlsWereVisible) View.VISIBLE else View.GONE
            centerControlsView?.visibility = if (pipControlsWereVisible) View.VISIBLE else View.GONE
            val captureEnabled = getSharedPreferences("mpm_settings", MODE_PRIVATE)
                .getBoolean("show_capture_button", true)
            captureButtonView?.visibility = if (pipControlsWereVisible && captureEnabled) View.VISIBLE else View.GONE
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (getSharedPreferences("mpm_settings", MODE_PRIVATE).getBoolean("pip_auto", false)) {
            enterPlayerPictureInPicture()
        }
    }

    override fun onResume() {
        super.onResume()
        if (::surface.isInitialized) surface.onResume()
    }

    override fun onPause() {
        // Picture-in-Picture keeps the video surface visible while the Activity is
        // paused. Do not pause GLSurfaceView here: doing so freezes the last GL frame
        // (or leaves a partially black frame) while libmpv audio continues normally.
        // The GL renderer must keep drawing for the entire time the PiP window is visible.
        if (::surface.isInitialized && !isInPictureInPictureMode) {
            // Settings is a separate Activity. Keep the EGL/libmpv renderer alive across
            // that transition; tearing it down here can leave audio over a black surface.
            rendererReleaseConfirmed = surface.pauseSurface(isFinishing)
        } else if (::surface.isInitialized) {
            Log.i("MPMPlayer", "Se mantiene la superficie OpenGL activa durante PiP")
        }
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacks(updater)
        sleepTimer?.let { handler.removeCallbacks(it) }
        seeking = false
        synchronized(scrubSeekLock) { pendingScrubTarget = null }
        captureExecutor.shutdown()
        scrubSeekExecutor.shutdown()
        if (initialized) {
            try {
                val prefs = getSharedPreferences("mpm_settings", MODE_PRIVATE)
                if (prefs.getBoolean("resume", true)) {
                    val current = MpmEngine.getPropertyDouble("time-pos") ?: 0.0
                    if (current > 0.0) prefs.edit().putFloat("resume:${mediaUri}", current.toFloat()).apply()
                } else {
                    prefs.edit().remove("resume:${mediaUri}").apply()
                }
            } catch (_: Exception) {}
            if (rendererReleaseConfirmed) {
                try {
                    MpmEngine.destroy()
                    initialized = false
                } catch (error: Exception) {
                    // Do not force-free native GL state from the UI thread if GL cleanup failed.
                    Log.e("MPMPlayer", "No se destruyó libmpv porque la liberación del renderizador no fue segura", error)
                }
            } else {
                // A timed-out GL handoff is safer as a process-lifetime leak than a native use-after-free.
                Log.e("MPMPlayer", "Se conserva el motor nativo: no se confirmó la liberación en el hilo GL")
            }
        }
        super.onDestroy()
    }
}
