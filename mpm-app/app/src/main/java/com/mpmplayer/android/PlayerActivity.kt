package com.mpmplayer.android

import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.util.Log
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.mpmplayer.android.engine.MpmEngine
import com.mpmplayer.android.engine.MpmVideoSurface
import java.util.Locale

class PlayerActivity : AppCompatActivity() {
    private lateinit var surface: MpmVideoSurface
    private lateinit var controls: LinearLayout
    private lateinit var title: TextView
    private lateinit var position: TextView
    private lateinit var duration: TextView
    private lateinit var seek: SeekBar
    private lateinit var play: Button
    private var initialized = false
    private var seeking = false
    private var resumeApplied = false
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
        surface = MpmVideoSurface(this, onRendererError = { code ->
            showPlayerError("No se pudo iniciar el renderizador de video (código $code). Revisa el registro MPMPlayer.")
        }, onRendererReady = {
            runOnUiThread { startPlaybackAfterRendererReady() }
        })
        root.addView(surface, FrameLayout.LayoutParams(-1, -1))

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
        fun skipControl(symbol: String, labelText: String, seconds: String) =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                addView(TextView(this@PlayerActivity).apply {
                    text = symbol
                    textSize = 34f
                    gravity = Gravity.CENTER
                    setTextColor(0xFFF5F5F5.toInt())
                    setShadowLayer(dp(5).toFloat(), 0f, 1f, 0x99000000.toInt())
                }, LinearLayout.LayoutParams(dp(58), dp(38)))
                addView(TextView(this@PlayerActivity).apply {
                    text = labelText
                    textSize = 10f
                    gravity = Gravity.CENTER
                    setTextColor(0xFFE0E0E0.toInt())
                })
                setOnClickListener { MpmEngine.command(arrayOf("seek", seconds, "relative")) }
            }
        center.addView(skipControl("↶", "10 s", "-10"),
            LinearLayout.LayoutParams(dp(70), dp(66)).apply { marginEnd = dp(25) })
        play = overlayButton("▶", true) { MpmEngine.command(arrayOf("cycle", "pause")) }
        center.addView(play, LinearLayout.LayoutParams(dp(58), dp(58)))
        center.addView(skipControl("↷", "10 s", "10"),
            LinearLayout.LayoutParams(dp(70), dp(66)).apply { marginStart = dp(25) })
        val centerParams = FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)
        root.addView(center, centerParams)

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
                    if (fromUser) position.text = time(value.toDouble())
                }
                override fun onStartTrackingTouch(bar: SeekBar?) { seeking = true }
                override fun onStopTrackingTouch(bar: SeekBar?) {
                    MpmEngine.command(arrayOf("seek", bar?.progress?.toString() ?: "0", "absolute"))
                    seeking = false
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
            weightSum = 3f
        }
        tools.addView(flatTool("♫", "Audio") { showTracks("audio") },
            LinearLayout.LayoutParams(0, dp(54), 1f))
        tools.addView(flatTool("CC", "Subtítulos") { showTracks("sub") },
            LinearLayout.LayoutParams(0, dp(54), 1f))
        tools.addView(flatTool("⋯", "Más") { showPlayerMenu() },
            LinearLayout.LayoutParams(0, dp(54), 1f))
        controls.addView(tools)
        val bottomParams = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)
        root.addView(controls, bottomParams)

        title.text = mediaUri.lastPathSegment?.substringAfterLast('/') ?: "MPM Player"
        var controlsVisible = true
        root.setOnClickListener {
            controlsVisible = !controlsVisible
            val visibility = if (controlsVisible) View.VISIBLE else View.GONE
            topBar.visibility = visibility
            center.visibility = visibility
            controls.visibility = visibility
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
            AlertDialog.Builder(this)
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
        option(
            "hwdec",
            if (getSharedPreferences("mpm_settings", MODE_PRIVATE).getBoolean("hwdec", true)) "auto-safe" else "no"
        )
        option("ao", "audiotrack")
        option("input-default-bindings", "no")
        // OSC is a Lua script option; this build disables Lua and uses MPM controls.
        option("osd-level", "0")
        option("keep-open", "yes")
        option("save-position-on-quit", "no")
        MpmEngine.init()
        initialized = true
    }

    private fun showTracks(kind: String) {
        if (!initialized) return
        val isAudio = kind == "audio"
        val count = MpmEngine.getPropertyInt("track-list/count") ?: 0
        val current = MpmEngine.getPropertyInt(if (isAudio) "aid" else "sid") ?: -1
        val tracks = mutableListOf<Pair<Int, String>>()
        if (!isAudio) tracks.add(-1 to "Desactivar subtítulos")
        for (i in 0 until count) {
            if (MpmEngine.getPropertyString("track-list/$i/type") != kind) continue
            val id = MpmEngine.getPropertyInt("track-list/$i/id") ?: continue
            val lang = MpmEngine.getPropertyString("track-list/$i/lang") ?: ""
            val name = MpmEngine.getPropertyString("track-list/$i/title") ?: ""
            val codec = MpmEngine.getPropertyString("track-list/$i/codec") ?: ""
            val channels = MpmEngine.getPropertyInt("track-list/$i/demux-channel-count")
            val details = listOf(lang.uppercase(Locale.ROOT), name, codec, channels?.let { it.toString() + " canales" })
                .filterNotNull().filter { it.isNotBlank() }
            val primary = details.firstOrNull() ?: ("Pista " + id)
            val kindName = if (isAudio) "audio" else "subtítulos"
            val secondary = details.drop(1).joinToString(" · ").ifBlank { "Pista de " + kindName }
            tracks.add(id to (primary + "\n" + secondary))
        }

        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(14))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xFF171717.toInt())
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), 0xFF353535.toInt())
            }
        }
        shell.addView(TextView(this).apply {
            text = if (isAudio) "Pista de audio" else "Subtítulos"
            textSize = 20f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setTextColor(0xFFF7F7F7.toInt())
        })
        shell.addView(TextView(this).apply {
            text = if (tracks.isEmpty()) "Este archivo no contiene pistas disponibles"
                else "Selecciona la pista que quieres utilizar"
            textSize = 12f
            setTextColor(0xFFAAAAAA.toInt())
            setPadding(0, dp(5), 0, dp(14))
        })

        lateinit var dialog: AlertDialog
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (tracks.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "No hay pistas disponibles"
                textSize = 14f
                setTextColor(0xFFE0E0E0.toInt())
                setPadding(dp(4), dp(16), dp(4), dp(16))
            })
        } else {
            tracks.forEach { (id, labelText) ->
                val selected = id == current || (!isAudio && id == -1 && current <= 0)
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    background = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = dp(14).toFloat()
                        setColor(if (selected) 0xFF303030.toInt() else 0xFF222222.toInt())
                    }
                    isClickable = true
                    isFocusable = true
                }
                val parts = labelText.split("\n", limit = 2)
                val textColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                textColumn.addView(TextView(this).apply {
                    text = parts[0]
                    textSize = 14f
                    setTextColor(0xFFF4F4F4.toInt())
                    maxLines = 1
                })
                if (parts.size > 1) {
                    textColumn.addView(TextView(this).apply {
                        text = parts[1]
                        textSize = 11f
                        setTextColor(0xFFAAAAAA.toInt())
                        maxLines = 2
                    })
                }
                row.addView(textColumn, LinearLayout.LayoutParams(0, -2, 1f))
                if (selected) row.addView(TextView(this).apply {
                    text = "✓"
                    textSize = 18f
                    setTextColor(0xFFFFFFFF.toInt())
                    setPadding(dp(10), 0, 0, 0)
                })
                row.setOnClickListener {
                    MpmEngine.setPropertyInt(if (isAudio) "aid" else "sid", id)
                    dialog.dismiss()
                }
                list.addView(row, LinearLayout.LayoutParams(-1, -2).apply {
                    bottomMargin = dp(7)
                })
            }
        }
        val scroll = android.widget.ScrollView(this).apply {
            isFillViewport = true
            addView(list)
        }
        shell.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        shell.addView(TextView(this).apply {
            text = "Cerrar"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(0xFFEAEAEA.toInt())
            setPadding(0, dp(14), 0, dp(4))
            setOnClickListener { dialog.dismiss() }
        })
        dialog = AlertDialog.Builder(this).create()
        dialog.setView(shell)
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout((resources.displayMetrics.widthPixels * 0.88f).toInt(),
                dp(420).coerceAtMost((resources.displayMetrics.heightPixels * 0.82f).toInt()))
            setGravity(Gravity.CENTER)
        }
    }

    private fun showPlayerMenu() {
        val items = arrayOf("Velocidad de reproducción", "Configuración", "Pantalla completa", "Salir")
        AlertDialog.Builder(this).setItems(items) { _, which ->
            when (which) {
                0 -> showPlaybackSpeed()
                1 -> startActivity(android.content.Intent(this, SettingsActivity::class.java))
                2 -> requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                3 -> finish()
            }
        }.show()
    }

    private fun showPlaybackSpeed() {
        val speeds = doubleArrayOf(0.5, 0.75, 1.0, 1.25, 1.5, 2.0)
        val labels = speeds.map { "${it}×" }.toTypedArray()
        val current = MpmEngine.getPropertyDouble("speed") ?: 1.0
        val selected = speeds.indices.minByOrNull { kotlin.math.abs(speeds[it] - current) } ?: 2
        AlertDialog.Builder(this).setTitle("Velocidad")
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
        val total = seconds.toInt().coerceAtLeast(0)
        return String.format(Locale.US, "%02d:%02d", total / 60, total % 60)
    }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onResume() {
        super.onResume()
        if (::surface.isInitialized) surface.onResume()
    }

    override fun onPause() {
        // Settings is a separate Activity. Keep the EGL/libmpv renderer alive across
        // that transition; tearing it down here was leaving audio running over a black
        // surface on devices that do not recreate the GL context reliably.
        if (::surface.isInitialized) {
            rendererReleaseConfirmed = surface.pauseSurface(isFinishing)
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
