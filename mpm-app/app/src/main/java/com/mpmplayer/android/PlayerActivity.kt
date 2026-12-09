package com.mpmplayer.android

import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.app.Dialog
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.mpmplayer.android.engine.MpmEngine
import com.mpmplayer.android.engine.MpmVideoSurface
import java.util.Locale

class PlayerActivity : AppCompatActivity() {
    private lateinit var surface: MpmVideoSurface
    private lateinit var overlay: FrameLayout
    private lateinit var header: LinearLayout
    private lateinit var bottomPanel: LinearLayout
    private lateinit var title: TextView
    private lateinit var position: TextView
    private lateinit var duration: TextView
    private lateinit var seek: SeekBar
    private lateinit var play: TextView
    private var initialized = false
    private var seeking = false
    private var resumeApplied = false
    private var controlsVisible = true
    private val handler = Handler(Looper.getMainLooper())
    private val mediaUri: Uri by lazy { requireNotNull(intent.data) }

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
        if (preferences.getBoolean("keep_screen", true)) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        try {
            Log.i("MPMPlayer", "Abriendo archivo; esquema=${mediaUri.scheme}, tipo=${contentResolver.getType(mediaUri)}")
            initializeEngine()
            buildPlayerUi()
        } catch (error: Throwable) {
            Log.e("MPMPlayer", "Falló el inicio del reproductor", error)
            try { MpmEngine.destroy() } catch (cleanup: Throwable) {
                Log.e("MPMPlayer", "Falló la limpieza del motor tras el error de inicio", cleanup)
            }
            initialized = false
            showPlayerError("No se pudo iniciar el video. Detalle: ${error.message ?: error.javaClass.simpleName}")
        }
    }

    private fun buildPlayerUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        surface = MpmVideoSurface(this, onRendererError = { code ->
            showPlayerError("No se pudo iniciar el renderizador de video (código $code). Revisa el registro MPMPlayer.")
        }, onRendererReady = { runOnUiThread { startPlaybackAfterRendererReady() } })
        root.addView(surface, FrameLayout.LayoutParams(-1, -1))

        overlay = FrameLayout(this)
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(12))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xCC080808.toInt(), 0x00000000))
        }
        val back = textButton("‹", 31) { finish() }
        header.addView(back, LinearLayout.LayoutParams(dp(42), dp(42)))
        title = TextView(this).apply {
            setTextColor(0xFFF4F4F4.toInt()); textSize = 14f; maxLines = 1
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(dp(10), 0, dp(8), 0)
        }
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(textButton("⋮", 25) { showPlayerMenu() }, LinearLayout.LayoutParams(dp(42), dp(42)))
        overlay.addView(header, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        val center = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(0x33000000); cornerRadius = dp(48).toFloat() }
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        center.addView(textButton("−10", 15) {
            MpmEngine.command(arrayOf("seek", "-10", "relative"))
        }, LinearLayout.LayoutParams(dp(68), dp(58)))
        play = textButton("Ⅱ", 27) { MpmEngine.command(arrayOf("cycle", "pause")) }
        center.addView(play, LinearLayout.LayoutParams(dp(72), dp(58)))
        center.addView(textButton("+10", 15) {
            MpmEngine.command(arrayOf("seek", "10", "relative"))
        }, LinearLayout.LayoutParams(dp(68), dp(58)))
        overlay.addView(center, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        bottomPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(30), dp(18), dp(14))
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(0xF5080808.toInt(), 0x00000000))
        }
        val timeline = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        position = timeLabel("00:00")
        duration = timeLabel("00:00")
        seek = SeekBar(this).apply {
            max = 1
            progressTintList = android.content.res.ColorStateList.valueOf(0xFFF2F2F2.toInt())
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0x66FFFFFF)
            thumbTintList = android.content.res.ColorStateList.valueOf(0xFFFFFFFF.toInt())
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                    if (fromUser) position.text = time(value.toDouble())
                }
                override fun onStartTrackingTouch(bar: SeekBar?) { seeking = true }
                override fun onStopTrackingTouch(bar: SeekBar?) {
                    MpmEngine.command(arrayOf("seek", bar?.progress?.toString() ?: "0", "absolute"))
                    seeking = false
                }
            })
        }
        timeline.addView(position)
        timeline.addView(seek, LinearLayout.LayoutParams(0, dp(34), 1f))
        timeline.addView(duration)
        bottomPanel.addView(timeline)

        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        actions.addView(actionButton("♫", "AUDIO") { showTracks("audio") }, LinearLayout.LayoutParams(0, dp(48), 1f))
        actions.addView(actionButton("CC", "SUBTÍTULOS") { showTracks("sub") }, LinearLayout.LayoutParams(0, dp(48), 1f))
        actions.addView(actionButton("⋮", "MENÚ") { showPlayerMenu() }, LinearLayout.LayoutParams(0, dp(48), 1f))
        bottomPanel.addView(actions)
        val bottomLp = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)
        overlay.addView(bottomPanel, bottomLp)

        overlay.setOnClickListener { toggleControls() }
        surface.setOnClickListener { toggleControls() }
        title.text = mediaUri.lastPathSegment?.substringAfterLast('/') ?: "MPM Player"
        setContentView(root)
    }

    private fun toggleControls() {
        controlsVisible = !controlsVisible
        overlay.visibility = if (controlsVisible) View.VISIBLE else View.GONE
    }

    private var playbackStartRequested = false
    private var rendererReleaseConfirmed = true

    private fun startPlaybackAfterRendererReady() {
        if (playbackStartRequested || isFinishing || isDestroyed) return
        playbackStartRequested = true
        try {
            Log.i("MPMPlayer", "Renderizador listo; iniciando carga del archivo")
            MpmEngine.loadUri(this, mediaUri)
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
            AlertDialog.Builder(this).setTitle("MPM Player").setMessage(message)
                .setCancelable(false).setPositiveButton("Volver a la biblioteca") { _, _ -> finish() }.show()
        }
    }

    private fun initializeEngine() {
        MpmEngine.create(applicationContext)
        fun option(name: String, value: String) {
            val result = MpmEngine.setOptionString(name, value)
            check(result >= 0) { "No se pudo configurar libmpv ($name=$value): $result" }
        }
        option("config", "no")
        option("vo", "libmpv")
        option("opengl-es", "yes")
        option("hwdec", if (getSharedPreferences("mpm_settings", MODE_PRIVATE).getBoolean("hwdec", true)) "auto-safe" else "no")
        option("ao", "audiotrack")
        option("input-default-bindings", "no")
        option("osd-level", "0")
        option("keep-open", "yes")
        option("save-position-on-quit", "no")
        MpmEngine.init()
        initialized = true
    }

    private fun showTracks(kind: String) {
        if (!initialized) return
        val count = MpmEngine.getPropertyInt("track-list/count") ?: 0
        val tracks = mutableListOf<Pair<Int, String>>()
        for (i in 0 until count) {
            if (MpmEngine.getPropertyString("track-list/$i/type") != kind) continue
            val id = MpmEngine.getPropertyInt("track-list/$i/id") ?: continue
            val lang = MpmEngine.getPropertyString("track-list/$i/lang") ?: ""
            val name = MpmEngine.getPropertyString("track-list/$i/title") ?: ""
            val codec = MpmEngine.getPropertyString("track-list/$i/codec") ?: ""
            val channels = MpmEngine.getPropertyInt("track-list/$i/demux-channel-count")
            val default = MpmEngine.getPropertyBoolean("track-list/$i/default") == true
            val detail = listOf("Pista $id", lang, name, codec, channels?.let { "${it}ch" })
                .filter { it.isNotBlank() }.joinToString(" · ")
            tracks.add(id to if (default) "$detail  •  Predeterminada" else detail)
        }
        if (kind == "sub") tracks.add(0, -1 to "Desactivar subtítulos")
        showBottomSheet(if (kind == "audio") "Pista de audio" else "Subtítulos") { content ->
            if (tracks.isEmpty()) content.addView(panelMessage("No hay pistas disponibles"))
            tracks.forEach { (id, label) ->
                content.addView(panelRow(label, if (id == -1) "OFF" else "›") {
                    MpmEngine.setPropertyInt(if (kind == "audio") "aid" else "sid", id)
                })
            }
        }
    }

    private fun showPlayerMenu() {
        showBottomSheet("Menú del reproductor") { content ->
            content.addView(panelRow("Velocidad de reproducción", "1.0×") { showPlaybackSpeed() })
            content.addView(panelRow("Configuración", "›") {
                startActivity(android.content.Intent(this, SettingsActivity::class.java))
            })
            content.addView(panelRow("Orientación de pantalla", "›") {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            })
            content.addView(panelRow("Cerrar reproductor", "›") { finish() })
        }
    }

    private fun showPlaybackSpeed() {
        val speeds = doubleArrayOf(0.5, 0.75, 1.0, 1.25, 1.5, 2.0)
        val current = MpmEngine.getPropertyDouble("speed") ?: 1.0
        val selected = speeds.indices.minByOrNull { kotlin.math.abs(speeds[it] - current) } ?: 2
        showBottomSheet("Velocidad") { content ->
            speeds.forEachIndexed { index, speed ->
                val label = String.format(Locale.US, "%.2f×", speed).removeSuffix("0").removeSuffix(".")
                content.addView(panelRow(label, if (index == selected) "✓" else "") {
                    MpmEngine.setPropertyDouble("speed", speed)
                })
            }
        }
    }

    private fun showBottomSheet(titleText: String, build: (LinearLayout) -> Unit) {
        val dialog = Dialog(this)
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(22))
            background = GradientDrawable().apply {
                setColor(0xFF171717.toInt())
                cornerRadii = floatArrayOf(dp(18).toFloat(), dp(18).toFloat(), dp(18).toFloat(), dp(18).toFloat(), 0f, 0f, 0f, 0f)
            }
        }
        val grabber = View(this).apply {
            background = GradientDrawable().apply { setColor(0xFF777777.toInt()); cornerRadius = dp(3).toFloat() }
        }
        sheet.addView(grabber, LinearLayout.LayoutParams(dp(38), dp(4)).apply { gravity = Gravity.CENTER; bottomMargin = dp(16) })
        val heading = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        heading.addView(TextView(this).apply {
            text = titleText; textSize = 18f; setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        heading.addView(textButton("×", 25) { dialog.dismiss() }, LinearLayout.LayoutParams(dp(40), dp(40)))
        sheet.addView(heading)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, 0) }
        sheet.addView(body)
        build(body)
        dialog.setContentView(sheet)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.58f)
        }
        dialog.show()
        dialog.window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
    }

    private fun panelRow(label: String, trailing: String, action: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(14), dp(4), dp(14))
        isClickable = true; isFocusable = true
        addView(TextView(this@PlayerActivity).apply { text = label; textSize = 14f; setTextColor(0xFFF0F0F0.toInt()) },
            LinearLayout.LayoutParams(0, -2, 1f))
        addView(TextView(this@PlayerActivity).apply { text = trailing; textSize = 13f; setTextColor(0xFFAAAAAA.toInt()) })
        setOnClickListener { action() }
        val divider = View(this@PlayerActivity).apply { setBackgroundColor(0xFF303030.toInt()) }
        addView(divider, LinearLayout.LayoutParams(-1, dp(1)))
    }

    private fun panelMessage(value: String) = TextView(this).apply {
        text = value; textSize = 13f; setTextColor(0xFFAAAAAA.toInt()); setPadding(dp(4), dp(18), dp(4), dp(18))
    }

    private fun actionButton(symbol: String, label: String, action: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; isClickable = true; isFocusable = true
        addView(TextView(this@PlayerActivity).apply { text = symbol; textSize = 19f; gravity = Gravity.CENTER; setTextColor(Color.WHITE) })
        addView(TextView(this@PlayerActivity).apply {
            text = label; textSize = 9f; letterSpacing = 0.08f; gravity = Gravity.CENTER
            setTextColor(0xFFBDBDBD.toInt())
        })
        setOnClickListener { action() }
    }

    private fun textButton(value: String, size: Float, action: () -> Unit) = TextView(this).apply {
        text = value; textSize = size; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
        isClickable = true; isFocusable = true
        setOnClickListener { action() }
    }

    private fun timeLabel(value: String) = TextView(this).apply {
        text = value; setTextColor(0xFFE5E5E5.toInt()); textSize = 11f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(dp(3), 0, dp(3), 0)
    }

    private fun time(seconds: Double): String {
        val total = seconds.toInt().coerceAtLeast(0)
        return String.format(Locale.US, "%02d:%02d", total / 60, total % 60)
    }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onResume() {
        super.onResume()
        if (::surface.isInitialized) surface.onResume()
    }

    override fun onPause() {
        if (::surface.isInitialized) {
            rendererReleaseConfirmed = surface.releaseRendererBeforePause()
            surface.onPause()
        }
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacks(updater)
        if (initialized) {
            try {
                val prefs = getSharedPreferences("mpm_settings", MODE_PRIVATE)
                if (prefs.getBoolean("resume", true)) {
                    val current = MpmEngine.getPropertyDouble("time-pos") ?: 0.0
                    if (current > 0.0) prefs.edit().putFloat("resume:${mediaUri}", current.toFloat()).apply()
                } else prefs.edit().remove("resume:${mediaUri}").apply()
            } catch (_: Exception) {}
            if (rendererReleaseConfirmed) {
                try { MpmEngine.destroy(); initialized = false }
                catch (error: Exception) { Log.e("MPMPlayer", "No se destruyó libmpv porque la liberación del renderizador no fue segura", error) }
            } else Log.e("MPMPlayer", "Se conserva el motor nativo: no se confirmó la liberación en el hilo GL")
        }
        super.onDestroy()
    }
}
