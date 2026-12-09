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
        controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(9), dp(14), dp(9))
            setBackgroundColor(0x44000000.toInt())
        }
        title = TextView(this).apply { setTextColor(-1); textSize = 14f; maxLines = 1 }
        controls.addView(title)
        val progressRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        position = label("00:00")
        duration = label("00:00")
        seek = SeekBar(this).apply {
            max = 1
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) { if (fromUser) position.text = time(value.toDouble()) }
                override fun onStartTrackingTouch(bar: SeekBar?) { seeking = true }
                override fun onStopTrackingTouch(bar: SeekBar?) {
                    MpmEngine.command(arrayOf("seek", bar?.progress?.toString() ?: "0", "absolute"))
                    seeking = false
                }
            })
        }
        progressRow.addView(position)
        progressRow.addView(seek, LinearLayout.LayoutParams(0, dp(34), 1f))
        progressRow.addView(duration)
        controls.addView(progressRow)
        val transport = LinearLayout(this).apply { gravity = Gravity.CENTER; weightSum = 3f }
        transport.addView(button("−10") { MpmEngine.command(arrayOf("seek", "-10", "relative")) },
            LinearLayout.LayoutParams(0, dp(42), 1f))
        play = button("Ⅱ") { MpmEngine.command(arrayOf("cycle", "pause")) }
        transport.addView(play, LinearLayout.LayoutParams(0, dp(42), 1f))
        transport.addView(button("+10") { MpmEngine.command(arrayOf("seek", "10", "relative")) },
            LinearLayout.LayoutParams(0, dp(42), 1f))
        controls.addView(transport)

        val tools = LinearLayout(this).apply { gravity = Gravity.CENTER; weightSum = 3f }
        tools.addView(button("♫  AUDIO") { showTracks("audio") },
            LinearLayout.LayoutParams(0, dp(36), 1f))
        tools.addView(button("CC  SUB") { showTracks("sub") },
            LinearLayout.LayoutParams(0, dp(36), 1f))
        tools.addView(button("⋮  MENÚ") { showPlayerMenu() },
            LinearLayout.LayoutParams(0, dp(36), 1f))
        controls.addView(tools)
        val lp = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)
        lp.setMargins(dp(12), 0, dp(12), dp(16))
        root.addView(controls, lp)
        root.setOnClickListener { controls.visibility = if (controls.visibility == View.VISIBLE) View.GONE else View.VISIBLE }
        setContentView(root)
        title.text = mediaUri.lastPathSegment?.substringAfterLast('/') ?: "MPM Player"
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
        val count = MpmEngine.getPropertyInt("track-list/count") ?: 0
        val ids = mutableListOf<Int>()
        val names = mutableListOf<String>()
        for (i in 0 until count) {
            if (MpmEngine.getPropertyString("track-list/$i/type") != kind) continue
            val id = MpmEngine.getPropertyInt("track-list/$i/id") ?: continue
            val lang = MpmEngine.getPropertyString("track-list/$i/lang") ?: ""
            val name = MpmEngine.getPropertyString("track-list/$i/title") ?: ""
            val codec = MpmEngine.getPropertyString("track-list/$i/codec") ?: ""
            val channels = MpmEngine.getPropertyInt("track-list/$i/demux-channel-count")
            val isDefault = MpmEngine.getPropertyBoolean("track-list/$i/default") == true
            ids.add(id)
            val details = listOf("Pista $id", lang, name, codec, channels?.let { "${it}ch" }, if (isDefault) "Predeterminada" else null)
            names.add(details.filterNotNull().filter { it.isNotBlank() }.joinToString(" · "))
        }
        if (kind == "sub") { ids.add(0, -1); names.add(0, "Desactivar subtítulos") }
        if (names.isEmpty()) { names.add("No hay pistas disponibles"); ids.add(-999) }
        AlertDialog.Builder(this).setTitle(if (kind == "audio") "Pista de audio" else "Subtítulos")
            .setItems(names.toTypedArray()) { _, which ->
                val id = ids[which]
                if (id == -999) return@setItems
                MpmEngine.setPropertyInt(if (kind == "audio") "aid" else "sid", id)
            }.show()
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
