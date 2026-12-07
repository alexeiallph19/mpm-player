package com.mpcmovil

import com.google.android.material.dialog.MaterialAlertDialogBuilder
import androidx.appcompat.app.AlertDialog
import android.content.Intent
import android.content.res.AssetFileDescriptor
import android.media.MediaMetadataRetriever
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.wifi.WifiManager
import android.os.Environment
import android.provider.MediaStore
import android.view.TextureView
import android.view.ViewGroup
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import android.os.Build
import android.database.Cursor
import android.provider.OpenableColumns
import android.util.Log
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.Choreographer
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.*
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.RendererDiscoverer
import org.videolan.libvlc.RendererItem
import java.util.Locale
import java.text.SimpleDateFormat
import java.util.Date
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var videoLayout: FrameLayout
    private lateinit var welcomeScreen: View
    private lateinit var libraryItems: LinearLayout
    private lateinit var libraryHeading: TextView
    private lateinit var librarySubtitle: TextView
    private var libraryMode = "Videos"
    private var librarySearchQuery = ""
    private var selectedFolder = ""
    private val libraryVideos = mutableListOf<LibraryVideo>()
    private data class LibraryVideo(val uri: Uri, val name: String, val duration: Long, val folder: String)
    private lateinit var topBar: View
    private lateinit var bottomBar: View
    private lateinit var centerControls: View
    private lateinit var btnCenterPlay: ImageButton
    private lateinit var txtStatus: TextView
    private lateinit var txtDecoderInfo: TextView
    private lateinit var txtTime: TextView
    private lateinit var txtRemaining: TextView
    private lateinit var txtOsd: TextView
    private lateinit var seekBar: SeekBar
    private lateinit var btnPlay: ImageButton
    private lateinit var btnHwSw: Button
    private lateinit var btnSpeed: Button

    private var libVLC: LibVLC? = null
    private var mediaPlayer: MediaPlayer? = null
    private var currentUri: Uri? = null
    private val playlist = mutableListOf<Uri>()
    private var playlistIndex = -1
    private var currentAssetDescriptor: AssetFileDescriptor? = null
    private var viewsAttached = false
    private var playbackDiagnostics = ""
    private var playbackEvents = mutableListOf<String>()
    private var isHw = true
    private var isControlsVisible = true
    private var isLibraryVisible = true
    private var isPreparingPlayback = false
    private val controlsHideRunnable = Runnable {
        if (mediaPlayer?.isPlaying == true) setControlsVisible(false)
    }
    private var immersiveMode = false
    private var subtitlePickerPending = false
    private var resumeAfterSubtitlePicker = false
    private var filePickerPending = false
    private var resumeAfterFilePicker = false
    private var displayUnderNotch = true
    private var aspectIndex = 0
    private var rotationMode = 0
    private var orientationLocked = false
    private val speeds = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
    private var speedIndex = 2
    private val aspects = arrayOf("Original / automático", "16:9", "4:3", "1:1", "2.35:1", "Rellenar")
    private val aspectValues = arrayOf<String?>(null, "16:9", "4:3", "1:1", "2.35:1", "fill")

    private val handler = Handler(Looper.getMainLooper())
    private val thumbnailExecutor = Executors.newSingleThreadExecutor()
    private val playbackExecutor = Executors.newSingleThreadExecutor()
    private val playbackRequestId = java.util.concurrent.atomic.AtomicInteger(0)
    private val libraryExecutor = Executors.newSingleThreadExecutor()
    private val libraryRequestId = java.util.concurrent.atomic.AtomicInteger(0)
    private var lastProgressSaveAt = 0L
    private var isSeeking = false
    private lateinit var gestureDetector: GestureDetector
    private var gestureStartVolume = 0
    private var gestureStartBrightness = 0.5f
    private var gestureStartTime = 0L
    private var gestureMode = ""
    private var repeatA: Long? = null
    private var repeatB: Long? = null
    // 0 = normal, 1 = repetir lista, 2 = repetir vídeo, 3 = aleatorio.
    private var playbackMode = 0
    private var sleepTimerRunnable: Runnable? = null
    private val rendererDiscoverers = mutableListOf<RendererDiscoverer>()
    private val rendererItems = mutableListOf<RendererItem>()
    private var multicastLock: WifiManager.MulticastLock? = null
    private var castDialog: AlertDialog? = null
    private var activeRendererName: String? = null
    private val screenshotRequestCode = 9041
    private var seekIntervalSeconds = 5
    private lateinit var btnScreenshotFloat: ImageButton
    private lateinit var volumeSeekBar: SeekBar
    // FPS de interfaz medidos por frames completados de la ventana (no Hz nominales).
    private var lastDisplayedPictures = -1L
    private var lastVideoStatsAt = 0L
    private var measuredVideoFps = -1f
    private var appFrameCount = 0
    private var appFps = 0f
    private var appFpsWindowStart = 0L
    private var frameMetricsListener: Window.OnFrameMetricsAvailableListener? = null
    private val fpsUiRunnable = object : Runnable {
        override fun run() {
            if (!isFinishing && !isDestroyed) {
                updateDecoderUi()
                handler.postDelayed(this, 1000L)
            }
        }
    }

    private val fileLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val data = res.data
        val selected = mutableListOf<Uri>()
        if (res.resultCode == RESULT_OK && data != null) {
            data.clipData?.let { clip -> for (i in 0 until clip.itemCount) selected.add(clip.getItemAt(i).uri) }
            if (selected.isEmpty()) data.data?.let { selected.add(it) }
        }
        val shouldResume = resumeAfterFilePicker
        filePickerPending = false
        resumeAfterFilePicker = false
        videoLayout.postDelayed({
            restoreVideoOutput(selected.isEmpty() && shouldResume)
            if (selected.isNotEmpty()) {
                selected.forEach { persistReadPermission(it, data?.flags ?: 0) }
                playlist.clear(); playlist.addAll(selected); playlistIndex = 0
                showOsd("Lista: " + playlist.size + " archivos"); play(playlist[0])
            }
        }, 300)
    }

    private val subtitleLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val uri = if (res.resultCode == RESULT_OK) res.data?.data else null
        finishSubtitlePicker()
        if (uri != null) {
            persistReadPermission(uri, res.data?.flags ?: 0)
            attachExternalSubtitle(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_main)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        rotationMode = 0
        orientationLocked = false
        displayUnderNotch = getSharedPreferences("mpm_player", MODE_PRIVATE)
            .getBoolean("display_under_notch", true)
        applyDisplayUnderNotch()
        showSystemBars()
        applyPreferredRefreshRate()
        initViews()
        initGestures()
        initPlayer()
        renderLibrary("Videos")
        ensureLibraryPermission()
        intent?.data?.let { play(it) }
    }


    private fun showAudioSubsPanel(initial: String) {
        val dialog = android.app.Dialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(12))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xFF242424.toInt()); cornerRadius = dp(22).toFloat()
                setStroke(dp(1), 0xFF555555.toInt())
            }
        }
        val header = LinearLayout(this).apply { gravity = android.view.Gravity.CENTER_VERTICAL; orientation = LinearLayout.HORIZONTAL }
        val title = TextView(this).apply {
            text = if (initial == "Subs") "Subtítulos" else "Audio"
            setTextColor(0xFFFFFFFF.toInt()); textSize = 20f; setTypeface(null, android.graphics.Typeface.BOLD)
        }
        header.addView(title, LinearLayout.LayoutParams(0, dp(48), 1f))
        val close = TextView(this).apply {
            text = "✕"; textSize = 20f; gravity = android.view.Gravity.CENTER
            setTextColor(0xFFDDDDDD.toInt()); setPadding(dp(12), dp(8), dp(8), dp(8))
            setOnClickListener { dialog.dismiss() }
        }
        header.addView(close, LinearLayout.LayoutParams(dp(44), dp(48)))
        root.addView(header)
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(4), 0, dp(10)) }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(tabs)
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(body, android.widget.FrameLayout.LayoutParams(-1, -2))
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val footer = TextView(this).apply {
            text = "Pistas gestionadas por libmpv"
            textSize = 11f; setTextColor(0xFFB0B0B0.toInt())
            setPadding(dp(4), dp(12), dp(4), dp(4))
        }
        root.addView(footer)
        var currentTab = if (initial == "Subs") "Subs" else "Audio"
        fun row(label: String, selected: Boolean = false, action: () -> Unit) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(dp(14), 0, dp(14), 0)
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(if (selected) 0xFF414141.toInt() else 0xFF303030.toInt())
                    cornerRadius = dp(12).toFloat()
                }
                isClickable = true; isFocusable = true; setOnClickListener { action() }
            }
            val labelView = TextView(this).apply {
                text = label; textSize = 14f; setTextColor(if (selected) 0xFFBFC6CD.toInt() else 0xFFF1F4F8.toInt())
            }
            item.addView(labelView, LinearLayout.LayoutParams(0, -1, 1f))
            if (selected) item.addView(TextView(this).apply {
                text = "✓"; textSize = 18f; setTextColor(0xFFBFC6CD.toInt()); gravity = android.view.Gravity.CENTER
            }, LinearLayout.LayoutParams(dp(28), -1))
            body.addView(item, LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(7) })
        }
        fun render(tab: String) {
            currentTab = tab
            title.text = if (tab == "Subs") "Subtítulos" else "Audio"
            body.removeAllViews()
            if (tab == "Audio") {
                val tracks = mediaPlayer?.audioTracks.orEmpty()
                if (tracks.isEmpty()) row("No hay pistas de audio disponibles") {}
                tracks.forEach { track ->
                    row(track.name ?: "Pista ${track.id}", track.id == (mediaPlayer?.audioTrack ?: -1)) {
                        mediaPlayer?.audioTrack = track.id
                        showOsd("Pista de audio cambiada")
                        dialog.dismiss()
                    }
                }
            } else {
                row("Desactivar subtítulos", (mediaPlayer?.spuTrack ?: -1) == -1) {
                    mediaPlayer?.spuTrack = -1
                    showOsd("Subtítulos desactivados")
                    dialog.dismiss()
                }
                val tracks = mediaPlayer?.spuTracks.orEmpty()
                if (tracks.isEmpty()) row("Buscando pistas de subtítulos…") {}
                tracks.forEach { track ->
                    row(track.name ?: "Subtítulo ${track.id}", track.id == (mediaPlayer?.spuTrack ?: -1)) {
                        mediaPlayer?.spuTrack = track.id
                        showOsd("Subtítulo seleccionado")
                        dialog.dismiss()
                    }
                }
                row("Cargar archivo externo…") { dialog.dismiss(); pickExternalSubtitle() }
                row("Sincronización de subtítulos…") { dialog.dismiss(); showSubtitleDelayDialog() }
            }
            tabs.removeAllViews()
            listOf("Audio", "Subs").forEach { tabName ->
                val active = tabName == tab
                tabs.addView(TextView(this).apply {
                    text = if (tabName == "Subs") "SUBTÍTULOS" else "AUDIO"
                    gravity = android.view.Gravity.CENTER
                    textSize = 12f; setTypeface(null, android.graphics.Typeface.BOLD)
                    setTextColor(if (active) 0xFFBFC6CD.toInt() else 0xFFB0B0B0.toInt())
                    background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(if (active) 0xFF414141.toInt() else 0xFF303030.toInt())
                        cornerRadius = dp(10).toFloat()
                    }
                    setOnClickListener { render(tabName) }
                }, LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                    if (tabName == "Audio") marginEnd = dp(6) else marginStart = dp(6)
                })
            }
        }
        render(currentTab)
        dialog.setContentView(root)
        dialog.show()
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0x00000000))
        dialog.window?.setLayout(minOf(dp(380), resources.displayMetrics.widthPixels - dp(24)), -1)
        dialog.window?.setGravity(android.view.Gravity.END)
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        dialog.window?.attributes = dialog.window?.attributes?.apply { dimAmount = 0.58f }
        if (currentTab == "Subs") {
            fun refresh(attempt: Int) {
                handler.postDelayed({
                    if (dialog.isShowing && currentTab == "Subs" && attempt < 12) {
                        render("Subs")
                        refresh(attempt + 1)
                    }
                }, 400L)
            }
            refresh(0)
        }
    }

    private fun showSubtitleDelayDialog() {
        val dialog = android.app.Dialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(18), dp(22), dp(18))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xFF242424.toInt()); cornerRadius = dp(20).toFloat()
                setStroke(dp(1), 0xFF555555.toInt())
            }
        }
        root.addView(TextView(this).apply {
            text = "Sincronización de subtítulos"
            textSize = 19f; setTextColor(0xFFFFFFFF.toInt())
            setTypeface(null, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(-1, dp(48)))
        val value = TextView(this).apply {
            gravity = android.view.Gravity.CENTER
            textSize = 25f; setTextColor(0xFFBFC6CD.toInt())
        }
        fun refreshValue() {
            val micros = mediaPlayer?.getSpuDelay() ?: 0L
            value.text = String.format(Locale.US, "%+.1f s", micros / 1_000_000.0)
        }
        root.addView(value, LinearLayout.LayoutParams(-1, dp(66)))
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER }
        fun control(label: String, action: () -> Unit) {
            controls.addView(TextView(this).apply {
                text = label; gravity = android.view.Gravity.CENTER; textSize = 19f
                setTextColor(0xFFFFFFFF.toInt())
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(0xFF303030.toInt()); cornerRadius = dp(12).toFloat()
                }
                setOnClickListener { action(); refreshValue() }
            }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(5); marginStart = dp(5) })
        }
        control("−0.1") { mediaPlayer?.let { it.setSpuDelay(it.getSpuDelay() - 100_000L) } }
        control("＋0.1") { mediaPlayer?.let { it.setSpuDelay(it.getSpuDelay() + 100_000L) } }
        root.addView(controls, LinearLayout.LayoutParams(-1, dp(54)))
        val reset = TextView(this).apply {
            text = "RESTABLECER"; gravity = android.view.Gravity.CENTER
            setTextColor(0xFFBFC6CD.toInt()); textSize = 12f
            setOnClickListener { mediaPlayer?.setSpuDelay(0L); refreshValue() }
        }
        root.addView(reset, LinearLayout.LayoutParams(-1, dp(46)))
        val close = TextView(this).apply {
            text = "CERRAR"; gravity = android.view.Gravity.CENTER
            setTextColor(0xFFC0C0C0.toInt()); textSize = 12f
            setOnClickListener { dialog.dismiss() }
        }
        root.addView(close, LinearLayout.LayoutParams(-1, dp(42)))
        refreshValue()
        dialog.setContentView(root)
        dialog.show()
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0x00000000))
        dialog.window?.setLayout(-1, -2)
        dialog.window?.setGravity(android.view.Gravity.BOTTOM)
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        dialog.window?.attributes = dialog.window?.attributes?.apply { dimAmount = 0.58f }
    }

    private fun showImagePanel() {
        val items = arrayOf("Relación de aspecto", "Cambiar orientación", "Rellenar pantalla", "Alternar video bajo notch")
        MaterialAlertDialogBuilder(this).setTitle("Imagen y pantalla").setItems(items) { _, which ->
            when (which) {
                0 -> showAspectMenu()
                1 -> toggleOrientationLock()
                2 -> applyAspect(aspects.lastIndex)
                3 -> {
                    displayUnderNotch = !displayUnderNotch
                    getSharedPreferences("mpm_player", MODE_PRIVATE).edit()
                        .putBoolean("display_under_notch", displayUnderNotch).apply()
                    applyDisplayUnderNotch()
                }
            }
        }.setNegativeButton("Cerrar", null).show()
    }

    private fun showPlaybackTools() {
        val items = arrayOf("Ir a un tiempo…", "Temporizador de apagado", "Marcar punto A", "Marcar punto B y repetir", "Desactivar repetición A-B", "Velocidad", "Modo de reproducción: ${playbackModeLabel()}")
        MaterialAlertDialogBuilder(this).setTitle("Herramientas de reproducción").setItems(items) { _, which ->
            when (which) {
                0 -> showJumpToTime()
                1 -> showSleepTimer()
                2 -> {
                    repeatA = mediaPlayer?.time
                    repeatB = null
                    showOsd(if (repeatA == null) "Abre un video primero" else "Punto A marcado")
                }
                3 -> {
                    val now = mediaPlayer?.time
                    if (repeatA == null || now == null || now <= (repeatA ?: 0L)) {
                        Toast.makeText(this, "Marca primero un punto A válido", Toast.LENGTH_SHORT).show()
                    } else {
                        repeatB = now
                        showOsd("Repetición A-B activada")
                    }
                }
                4 -> { repeatA = null; repeatB = null; showOsd("Repetición A-B desactivada") }
                5 -> showSpeedMenu()
                6 -> showPlaybackModeMenu()
            }
        }.setNegativeButton("Cerrar", null).show()
    }

    private fun playbackModeLabel(): String = when (playbackMode) {
        1 -> "Repetir lista"
        2 -> "Repetir vídeo"
        3 -> "Aleatorio"
        else -> "Normal"
    }

    private fun showPlaybackModeMenu() {
        val labels = arrayOf("Normal", "Repetir toda la lista", "Repetir el vídeo actual", "Aleatorio")
        MaterialAlertDialogBuilder(this).setTitle("Modo de reproducción")
            .setSingleChoiceItems(labels, playbackMode) { dialog, which ->
                playbackMode = which
                getSharedPreferences("mpm_player", MODE_PRIVATE).edit()
                    .putInt("playback_mode", playbackMode).apply()
                showOsd("Modo: ${playbackModeLabel()}")
                dialog.dismiss()
            }
            .setNegativeButton("Cerrar", null).show()
    }

    private fun showSpeedMenu() {
        val labels = speeds.map { it.toString() + "×" }.toTypedArray()
        MaterialAlertDialogBuilder(this).setTitle("Velocidad")
            .setSingleChoiceItems(labels, speedIndex) { d, which ->
                speedIndex = which
                val value = speeds[which]
                mediaPlayer?.rate = value
                btnSpeed.text = value.toString() + "X"
                showOsd("Velocidad: " + value + "×")
                d.dismiss()
            }.setNegativeButton("Cerrar", null).show()
    }

    private fun showJumpToTime() {
        val field = EditText(this).apply { hint = "HH:MM:SS o segundos;"; setSingleLine(true) }
        MaterialAlertDialogBuilder(this).setTitle("Ir a un tiempo")
            .setMessage("Ejemplo: 00:12:30")
            .setView(field)
            .setPositiveButton("Ir") { _, _ ->
                val parts = field.text.toString().trim().split(":")
                val seconds = try {
                    when (parts.size) {
                        1 -> parts[0].toLong()
                        2 -> parts[0].toLong() * 60L + parts[1].toLong()
                        3 -> parts[0].toLong() * 3600L + parts[1].toLong() * 60L + parts[2].toLong()
                        else -> -1L
                    }
                } catch (_: Exception) { -1L }
                if (seconds < 0L) Toast.makeText(this, "Tiempo no válido", Toast.LENGTH_SHORT).show()
                else mediaPlayer?.let { p ->
                    val target = seconds * 1000L
                    p.time = if (p.length > 0L) target.coerceAtMost(p.length) else target
                    showOsd("Salto realizado")
                } ?: Toast.makeText(this, "Primero abre un archivo", Toast.LENGTH_SHORT).show()
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun showSleepTimer() {
        val choices = arrayOf("15 minutos", "30 minutos", "45 minutos", "60 minutos", "Cancelar temporizador")
        MaterialAlertDialogBuilder(this).setTitle("Temporizador").setItems(choices) { _, which ->
            sleepTimerRunnable?.let { handler.removeCallbacks(it) }
            sleepTimerRunnable = null
            if (which == 4) showOsd("Temporizador cancelado")
            else {
                val minutes = intArrayOf(15, 30, 45, 60)[which]
                val task = Runnable {
                    mediaPlayer?.pause()
                    showOsd("Temporizador finalizado")
                    sleepTimerRunnable = null
                }
                sleepTimerRunnable = task
                handler.postDelayed(task, minutes * 60_000L)
                showOsd("Pausa programada: " + minutes + " min")
            }
        }.setNegativeButton("Cerrar", null).show()
    }

    private fun playAdjacentFile(direction: Int) {
        if (playlist.isEmpty() || playlistIndex !in playlist.indices) {
            Toast.makeText(this, "No hay más archivos en la lista de reproducción", Toast.LENGTH_SHORT).show()
            return
        }
        val nextIndex = if (playbackMode == 3 && playlist.size > 1) {
            var candidate = playlistIndex
            repeat(6) { if (candidate == playlistIndex) candidate = (0 until playlist.size).random() }
            candidate
        } else playlistIndex + direction
        if (nextIndex !in playlist.indices) {
            if (playbackMode == 1) playlistIndex = if (direction > 0) 0 else playlist.lastIndex
            else if (playbackMode == 2 && currentUri != null) { play(currentUri!!, 0L); return }
            else { Toast.makeText(this, if (direction > 0) "Fin de la lista" else "Inicio de la lista", Toast.LENGTH_SHORT).show(); return }
        } else playlistIndex = nextIndex
        play(playlist[playlistIndex], 0L)
    }

    private fun toggleShuffleMode() {
        playbackMode = if (playbackMode == 3) 0 else 3
        getSharedPreferences("mpm_player", MODE_PRIVATE).edit().putInt("playback_mode", playbackMode).apply()
        showOsd("Aleatorio: " + if (playbackMode == 3) "activado" else "desactivado")
    }

    private fun toggleRepeatMode() {
        playbackMode = if (playbackMode == 2) 0 else 2
        getSharedPreferences("mpm_player", MODE_PRIVATE).edit().putInt("playback_mode", playbackMode).apply()
        showOsd("Repetir archivo: " + if (playbackMode == 2) "activado" else "desactivado")
    }

    private fun showToolbarLayoutDialog() {
        val prefs = getSharedPreferences("mpm_player", MODE_PRIVATE)
        val keys = arrayOf("toolbar_file_navigation", "toolbar_playlist", "toolbar_shuffle", "toolbar_repeat", "toolbar_info", "toolbar_fullscreen")
        val labels = arrayOf("Archivo anterior / siguiente", "Lista de reproducción", "Aleatorio", "Repetir", "Información del medio", "Pantalla completa")
        val checked = BooleanArray(keys.size) { i -> prefs.getBoolean(keys[i], true) }
        MaterialAlertDialogBuilder(this).setTitle("Diseño de barra de herramientas")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked -> checked[which] = isChecked; prefs.edit().putBoolean(keys[which], isChecked).apply() }
            .setPositiveButton("Aplicar") { _, _ -> applyResponsiveControls(); showOsd("Barra de herramientas actualizada") }
            .setNegativeButton("Cerrar", null).show()
    }

    private fun showLicensesDialog() {
        val entries = mutableListOf(
            "Avisos de terceros" to "THIRD_PARTY_NOTICES.md",
            "GNU General Public License v2" to "COPYING",
            "GNU General Public License v3" to "licenses/GPL-3.0-or-later.txt",
            "MPV-Android · MIT" to "licenses/MPV-ANDROID-MIT.txt",
            "LibVLC · LGPL 2.1" to "licenses/LibVLC-LGPL-2.1.txt",
            "Apache License 2.0" to "licenses/Apache-2.0.txt",
            "Licencias de bibliotecas nativas" to "licenses/MPV-NATIVE-COMPONENTS.txt"
        )
        assets.list("licenses/native").orEmpty().sorted().forEach { file ->
            entries.add(file.replace("__", " / ") to "licenses/native/$file")
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Licencias de código abierto")
            .setItems(entries.map { it.first }.toTypedArray()) { _, index ->
                showLicenseText(entries[index].second)
            }
            .setPositiveButton("Cerrar", null)
            .show()
    }

    private fun showLicenseText(assetPath: String) {
        val body = runCatching {
            assets.open(assetPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrElse {
            "No se pudo abrir este texto de licencia.\n\n$assetPath\n\n${it.message}"
        }
        val content = TextView(this).apply {
            text = body
            textSize = 12f
            setTextColor(0xFFE6E6E6.toInt())
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setTextIsSelectable(true)
            typeface = android.graphics.Typeface.MONOSPACE
        }
        val scroll = android.widget.ScrollView(this).apply {
            isFillViewport = false
            addView(content)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(assetPath.substringAfterLast('/').replace("__", " / "))
            .setView(scroll)
            .setPositiveButton("Cerrar", null)
            .show()
    }

    private fun showPlayerHelp() {
        val help = "ARCHIVO\\nAbrir vídeos, transmisiones y subtítulos.\\n\\nVER\\nRelación de aspecto, pantalla completa, color e información del vídeo.\\n\\nREPRODUCIR\\nPlay/Pausa, detener, velocidad, repetición y temporizador.\\n\\nNAVEGAR\\nSaltar, cambiar de archivo y elegir pistas de audio/subtítulos.\\n\\nGESTOS\\nDoble toque para saltar; deslizar horizontalmente para buscar; deslizar verticalmente a la izquierda para brillo y a la derecha para volumen."
        MaterialAlertDialogBuilder(this).setTitle("Ayuda de MPM Player").setMessage(help).setPositiveButton("Aceptar", null).show()
    }

    private fun invokePlayerFloatSetter(methodName: String, value: Float): Boolean {
        val player = mediaPlayer ?: return false
        return try {
            val method = player.javaClass.methods.firstOrNull {
                it.name == methodName && it.parameterTypes.size == 1 &&
                    (it.parameterTypes[0] == java.lang.Float.TYPE || it.parameterTypes[0] == java.lang.Float::class.java)
            } ?: return false
            method.invoke(player, value); true
        } catch (e: Exception) { Log.w("MPM_PLAYER", "No se pudo aplicar $methodName", e); false }
    }


    private fun applyVideoColorSettings(): Int {
        val player = mediaPlayer ?: return -1
        if (player.isReleased) return -2
        val prefs = getSharedPreferences("mpm_player", MODE_PRIVATE)
        val brightnessOffset = prefs.getInt("mpc_color_brightness", 0).coerceIn(-100, 100)
        val contrastOffset = prefs.getInt("mpc_color_contrast", 0).coerceIn(-100, 100)
        val hueOffset = prefs.getInt("mpc_color_hue", 0).coerceIn(-180, 180)
        val saturationOffset = prefs.getInt("mpc_color_saturation", 0).coerceIn(-100, 100)
        val enabled = brightnessOffset != 0 || contrastOffset != 0 || hueOffset != 0 || saturationOffset != 0
        return player.setVideoColorAdjust(
            brightnessOffset,
            contrastOffset,
            hueOffset,
            saturationOffset,
            enabled
        )
    }

    private fun showVideoColorDialog() {
        val prefs = getSharedPreferences("mpm_player", MODE_PRIVATE)
        // MPC-HC uses four centered controls. Apply every movement live; no
        // confirmation button is needed, so the panel remains usable in landscape.
        val keys = arrayOf("mpc_color_brightness", "mpc_color_contrast", "mpc_color_hue", "mpc_color_saturation")
        val labels = arrayOf("Brillo", "Contraste", "Tono", "Saturación")
        val minimums = intArrayOf(-100, -100, -180, -100)
        val maximums = intArrayOf(100, 100, 180, 100)
        val legacyKeys = arrayOf("video_brightness", "video_contrast", null, "video_saturation")
        val values = IntArray(4) { i ->
            if (prefs.contains(keys[i])) prefs.getInt(keys[i], 0).coerceIn(minimums[i], maximums[i])
            else legacyKeys[i]?.let { Math.round((prefs.getFloat(it, 1f) - 1f) * 100f).coerceIn(minimums[i], maximums[i]) } ?: 0
        }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), dp(8)) }
        fun formatValue(value: Int) = if (value > 0) "+$value" else value.toString()
        fun persistAndApply() {
            prefs.edit().apply { keys.forEachIndexed { i, key -> putInt(key, values[i]) } }.apply()
            if (currentUri != null && !isPreparingPlayback) {
                val result = applyVideoColorSettings()
                if (result != 0) Log.w("MPM_PLAYER", "Ajuste de color no aplicado: $result")
            }
        }
        labels.forEachIndexed { index, label ->
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
            line.addView(TextView(this).apply { text = label; setTextColor(0xFFEAEAEA.toInt()); textSize = 14f }, LinearLayout.LayoutParams(0, dp(34), 1f))
            val valueLabel = TextView(this).apply { text = formatValue(values[index]); setTextColor(0xFFBDBDBD.toInt()); textSize = 13f; typeface = android.graphics.Typeface.MONOSPACE }
            line.addView(valueLabel); root.addView(line)
            root.addView(SeekBar(this).apply {
                max = maximums[index] - minimums[index]; progress = values[index] - minimums[index]
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                        if (fromUser) { values[index] = minimums[index] + progress; valueLabel.text = formatValue(values[index]); persistAndApply() }
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                    override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
                })
            }, LinearLayout.LayoutParams(-1, dp(42)))
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(root, ViewGroup.LayoutParams(-1, -2)) }
        MaterialAlertDialogBuilder(this)
            .setTitle("Controles de color")
            .setMessage("Los cambios se aplican al mover cada control, igual que en MPC-HC.")
            .setView(scroll)
            .setNeutralButton("Restablecer") { _, _ -> values.fill(0); persistAndApply(); showOsd("Controles de color restablecidos"); showVideoColorDialog() }
            .setPositiveButton("Cerrar", null)
            .show()
    }

    private fun showSubtitleAppearanceDialog() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), dp(4)) }
        root.addView(TextView(this).apply { text = "Tamaño de subtítulos"; textSize = 14f; setTextColor(0xFFEAEAEA.toInt()) })
        val scale = SeekBar(this).apply {
            max = 200; progress = 100
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser && !invokePlayerFloatSetter("setSpuScale", progress.coerceAtLeast(10) / 100f))
                        Toast.makeText(this@MainActivity, "El motor no permite cambiar el tamaño en esta pista", Toast.LENGTH_SHORT).show()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        root.addView(scale, LinearLayout.LayoutParams(-1, dp(48)))
        MaterialAlertDialogBuilder(this).setTitle("Apariencia de subtítulos")
            .setMessage("El tamaño se aplica si la versión de libmpv y el formato admiten el ajuste. La fuente y los estilos incrustados dependen del renderizador.")
            .setView(root).setPositiveButton("Cerrar", null).show()
    }

    private fun showPlayerSettings() {
        // MPC-HC style options tree, adapted to a touch-friendly Android split view.
        val dialog = android.app.Dialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF202020.toInt())
            setPadding(dp(10), dp(8), dp(10), dp(10))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = "Opciones"
            textSize = 20f
            setTextColor(0xFFFFFFFF.toInt())
            setTypeface(null, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, dp(46), 1f))
        header.addView(TextView(this).apply {
            text = "✕"; textSize = 20f; gravity = android.view.Gravity.CENTER
            setTextColor(0xFFE0E0E0.toInt())
            setOnClickListener { dialog.dismiss() }
        }, LinearLayout.LayoutParams(dp(42), dp(42)))
        root.addView(header)

        val body = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val navScroll = ScrollView(this)
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), dp(6), dp(4))
        }
        val contentScroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(4), dp(12))
        }
        navScroll.addView(nav)
        contentScroll.addView(content)
        body.addView(navScroll, LinearLayout.LayoutParams(dp(132), -1))
        body.addView(contentScroll, LinearLayout.LayoutParams(0, -1, 1f))
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))

        data class OptionNode(val title: String, val depth: Int, val detail: String, val actions: List<Pair<String, () -> Unit>>)
        val nodes = listOf(
            OptionNode("Reproductor", 0, "Opciones principales del reproductor.", emptyList()),
            OptionNode("General", 1, "Historial, reanudación y comportamiento general.", listOf(
                "Archivos recientes" to { showRecentFiles() },
                "Favoritos" to { showFavorites() },
                "Lista de reproducción" to { showPlaylist() }
            )),
            OptionNode("Barra de herramientas", 1, "Personaliza las acciones disponibles en la barra del reproductor.", listOf(
                "Diseño y botones…" to { showToolbarLayoutDialog() },
                "Mostrar / ocultar controles" to { setControlsVisible(!isControlsVisible) }
            )),
            OptionNode("Interfaz de usuario", 1, "Pantalla completa, notch y controles flotantes.", listOf(
                "Pantalla completa" to { enterImmersiveMode() },
                (if (displayUnderNotch) "Desactivar vídeo bajo el notch" else "Activar vídeo bajo el notch") to {
                    displayUnderNotch = !displayUnderNotch
                    getSharedPreferences("mpm_player", MODE_PRIVATE).edit().putBoolean("display_under_notch", displayUnderNotch).apply()
                    applyDisplayUnderNotch()
                },
                (if (getSharedPreferences("mpm_player", MODE_PRIVATE).getBoolean("floating_screenshot", false)) "Ocultar botón de captura flotante" else "Mostrar botón de captura flotante") to { toggleFloatingScreenshot() }
            )),
            OptionNode("Formatos", 1, "Los formatos compatibles dependen de los demultiplexores y decodificadores incluidos en libmpv y del dispositivo.", listOf(
                "Información del medio" to { showMediaInfo() }
            )),
            OptionNode("Teclas", 1, "Atajos táctiles disponibles: doble toque para saltar, pulsación larga y gestos de volumen/brillo.", listOf(
                "Configurar intervalo de doble toque" to { showSeekIntervalDialog() },
                "Estadísticas de reproducción" to { showStatisticsPanel() }
            )),
            OptionNode("Ratón y gestos", 1, "Los gestos de pantalla táctil sustituyen las acciones de ratón de MPC-HC.", listOf(
                "Ver intervalo de salto" to { showSeekIntervalDialog() }
            )),
            OptionNode("Reproducción", 0, "Controles, salida de vídeo y comportamiento de reproducción.", emptyList()),
            OptionNode("General", 1, "Velocidad, búsqueda, repetición y temporizador.", listOf(
                "Herramientas de reproducción" to { showPlaybackTools() },
                "Cambiar velocidad" to { showSpeedMenu() },
                "Ir a un tiempo" to { showJumpToTime() },
                "Temporizador de apagado" to { showSleepTimer() }
            )),
            OptionNode("Salida", 1, "Aceleración por hardware o decodificación por software.", listOf(
                "Alternar HW / SW" to { btnHwSw.performClick() },
                "Estadísticas de reproducción" to { showStatisticsPanel() }
            )),
            OptionNode("Pantalla completa", 1, "Orientación, relación de aspecto y visualización inmersiva.", listOf(
                "Relación de aspecto" to { showAspectMenu() },
                "Bloquear / desbloquear orientación" to { toggleOrientationLock() },
                "Pantalla completa" to { enterImmersiveMode() }
            )),
            OptionNode("Captura", 1, "Capturar el fotograma actual del vídeo.", listOf(
                "Tomar captura" to { takeScreenshot() }
            )),
            OptionNode("Filtros internos", 0, "Componentes integrados del motor libmpv. No utiliza la arquitectura DirectShow de Windows.", emptyList()),
            OptionNode("General", 1, "Información de los componentes multimedia integrados.", listOf(
                "Información del medio" to { showMediaInfo() },
                "Estadísticas" to { showStatisticsPanel() }
            )),
            OptionNode("Conmutador de audio", 1, "Seleccionar una pista de audio disponible en el archivo.", listOf(
                "Seleccionar pista de audio" to { showAudioSubsPanel("Audio") }
            )),
            OptionNode("Filtros externos", 0, "Los filtros DirectShow externos de Windows no son compatibles con Android. La aplicación utiliza los módulos incluidos en libmpv.", emptyList()),
            OptionNode("Subtítulos", 0, "Pistas internas y archivos externos de subtítulos.", emptyList()),
            OptionNode("General", 1, "Seleccionar subtítulos y ajustar su sincronización.", listOf(
                "Pistas de subtítulos" to { showAudioSubsPanel("Subs") },
                "Abrir archivo de subtítulos" to { pickExternalSubtitle() },
                "Sincronización de subtítulos" to { showSubtitleDelayDialog() }
            )),
            OptionNode("Estilo predeterminado", 1, "Tamaño de subtítulos y compatibilidad del renderizador.", listOf(
                "Apariencia de subtítulos…" to { showSubtitleAppearanceDialog() },
                "Opciones de subtítulos" to { showAudioSubsPanel("Subs") }
            )),
            OptionNode("Varias", 1, "Herramientas relacionadas con subtítulos.", listOf(
                "Sincronización" to { showSubtitleDelayDialog() }
            )),
            OptionNode("Ajustes", 0, "Ajustes de imagen, color y pantalla.", listOf(
                "Imagen y pantalla" to { showImagePanel() },
                "Ajustes de color…" to { showVideoColorDialog() }
            )),
            OptionNode("Varios", 0, "Funciones adicionales de red y reproducción.", listOf(
                "Abrir transmisión de red" to { showNetworkStreamDialog() },
                "Emitir a dispositivo" to { showCastDialog() },
                "Ventana flotante (PiP)" to {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && mediaPlayer?.isPlaying == true) {
                        enterPictureInPictureMode(android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(16, 9)).build())
                    } else Toast.makeText(this, "Inicia un vídeo para usar la ventana flotante", Toast.LENGTH_SHORT).show()
                }
            )),
            OptionNode("Avanzadas", 0, "Diagnóstico y datos técnicos del motor multimedia.", listOf(
                "Estadísticas de reproducción" to { showStatisticsPanel() },
                "Información del medio" to { showMediaInfo() }
            ))
        )

        fun renderNode(node: OptionNode) {
            content.removeAllViews()
            content.addView(TextView(this).apply {
                text = node.title
                textSize = 19f
                setTextColor(0xFF202020.toInt())
                setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding(dp(10), dp(12), dp(8), dp(10))
                setBackgroundColor(0xFFE3E3E3.toInt())
            }, LinearLayout.LayoutParams(-1, -2))
            content.addView(TextView(this).apply {
                text = node.detail
                textSize = 12f
                setTextColor(0xFFBDBDBD.toInt())
                setPadding(dp(4), dp(12), dp(4), dp(14))
            })
            if (node.actions.isEmpty()) {
                content.addView(TextView(this).apply {
                    text = "Selecciona una opción relacionada en el panel de navegación."
                    textSize = 12f
                    setTextColor(0xFF999999.toInt())
                    setPadding(dp(4), dp(8), dp(4), dp(8))
                })
            }
            node.actions.forEach { action ->
                val row = TextView(this).apply {
                    text = "›   " + action.first
                    textSize = 13f
                    setTextColor(0xFFF0F0F0.toInt())
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    setPadding(dp(10), dp(10), dp(8), dp(10))
                    minHeight = dp(46)
                    background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(0xFF303030.toInt())
                        setStroke(dp(1), 0xFF454545.toInt())
                    }
                    isClickable = true
                    setOnClickListener { dialog.dismiss(); action.second.invoke() }
                }
                content.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
            }
        }
        var selected = 1
        nodes.forEachIndexed { index, node ->
            val row = TextView(this).apply {
                text = (if (node.depth == 0) "▾  " else "   ") + node.title
                textSize = if (node.depth == 0) 12f else 11f
                setTextColor(if (index == selected) 0xFFFFFFFF.toInt() else if (node.depth == 0) 0xFFD4D4D4.toInt() else 0xFFB7B7B7.toInt())
                setPadding(dp(5 + node.depth * 7), dp(9), dp(3), dp(9))
                minHeight = dp(36)
                gravity = android.view.Gravity.CENTER_VERTICAL
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(if (index == selected) 0xFF3B3B3B.toInt() else 0xFF242424.toInt())
                    cornerRadius = dp(3).toFloat()
                }
                isClickable = true
                setOnClickListener {
                    selected = index
                    for (j in 0 until nav.childCount) {
                        val child = nav.getChildAt(j) as? TextView ?: continue
                        child.setTextColor(if (j == selected) 0xFFFFFFFF.toInt() else if (nodes[j].depth == 0) 0xFFD4D4D4.toInt() else 0xFFB7B7B7.toInt())
                        child.background = android.graphics.drawable.GradientDrawable().apply {
                            setColor(if (j == selected) 0xFF3B3B3B.toInt() else 0xFF242424.toInt())
                            cornerRadius = dp(3).toFloat()
                        }
                    }
                    renderNode(node)
                }
            }
            nav.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(2) })
        }
        renderNode(nodes[selected])
        dialog.setContentView(root)
        dialog.show()
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF202020.toInt()))
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.96f).toInt(), (resources.displayMetrics.heightPixels * 0.88f).toInt())
        dialog.window?.setGravity(android.view.Gravity.CENTER)
    }

    private fun showCastDialog() {
        if (currentUri == null) {
            Toast.makeText(this, "Primero abre un video", Toast.LENGTH_SHORT).show()
            return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(12))
            setBackgroundColor(0xFF242424.toInt())
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val status = TextView(this).apply {
            text = "Buscando dispositivos compatibles en tu red…"
            setTextColor(0xFFB9C4D0.toInt())
            textSize = 13f
            setPadding(0, dp(8), dp(8), dp(12))
        }
        header.addView(status, LinearLayout.LayoutParams(0, -2, 1f))
        val refresh = Button(this).apply {
            text = "↻"
            textSize = 20f
            isAllCaps = false
            minWidth = dp(44)
            minHeight = dp(42)
            setTextColor(0xFFE7EDF5.toInt())
            setBackgroundColor(0xFF333333.toInt())
        }
        header.addView(refresh, LinearLayout.LayoutParams(dp(48), dp(42)))
        root.addView(header)

        val names = mutableListOf<String>()
        val listView = ListView(this).apply {
            divider = android.graphics.drawable.ColorDrawable(0xFF383838.toInt())
            dividerHeight = dp(1)
            cacheColorHint = android.graphics.Color.TRANSPARENT
            isVerticalScrollBarEnabled = false
        }
        val empty = TextView(this).apply {
            text = "Buscando dispositivos…"
            gravity = android.view.Gravity.CENTER
            setTextColor(0xFFAAAAAA.toInt())
            textSize = 13f
            setPadding(dp(20), dp(28), dp(20), dp(28))
        }
        val adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, names) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val deviceName = getItem(position).orEmpty()
                val row = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(0xFF303030.toInt())
                        cornerRadius = dp(10).toFloat()
                    }
                }
                val icon = TextView(this@MainActivity).apply {
                    text = "▣"
                    textSize = 22f
                    gravity = android.view.Gravity.CENTER
                    setTextColor(0xFFBFC6CD.toInt())
                }
                row.addView(icon, LinearLayout.LayoutParams(dp(42), dp(48)))
                val labels = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                }
                labels.addView(TextView(this@MainActivity).apply {
                    text = deviceName
                    textSize = 14f
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setTextColor(0xFFF0F3F7.toInt())
                    setTypeface(null, android.graphics.Typeface.BOLD)
                })
                labels.addView(TextView(this@MainActivity).apply {
                    text = "Emisión a dispositivos compatibles"
                    textSize = 11f
                    setTextColor(0xFFB0B0B0.toInt())
                })
                row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(TextView(this@MainActivity).apply {
                    text = "›"
                    textSize = 25f
                    setTextColor(0xFFB0B0B0.toInt())
                })
                return row
            }
        }
        listView.adapter = adapter
        root.addView(listView, LinearLayout.LayoutParams(-1, dp(300)))
        root.addView(empty, LinearLayout.LayoutParams(-1, dp(300)))
        listView.emptyView = empty

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Reproductor de red compatible")
            .setView(root)
            .setNeutralButton("Desconectar") { _, _ -> disconnectRenderer() }
            .setNegativeButton("Cerrar", null)
            .create()
        castDialog = dialog
        dialog.setOnDismissListener {
            stopRendererDiscovery()
            if (castDialog === dialog) castDialog = null
        }

        fun refreshDevices() {
            stopRendererDiscovery()
            names.clear()
            adapter.notifyDataSetChanged()
            empty.text = "Buscando dispositivos…"
            status.text = "Buscando en la red local…"
            startRendererDiscovery(status, adapter, names)
        }
        refresh.setOnClickListener { refreshDevices() }

        listView.setOnItemClickListener { _, _, position, _ ->
            val item = rendererItems.getOrNull(position)
            val player = mediaPlayer
            if (item == null) return@setOnItemClickListener
            if (player == null) {
                Toast.makeText(this, "El reproductor no está disponible", Toast.LENGTH_SHORT).show()
                return@setOnItemClickListener
            }
            val wasPlaying = player.isPlaying
            status.text = "Conectando con " + item.displayName + "…"
            listView.isEnabled = false
            refresh.isEnabled = false
            try {
                if (wasPlaying) player.pause()
                val result = player.setRenderer(item)
                if (result == 0) {
                    activeRendererName = item.displayName
                    player.play()
                    status.text = "Reproducción enviada a " + item.displayName
                    showOsd("Emitiendo en " + item.displayName)
                    dialog.dismiss()
                } else {
                    if (wasPlaying) player.play()
                    listView.isEnabled = true
                    refresh.isEnabled = true
                    status.text = "El dispositivo rechazó la conexión. Prueba otro o vuelve a buscar."
                }
            } catch (e: Exception) {
                Log.e("MPM_PLAYER", "Error al conectar con el dispositivo de emisión", e)
                if (wasPlaying) {
                    try { player.play() } catch (_: Exception) {}
                }
                listView.isEnabled = true
                refresh.isEnabled = true
                status.text = "No se pudo conectar. Comprueba que ambos estén en la misma red Wi-Fi."
            }
        }
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        startRendererDiscovery(status, adapter, names)
    }

    private fun startRendererDiscovery(status: TextView, adapter: ArrayAdapter<String>, names: MutableList<String>) {
        stopRendererDiscovery()
        val wifi = applicationContext.getSystemService(WIFI_SERVICE) as? WifiManager
        try {
            multicastLock = wifi?.createMulticastLock("MPMPlayerRendererDiscovery")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (e: Exception) {
            Log.w("MPM_PLAYER", "No se pudo adquirir el bloqueo multicast", e)
        }
        val vlc = libVLC
        if (vlc == null) {
            status.text = "El subsistema de emisión no está disponible"
            return
        }
        try {
            val descriptions = RendererDiscoverer.list(vlc)
            if (descriptions.isEmpty()) {
                status.text = "Este subsistema no ofrece servicios de descubrimiento en este dispositivo"
                return
            }
            var started = 0
            descriptions.forEach { description ->
                val discoverer = RendererDiscoverer(vlc, description.name)
                discoverer.setEventListener { event ->
                    val item = event.item
                    runOnUiThread {
                        when (event.type) {
                            RendererDiscoverer.Event.ItemAdded -> {
                                if (rendererItems.none { it.name == item.name }) {
                                    rendererItems.add(item)
                                    names.add(item.displayName)
                                    adapter.notifyDataSetChanged()
                                }
                                status.text = if (names.isEmpty()) "Buscando dispositivos…" else "Dispositivos encontrados: " + names.size
                            }
                            RendererDiscoverer.Event.ItemDeleted -> {
                                val index = rendererItems.indexOfFirst { it.name == item.name }
                                if (index >= 0) {
                                    rendererItems.removeAt(index)
                                    if (index < names.size) names.removeAt(index)
                                    adapter.notifyDataSetChanged()
                                }
                                status.text = if (names.isEmpty()) "Buscando dispositivos compatibles…" else "Dispositivos encontrados: " + names.size
                            }
                        }
                    }
                }
                try {
                    if (discoverer.start()) {
                        rendererDiscoverers.add(discoverer)
                        started++
                    } else {
                        discoverer.setEventListener(null)
                        discoverer.release()
                    }
                } catch (e: Exception) {
                    discoverer.setEventListener(null)
                    discoverer.release()
                    Log.w("MPM_PLAYER", "No se pudo iniciar el descubrimiento " + description.name, e)
                }
            }
            if (started == 0) status.text = "No se pudo iniciar la búsqueda de dispositivos"
            else {
                status.text = "Buscando televisores y dispositivos compatibles en la misma red…"
                handler.postDelayed({
                    if (dialogIsShowing(status) && names.isEmpty()) {
                        status.text = "No se encontraron reproductores compatibles. Comprueba la misma red Wi‑Fi."
                    }
                }, 8000)
            }
        } catch (e: Exception) {
            Log.e("MPM_PLAYER", "Error al buscar dispositivos de emisión", e)
            status.text = "No se pudo buscar dispositivos en esta red"
        }
    }

    private fun dialogIsShowing(status: TextView): Boolean =
        castDialog?.isShowing == true && status.isShown

    private fun stopRendererDiscovery() {
        rendererDiscoverers.forEach { discoverer ->
            try {
                discoverer.stop()
                discoverer.setEventListener(null)
                discoverer.release()
            } catch (e: Exception) {
                Log.w("MPM_PLAYER", "Error al detener el descubrimiento de dispositivos", e)
            }
        }
        rendererDiscoverers.clear()
        rendererItems.clear()
        try {
            multicastLock?.let { if (it.isHeld) it.release() }
        } catch (e: Exception) {
            Log.w("MPM_PLAYER", "No se pudo liberar el bloqueo multicast", e)
        } finally {
            multicastLock = null
        }
    }

    private fun disconnectRenderer() {
        try {
            mediaPlayer?.let { player ->
                if (player.isPlaying) player.pause()
                player.setRenderer(null)
                player.play()
            }
            activeRendererName = null
            showOsd("Emisión desconectada")
        } catch (e: Exception) {
            Log.e("MPM_PLAYER", "No se pudo desconectar el dispositivo de emisión", e)
            Toast.makeText(this, "No se pudo desconectar el dispositivo", Toast.LENGTH_LONG).show()
        }
    }

    private fun showNetworkStreamDialog() {
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as? android.content.ClipboardManager
        val clipText = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.trim().orEmpty()
        val input = EditText(this).apply {
            hint = "https://servidor/video.m3u8 o rtsp://servidor:554/…"
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            if (clipText.startsWith("http://", true) || clipText.startsWith("https://", true) || clipText.startsWith("rtsp://", true) || clipText.startsWith("rtmp://", true)) setText(clipText)
        }
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (24 * resources.displayMetrics.density).toInt()
            setPadding(pad, 0, pad, 0)
            addView(input, LinearLayout.LayoutParams(-1, -2))
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Abrir transmisión de red")
            .setMessage("Pega una dirección compatible con libmpv")
            .setView(wrapper)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Reproducir", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val address = input.text.toString().trim()
                val parsed = Uri.parse(address)
                val supported = setOf("http", "https", "rtsp", "rtmp", "udp", "tcp", "mms", "ftp")
                if (parsed.scheme?.lowercase(Locale.ROOT) !in supported || parsed.host.isNullOrBlank()) {
                    input.error = "Introduce una URL completa (http, https, rtsp, rtmp, udp, tcp o mms)"
                } else {
                    dialog.dismiss()
                    play(parsed)
                }
            }
        }
        dialog.show()
    }

    private fun takeScreenshot() {
        val uri = currentUri
        if (uri == null || mediaPlayer == null) {
            Toast.makeText(this, "Primero abre un video", Toast.LENGTH_SHORT).show()
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), screenshotRequestCode)
            return
        }
        val timestampUs = ((mediaPlayer?.time ?: 0L).coerceAtLeast(0L)) * 1000L
        Toast.makeText(this, "Capturando fotograma en calidad original…", Toast.LENGTH_SHORT).show()
        thumbnailExecutor.execute {
            var retriever: MediaMetadataRetriever? = null
            var bitmap: Bitmap? = null
            try {
                retriever = MediaMetadataRetriever()
                retriever.setDataSource(this, uri)
                bitmap = retriever.getFrameAtTime(timestampUs, MediaMetadataRetriever.OPTION_CLOSEST)
            } catch (e: Exception) {
                Log.w("MPM_PLAYER", "No se pudo extraer el fotograma original; se intentará capturar la salida de vídeo", e)
            } finally {
                try { retriever?.release() } catch (_: Exception) {}
            }
            if (bitmap == null) {
                runOnUiThread {
                    Toast.makeText(this, "No se pudo extraer el fotograma completo del archivo; no se guardó una captura recortada", Toast.LENGTH_LONG).show()
                }
            } else {
                val captured = bitmap ?: return@execute
                runOnUiThread { saveScreenshotBitmap(captured, true) }
            }
        }
    }

    private fun saveScreenshotBitmap(bitmap: Bitmap, originalResolution: Boolean) {
        val fileName = "MPM_" + SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date()) + ".png"
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/MPM Player")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val imageUri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("No se pudo crear el archivo de imagen")
                try {
                    val output = contentResolver.openOutputStream(imageUri)
                        ?: throw IllegalStateException("No se pudo guardar la imagen")
                    output.use { stream ->
                        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                            throw IllegalStateException("No se pudo codificar la captura")
                        }
                    }
                    val completed = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                    contentResolver.update(imageUri, completed, null, null)
                } catch (e: Exception) {
                    contentResolver.delete(imageUri, null, null)
                    throw e
                }
            } else {
                val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "MPM Player")
                if (!folder.exists() && !folder.mkdirs()) throw IllegalStateException("No se pudo crear la carpeta de capturas")
                val file = File(folder, fileName)
                FileOutputStream(file).use { stream ->
                    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                        throw IllegalStateException("No se pudo codificar la captura")
                    }
                }
                MediaScannerConnection.scanFile(this, arrayOf(file.absolutePath), arrayOf("image/png"), null)
            }
            val resolution = bitmap.width.toString() + "×" + bitmap.height
            showOsd("Captura PNG guardada · " + resolution + if (originalResolution) " · resolución original" else " · captura de pantalla")
            Toast.makeText(this, "Captura PNG guardada en Imágenes/MPM Player (" + resolution + ")", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Log.e("MPM_PLAYER", "Error al guardar la captura", e)
            Toast.makeText(this, "No se pudo guardar la captura: " + (e.message ?: "error"), Toast.LENGTH_LONG).show()
        } finally {
            bitmap.recycle()
        }
    }

    private fun findTextureView(view: View): TextureView? {
        if (view is TextureView) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                val found = findTextureView(view.getChildAt(index))
                if (found != null) return found
            }
        }
        return null
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == screenshotRequestCode) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) takeScreenshot()
            else Toast.makeText(this, "Se necesita permiso para guardar capturas en la galería", Toast.LENGTH_LONG).show()
        } else if (requestCode == 9042) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) refreshLibrary()
            else showLibraryEmpty("Permite el acceso a vídeos para mostrar tu biblioteca")
        }
    }

    private fun showMainMenu(anchor: View) {
        showMpmMenu(anchor, "MPM PLAYER", listOf(
            "Biblioteca" to { welcomeScreen.visibility = View.VISIBLE; renderLibrary(libraryMode); showSystemBars() },
            "Abrir archivo…" to { pickFile() },
            "Abrir transmisión de red…" to { showNetworkStreamDialog() },
            "Emitir a dispositivo…" to { showCastDialog() },
            "Ventana flotante (PiP)" to {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && mediaPlayer?.isPlaying == true) {
                    enterPictureInPictureMode(
                        android.app.PictureInPictureParams.Builder()
                            .setAspectRatio(android.util.Rational(16, 9)).build()
                    )
                } else Toast.makeText(this, "Inicia un vídeo para usar la ventana flotante", Toast.LENGTH_SHORT).show()
            },
            "Tomar captura de pantalla" to { takeScreenshot() },
            ("Botón flotante de captura: " + if (getSharedPreferences("mpm_player", MODE_PRIVATE).getBoolean("floating_screenshot", false)) "Activado" else "Desactivado") to { toggleFloatingScreenshot() },
            ("Intervalo de doble toque (" + seekIntervalSeconds + " s)") to { showSeekIntervalDialog() },
            "Lista de reproducción" to { showPlaylist() },
            "Archivos recientes" to { showRecentFiles() },
            "Favoritos" to { showFavorites() },
            "Guardar en favoritos" to { saveFavorite() },
            "Información del medio" to { showMediaInfo() },
            "Estadísticas de reproducción" to { showStatisticsPanel() },
            "Relación de aspecto" to { showAspectMenu() },
            "Cambiar orientación" to { toggleOrientationLock() },
            "Audio y subtítulos" to { showAudioSubsPanel("Audio") },
            "Imagen y pantalla" to { showImagePanel() },
            "Herramientas de reproducción" to { showPlaybackTools() },
            "Ajustes" to { showPlayerSettings() },
            "Acerca de MPM Player" to {
                MaterialAlertDialogBuilder(this).setTitle("MPM Player")
                    .setMessage("Reproductor multimedia para Android")
                    .setPositiveButton("Aceptar", null).show()
            }
        ))
    }

    private fun showTopMenu(anchor: View, section: String) {
        val items = mutableListOf<Pair<String, () -> Unit>>()
        when (section) {
            "Archivo" -> {
                items += "Abrir video" to { pickFile() }
                items += "Abrir transmisión de red…" to { showNetworkStreamDialog() }
                items += "Abrir audio" to { pickAudio() }
                items += "Abrir subtítulo" to { pickExternalSubtitle() }
                items += "Lista de reproducción" to { showPlaylist() }
                items += "Archivos recientes" to { showRecentFiles() }
                items += "Información del medio" to { showMediaInfo() }
                items += "Estadísticas de reproducción" to { showStatisticsPanel() }
                items += "Cerrar archivo" to { stopPlaybackToLibrary() }
            }
            "Ver" -> {
                items += "Relación de aspecto" to { showAspectMenu() }
                items += (if (orientationLocked) "Desbloquear orientación" else "Bloquear orientación") to { toggleOrientationLock() }
                items += (if (displayUnderNotch) "✓  Video bajo el notch" else "Video bajo el notch") to {
                    displayUnderNotch = !displayUnderNotch
                    getSharedPreferences("mpm_player", MODE_PRIVATE).edit()
                        .putBoolean("display_under_notch", displayUnderNotch).apply()
                    applyDisplayUnderNotch()
                    showOsd(if (displayUnderNotch) "Video bajo el notch activado" else "Video bajo el notch desactivado")
                }
                items += "Pantalla completa" to { enterImmersiveMode() }
                items += "Información del medio…" to { showMediaInfo() }
                items += "Estadísticas de reproducción…" to { showStatisticsPanel() }
                items += "Controles de color…" to { showVideoColorDialog() }
                items += "Imagen y relación de aspecto…" to { showImagePanel() }
                items += "Tomar captura de pantalla" to { takeScreenshot() }
                items += "Lista de reproducción" to { showPlaylist() }
                items += "Emitir a dispositivo…" to { showCastDialog() }
            }
            "Reproducir" -> {
                items += "Reproducir / Pausar" to {
                    mediaPlayer?.let { player -> if (player.isPlaying) player.pause() else player.play() }
                }
                items += "Detener" to {
                    savePlaybackProgress()
                    mediaPlayer?.stop()
                    releaseCurrentAssetDescriptor()
                    welcomeScreen.visibility = View.VISIBLE
                    renderLibrary(libraryMode)
                    txtStatus.text = "Detenido"
                }
                items += "Controles de color…" to { showVideoColorDialog() }
                items += "Velocidad…" to { showSpeedMenu() }
                items += "Modo de reproducción…" to { showPlaybackModeMenu() }
                items += "Reducir velocidad (0,1×)" to {
                    mediaPlayer?.let { player -> player.rate = (player.rate - 0.1f).coerceAtLeast(0.25f); showOsd("Velocidad: %.2f×".format(Locale.US, player.rate)) }
                }
                items += "Aumentar velocidad (0,1×)" to {
                    mediaPlayer?.let { player -> player.rate = (player.rate + 0.1f).coerceAtMost(4.0f); showOsd("Velocidad: %.2f×".format(Locale.US, player.rate)) }
                }
                items += "Volumen +" to {
                    mediaPlayer?.let { player -> player.volume = (player.volume + 5).coerceAtMost(200); showOsd("Volumen: ${player.volume}%") }
                }
                items += "Volumen -" to {
                    mediaPlayer?.let { player -> player.volume = (player.volume - 5).coerceAtLeast(0); showOsd("Volumen: ${player.volume}%") }
                }
                items += "Silenciar / activar sonido" to {
                    mediaPlayer?.let { player ->
                        val muted = player.volume > 0
                        player.volume = if (muted) 0 else 100
                        showOsd(if (muted) "Silenciado" else "Sonido activado")
                    }
                }
                items += "Ir a un tiempo…" to { showJumpToTime() }
                items += "Herramientas A-B…" to { showPlaybackTools() }
                items += "Sincronización de subtítulos…" to { showSubtitleDelayDialog() }
                items += "Audio y subtítulos…" to { showAudioSubsPanel("Audio") }
                items += "Temporizador de apagado…" to { showSleepTimer() }
                items += "Información del medio…" to { showMediaInfo() }
                items += "Estadísticas de reproducción…" to { showStatisticsPanel() }
                items += "Archivo anterior" to { playAdjacentFile(-1) }
                items += "Archivo siguiente" to { playAdjacentFile(1) }
            }
            "Navegar" -> {
                items += "Ir al inicio" to {
                    mediaPlayer?.let { player -> player.time = 0L; showOsd("Inicio del vídeo") }
                }
                items += "Retroceder 10 segundos" to {
                    mediaPlayer?.let { player -> player.time = (player.time - 10000L).coerceAtLeast(0L) }
                }
                items += "Retroceder 30 segundos" to {
                    mediaPlayer?.let { player -> player.time = (player.time - 30000L).coerceAtLeast(0L) }
                }
                items += "Retroceder 1 minuto" to {
                    mediaPlayer?.let { player -> player.time = (player.time - 60000L).coerceAtLeast(0L) }
                }
                items += "Avanzar 10 segundos" to {
                    mediaPlayer?.let { player -> player.time = (player.time + 10000L).coerceAtMost(player.length) }
                }
                items += "Avanzar 30 segundos" to {
                    mediaPlayer?.let { player -> player.time = (player.time + 30000L).coerceAtMost(player.length) }
                }
                items += "Avanzar 1 minuto" to {
                    mediaPlayer?.let { player -> player.time = (player.time + 60000L).coerceAtMost(player.length) }
                }
                items += "Ir al final" to {
                    mediaPlayer?.let { player ->
                        val end = player.length
                        if (end > 0L) player.time = (end - 1000L).coerceAtLeast(0L)
                        showOsd("Final del vídeo")
                    }
                }
                items += "Pistas de audio…" to { showAudioSubsPanel("Audio") }
                items += "Pistas de subtítulos…" to { showAudioSubsPanel("Subs") }
                items += "Sincronización de subtítulos…" to { showSubtitleDelayDialog() }
                items += "Archivo anterior" to { playAdjacentFile(-1) }
                items += "Archivo siguiente" to { playAdjacentFile(1) }
                items += "Lista de reproducción" to { showPlaylist() }
                items += "Ir a un tiempo…" to { showJumpToTime() }
                items += "Archivos recientes" to { showRecentFiles() }
            }
            "Favoritos" -> {
                items += "Guardar video actual" to { saveFavorite() }
                items += "Abrir favoritos" to { showFavorites() }
            }
            "Ayuda" -> {
                items += "Ayuda y controles" to { showPlayerHelp() }
                items += "Información del medio" to { showMediaInfo() }
                items += "Estadísticas de reproducción" to { showStatisticsPanel() }
                items += "Licencias de código abierto…" to { showLicensesDialog() }
                items += "Acerca de MPM Player" to {
                    MaterialAlertDialogBuilder(this).setTitle("MPM Player")
                        .setMessage("Reproductor multimedia para Android basado en libmpv. Interfaz y controles inspirados en MPC-HC; no es una versión oficial de MPC-HC.")
                        .setPositiveButton("Aceptar", null).show()
                }
            }
        }
        showMpmMenu(anchor, section.uppercase(), items)
    }

    private fun showMpmMenu(anchor: View, heading: String, items: List<Pair<String, () -> Unit>>) {
        if (items.isEmpty()) return
        val dialog = android.app.Dialog(this)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xFF242424.toInt())
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), 0xFF484848.toInt())
            }
        }
        panel.addView(TextView(this).apply {
            text = heading
            setTextColor(0xFFBFC6CD.toInt())
            textSize = 11f
            letterSpacing = 0.12f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(dp(10), dp(8), dp(10), dp(12))
        })
        val scroll = android.widget.ScrollView(this).apply { isFillViewport = false }
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        items.forEachIndexed { index, item ->
            val row = TextView(this).apply {
                text = item.first
                setTextColor(0xFFE8EDF4.toInt())
                textSize = 14f
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(11), dp(12), dp(11))
                minHeight = dp(44)
                isClickable = true
                isFocusable = true
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(0xFF292929.toInt())
                    cornerRadius = dp(10).toFloat()
                }
                setOnClickListener {
                    dialog.dismiss()
                    item.second.invoke()
                }
            }
            rows.addView(row, LinearLayout.LayoutParams(-1, -2).apply {
                if (index > 0) topMargin = dp(5)
            })
        }
        scroll.addView(rows)
        panel.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        dialog.setContentView(panel)
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0x00000000))
        dialog.show()
        val maxHeight = (resources.displayMetrics.heightPixels * 0.78f).toInt()
        dialog.window?.setLayout(minOf(dp(320), resources.displayMetrics.widthPixels - dp(28)), maxHeight)
        dialog.window?.setGravity(android.view.Gravity.END or android.view.Gravity.CENTER_VERTICAL)
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        dialog.window?.attributes = dialog.window?.attributes?.apply { dimAmount = 0.48f }
    }

    private fun getPlayerTitle(uri: Uri): String {
        val fullName = getDisplayName(uri)
        val name = fullName.substringBeforeLast('.', fullName).trim()
        if (name.length <= 48) return name
        return name.take(22) + "…" + name.takeLast(22)
    }

    private fun setControlsVisible(visible: Boolean) {
        val shouldShow = visible && !isLibraryVisible
        isControlsVisible = shouldShow
        val state = if (shouldShow) View.VISIBLE else View.GONE
        topBar.visibility = state
        bottomBar.visibility = state
        // MPM mantiene el control principal en la fila inferior, sin botones flotantes duplicados.
        centerControls.visibility = View.GONE
        val narrowPortrait = resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE &&
            resources.displayMetrics.widthPixels / resources.displayMetrics.density < 390f
        btnScreenshotFloat.visibility = if (shouldShow && !narrowPortrait && currentUri != null &&
            getSharedPreferences("mpm_player", MODE_PRIVATE).getBoolean("floating_screenshot", false)) View.VISIBLE else View.GONE
        handler.removeCallbacks(controlsHideRunnable)
        if (shouldShow && mediaPlayer?.isPlaying == true) handler.postDelayed(controlsHideRunnable, 3500L)
    }

    private fun applyResponsiveControls() {
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val bottom = bottomBar as? LinearLayout ?: return
        val densityWidth = resources.displayMetrics.widthPixels / resources.displayMetrics.density
        val compactPortrait = !landscape && densityWidth < 390f

        bottom.setPadding(
            dp(if (landscape) 14 else 10), dp(if (landscape) 1 else 2),
            dp(if (landscape) 14 else 10), dp(if (landscape) 2 else 3)
        )
        bottom.getChildAt(0)?.let { row ->
            row.layoutParams = row.layoutParams.apply { height = dp(if (landscape) 22 else 22) }
        }
        seekBar.layoutParams = seekBar.layoutParams.apply { height = dp(if (landscape) 14 else 18) }
        bottom.findViewById<View>(R.id.playerControlsRow)?.let { row ->
            row.layoutParams = row.layoutParams.apply { height = dp(if (landscape) 52 else 46) }
        }

        // Keep each control group inside its own third of the row. On narrow
        // portrait screens Cast stays available in the main menu, avoiding overlap.
        // The compact MPC-HC toolbar is sized to fit common phone widths in landscape.
        // On very narrow portrait layouts, secondary actions remain available from the menus.
        val wideToolbar = landscape && densityWidth >= 600f
        val prefs = getSharedPreferences("mpm_player", MODE_PRIVATE)
        val showFileNavigation = prefs.getBoolean("toolbar_file_navigation", true)
        val leftWidths = if (wideToolbar && showFileNavigation) intArrayOf(38, 42, 38, 38, 38)
            else intArrayOf(0, 36, 36, 36, 0)
        val centerWidths = intArrayOf(if (landscape) 48 else 42)
        val rightWidths = if (wideToolbar)
            intArrayOf(38, 38, 72, 38, 48,
                if (prefs.getBoolean("toolbar_playlist", true)) 34 else 0,
                if (prefs.getBoolean("toolbar_shuffle", true)) 34 else 0,
                if (prefs.getBoolean("toolbar_repeat", true)) 34 else 0,
                if (prefs.getBoolean("toolbar_info", true)) 34 else 0,
                if (prefs.getBoolean("toolbar_fullscreen", true)) 34 else 0,
                0, 0, 34)
        else intArrayOf(34, 34, 58, 34, 40, 0, 0, 0, 0, 0, 0, 0, 34)
        val groups = listOf(
            R.id.playerControlsLeft to leftWidths,
            R.id.playerControlsCenter to centerWidths,
            R.id.playerControlsRight to rightWidths
        )
        groups.forEach { (groupId, widths) ->
            bottom.findViewById<LinearLayout>(groupId)?.let { group ->
                widths.forEachIndexed { index, width ->
                    group.getChildAt(index)?.let { child ->
                        child.visibility = if (width == 0) View.GONE else View.VISIBLE
                        child.layoutParams = child.layoutParams.apply {
                            this.width = dp(width)
                            this.height = dp(if (landscape) 50 else 44)
                        }
                        if (child is ImageButton) child.setPadding(dp(if (landscape) 4 else 5), dp(4), dp(if (landscape) 4 else 5), dp(4))
                    }
                }
            }
        }
        // The floating screenshot action is intentionally hidden on narrow
        // portrait layouts so it cannot cover the video or transport controls.
        btnScreenshotFloat.visibility = if (
            !compactPortrait && isControlsVisible && currentUri != null &&
            getSharedPreferences("mpm_player", MODE_PRIVATE).getBoolean("floating_screenshot", false)
        ) View.VISIBLE else View.GONE

        topBar.layoutParams = topBar.layoutParams.apply { height = dp(78) }
    }

    private fun togglePlayback() {
        val player = mediaPlayer ?: return
        if (player.isPlaying) player.pause() else player.play()
    }

    private fun seekBy(seconds: Int) {
        val player = mediaPlayer ?: return
        val target = (player.time + seconds * 1000L).coerceAtLeast(0L)
        player.time = if (player.length > 0L) target.coerceAtMost(player.length) else target
        showOsd((if (seconds < 0) "−" else "+") + kotlin.math.abs(seconds) + " s · " + formatTime(player.time))
    }

    private fun initViews() {
        videoLayout = findViewById(R.id.videoLayout)
        welcomeScreen = findViewById(R.id.welcomeScreen)
        libraryItems = findViewById(R.id.libraryItems)
        libraryHeading = findViewById(R.id.libraryHeading)
        librarySubtitle = findViewById(R.id.librarySubtitle)
        topBar = findViewById(R.id.topBar)
        findViewById<ImageButton>(R.id.btnPlayerBack).setOnClickListener {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            rotationMode = 2
            savePlaybackProgress()
            mediaPlayer?.pause()
            welcomeScreen.visibility = View.VISIBLE
            setControlsVisible(false)
            renderLibrary(libraryMode)
            showSystemBars()
        }
        bottomBar = findViewById(R.id.bottomBar)
        centerControls = findViewById(R.id.centerControls)
        btnCenterPlay = findViewById(R.id.btnCenterPlay)
        txtStatus = findViewById(R.id.txtStatus)
        txtDecoderInfo = findViewById(R.id.txtDecoderInfo)
        txtTime = findViewById(R.id.txtTime)
        txtRemaining = findViewById(R.id.txtRemaining)
        btnScreenshotFloat = findViewById(R.id.btnScreenshotFloat)
        volumeSeekBar = findViewById(R.id.volumeSeekBar)
        findViewById<ImageButton>(R.id.btnOrientationLock).setOnClickListener { toggleOrientationLock() }
        findViewById<ImageButton>(R.id.btnStopIcon).setOnClickListener { stopPlaybackToLibrary() }
        findViewById<ImageButton>(R.id.btnPreviousFile).setOnClickListener { playAdjacentFile(-1) }
        findViewById<ImageButton>(R.id.btnNextFile).setOnClickListener { playAdjacentFile(1) }
        findViewById<ImageButton>(R.id.btnPlaylistToolbar).setOnClickListener { showPlaylist() }
        findViewById<ImageButton>(R.id.btnShuffleToolbar).setOnClickListener { toggleShuffleMode() }
        findViewById<ImageButton>(R.id.btnRepeatToolbar).setOnClickListener { toggleRepeatMode() }
        findViewById<ImageButton>(R.id.btnInfoToolbar).setOnClickListener { showMediaInfo() }
        findViewById<ImageButton>(R.id.btnFullscreenToolbar).setOnClickListener {
            if (immersiveMode) showSystemBars() else enterImmersiveMode()
        }
        updateOrientationLockIcon()
        volumeSeekBar.max = 200
        volumeSeekBar.progress = (mediaPlayer?.volume ?: 100).coerceIn(0, 200)
        volumeSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) mediaPlayer?.volume = progress
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
        topBar.visibility = View.GONE
        bottomBar.visibility = View.GONE
        centerControls.visibility = View.GONE
        btnScreenshotFloat.visibility = View.GONE
        seekIntervalSeconds = getSharedPreferences("mpm_player", MODE_PRIVATE).getInt("seek_interval_seconds", 5)
        playbackMode = getSharedPreferences("mpm_player", MODE_PRIVATE).getInt("playback_mode", 0).coerceIn(0, 3)
        txtOsd = findViewById(R.id.txtOsd)
        seekBar = findViewById(R.id.seekBar)
        btnPlay = findViewById(R.id.btnPlay)
        btnHwSw = findViewById(R.id.btnHwSw)
        btnSpeed = findViewById(R.id.btnSpeed)

        findViewById<ImageButton>(R.id.btnAudioTrack).setOnClickListener { showAudioSubsPanel("Audio") }
        findViewById<ImageButton>(R.id.btnCastBottom).setOnClickListener { showCastDialog() }
        findViewById<ImageButton>(R.id.btnSubtitleTrack).setOnClickListener { showAudioSubsPanel("Subs") }

        findViewById<Button>(R.id.btnMainMenu).setOnClickListener { showMainMenu(it) }
        findViewById<Button>(R.id.btnMenuArchivo).setOnClickListener { showTopMenu(it, "Archivo") }
        findViewById<Button>(R.id.btnMenuVer).setOnClickListener { showTopMenu(it, "Ver") }
        findViewById<Button>(R.id.btnMenuReproducir).setOnClickListener { showTopMenu(it, "Reproducir") }
        findViewById<Button>(R.id.btnMenuNavegar).setOnClickListener { showTopMenu(it, "Navegar") }
        findViewById<Button>(R.id.btnMenuFavoritos).setOnClickListener { showTopMenu(it, "Favoritos") }
        findViewById<Button>(R.id.btnMenuAyuda).setOnClickListener { showTopMenu(it, "Ayuda") }
        findViewById<Button>(R.id.btnLibraryMenuArchivo).setOnClickListener { showTopMenu(it, "Archivo") }
        findViewById<Button>(R.id.btnLibraryMenuVer).setOnClickListener { showTopMenu(it, "Ver") }
        findViewById<Button>(R.id.btnLibraryMenuReproducir).setOnClickListener { showTopMenu(it, "Reproducir") }
        findViewById<Button>(R.id.btnLibraryMenuNavegar).setOnClickListener { showTopMenu(it, "Navegar") }
        findViewById<Button>(R.id.btnLibraryMenuFavoritos).setOnClickListener { showTopMenu(it, "Favoritos") }
        findViewById<Button>(R.id.btnLibraryMenuAyuda).setOnClickListener { showTopMenu(it, "Ayuda") }

        findViewById<Button>(R.id.btnLibraryOpen).setOnClickListener { pickFile() }
        findViewById<Button>(R.id.btnLibraryNetwork).setOnClickListener { showNetworkStreamDialog() }
        findViewById<Button>(R.id.btnLibraryRefresh).setOnClickListener { refreshLibrary() }
        findViewById<Button>(R.id.btnLibrarySettings).setOnClickListener { showPlayerSettings() }
        findViewById<Button>(R.id.btnLibraryVideos).setOnClickListener { renderLibrary("Videos") }
        findViewById<Button>(R.id.btnLibraryFolders).setOnClickListener { renderLibrary("Carpetas") }
        findViewById<Button>(R.id.btnLibraryRecent).setOnClickListener { renderLibrary("Recientes") }
        findViewById<Button>(R.id.btnLibraryFavorites).setOnClickListener { renderLibrary("Favoritos") }
        findViewById<Button>(R.id.btnLibraryPlaylist).setOnClickListener { showPlaylist() }
        findViewById<EditText>(R.id.librarySearch).addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) {
                librarySearchQuery = text?.toString()?.trim().orEmpty()
                renderLibrary(libraryMode)
            }
            override fun afterTextChanged(editable: android.text.Editable?) = Unit
        })
        btnScreenshotFloat.setOnClickListener { takeScreenshot() }
        findViewById<ImageButton>(R.id.btnAudioTrack).setOnClickListener { showAudioSubsPanel("Audio") }
        btnScreenshotFloat.visibility = if (getSharedPreferences("mpm_player", MODE_PRIVATE).getBoolean("floating_screenshot", false) && isControlsVisible) View.VISIBLE else View.GONE
        findViewById<ImageButton>(R.id.btnRotateBottom).setOnClickListener { toggleOrientationLock() }

        btnPlay.setOnClickListener { togglePlayback() }
        btnCenterPlay.setOnClickListener { togglePlayback() }
        findViewById<Button>(R.id.btnPause).setOnClickListener { mediaPlayer?.pause() }

        findViewById<Button>(R.id.btnStop).setOnClickListener { stopPlaybackToLibrary() }

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { seekBy(-seekIntervalSeconds) }

        findViewById<ImageButton>(R.id.btnForward).setOnClickListener { seekBy(seekIntervalSeconds) }

        btnSpeed.setOnClickListener {
            speedIndex = (speedIndex + 1) % speeds.size
            val spd = speeds[speedIndex]
            mediaPlayer?.rate = spd
            btnSpeed.text = String.format(Locale.US, "%.2f×", spd)
            showOsd("Velocidad: ${spd}X")
        }

        btnHwSw.setOnClickListener {
            isHw = !isHw
            updateDecoderUi()
            showOsd(if (isHw) "Decodificador Hardware (HW)" else "Decodificador Software (SW)")
            currentUri?.let { u ->
                val pos = mediaPlayer?.time ?: 0L
                rebuildPlayer()
                play(u, pos)
            }
        }

        applyResponsiveControls()
        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser && mediaPlayer != null) {
                    val len = mediaPlayer!!.length
                    if (len > 0) {
                        val t = (len * (progress / 1000f)).toLong()
                        txtTime.text = formatTime(t)
                        txtRemaining.text = "-${formatTime((len - t).coerceAtLeast(0L))}"
                    }
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) { isSeeking = true }
            override fun onStopTrackingTouch(sb: SeekBar?) {
                isSeeking = false
                mediaPlayer?.let { p ->
                    if (p.length > 0) p.time = (p.length * (seekBar.progress / 1000f)).toLong()
                }
            }
        })
    }

    private fun ensureLibraryPermission() {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) refreshLibrary()
        else ActivityCompat.requestPermissions(this, arrayOf(permission), 9042)
    }
    private fun showLibraryEmpty(message: String) {
        libraryItems.removeAllViews()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            setPadding(dp(24), dp(38), dp(24), dp(38))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xFF242424.toInt())
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), 0xFF505050.toInt())
            }
        }
        panel.addView(TextView(this).apply {
            text = "▶"
            gravity = android.view.Gravity.CENTER
            textSize = 30f
            setTextColor(0xFFBFC6CD.toInt())
        }, LinearLayout.LayoutParams(-1, dp(48)))
        panel.addView(TextView(this).apply {
            text = message
            gravity = android.view.Gravity.CENTER
            textSize = 14f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(0xFFF1F4F8.toInt())
            setPadding(0, dp(10), 0, dp(5))
        }, LinearLayout.LayoutParams(-1, -2))
        panel.addView(TextView(this).apply {
            text = "Abre un archivo para empezar a reproducir"
            gravity = android.view.Gravity.CENTER
            textSize = 12f
            setTextColor(0xFFAAAAAA.toInt())
        }, LinearLayout.LayoutParams(-1, -2))
        libraryItems.addView(panel, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(0, dp(8), 0, dp(8))
        })
    }
    private fun refreshLibrary() {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
            ensureLibraryPermission()
            return
        }
        val requestId = libraryRequestId.incrementAndGet()
        librarySubtitle.text = "Actualizando biblioteca…"
        libraryExecutor.execute {
            val found = mutableListOf<LibraryVideo>()
            val base = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            val cols = mutableListOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.DURATION)
            if (Build.VERSION.SDK_INT >= 29) cols.add(MediaStore.Video.Media.RELATIVE_PATH)
            try {
                contentResolver.query(base, cols.toTypedArray(), null, null, MediaStore.Video.Media.DATE_ADDED + " DESC")?.use { cur ->
                    val id = cur.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                    val name = cur.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                    val duration = cur.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                    val folder = if (Build.VERSION.SDK_INT >= 29) cur.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH) else -1
                    while (cur.moveToNext()) {
                        val path = if (folder >= 0) cur.getString(folder).orEmpty().trimEnd('/') else "Almacenamiento interno"
                        found.add(LibraryVideo(android.content.ContentUris.withAppendedId(base, cur.getLong(id)), cur.getString(name) ?: "Vídeo", cur.getLong(duration), path.ifBlank { "Almacenamiento interno" }))
                    }
                }
            } catch (e: Exception) {
                Log.e("MPM_PLAYER", "Error al leer biblioteca", e)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || requestId != libraryRequestId.get()) return@runOnUiThread
                libraryVideos.clear()
                libraryVideos.addAll(found)
                renderLibrary(libraryMode)
            }
        }
    }
    private fun renderLibrary(mode: String) {
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        rotationMode = 2
        orientationLocked = false
        updateOrientationLockIcon()
        isLibraryVisible = true
        handler.removeCallbacks(controlsHideRunnable)
        // Keep the paused libmpv session alive, but remove its surface and touch target
        // completely while the library is the active screen.
        videoLayout.visibility = View.GONE
        libraryMode = mode; libraryItems.removeAllViews()
        topBar.visibility = View.GONE
        bottomBar.visibility = View.GONE
        centerControls.visibility = View.GONE
        btnScreenshotFloat.visibility = View.GONE
        val prefs = getSharedPreferences("mpm_player", MODE_PRIVATE)
        val recent = prefs.getString("recent_files_ordered", "")?.split("\\n")?.filter { it.isNotBlank() }.orEmpty()
        val favorites = prefs.getStringSet("favorites", emptySet()).orEmpty()
        val chosenBase = when (mode) {
            "Recientes" -> { val map = libraryVideos.associateBy { it.uri.toString() }; recent.mapNotNull { map[it] } }
            "Favoritos" -> libraryVideos.filter { favorites.contains(it.uri.toString()) }
            else -> libraryVideos
        }
        val query = librarySearchQuery.lowercase(Locale.ROOT)
        val chosen = if (query.isBlank()) chosenBase else chosenBase.filter {
            it.name.lowercase(Locale.ROOT).contains(query) || it.folder.lowercase(Locale.ROOT).contains(query)
        }
        libraryHeading.text = when (mode) {
            "Carpetas" -> if (selectedFolder.isBlank()) "Carpetas" else selectedFolder.substringAfterLast('/')
            "Recientes" -> "Vistos recientemente"
            "Favoritos" -> "Tus favoritos"
            else -> "Tu biblioteca"
        }
        librarySubtitle.text = when (mode) {
            "Carpetas" -> "Explora tus vídeos por ubicación"
            "Recientes" -> "${chosen.size} vídeos reproducidos"
            "Favoritos" -> "${chosen.size} vídeos guardados"
            else -> "${libraryVideos.size} vídeos en tu dispositivo"
        }
        val ids = listOf(R.id.btnLibraryVideos, R.id.btnLibraryFolders, R.id.btnLibraryRecent, R.id.btnLibraryFavorites)
        val active = when (mode) { "Carpetas" -> R.id.btnLibraryFolders; "Recientes" -> R.id.btnLibraryRecent; "Favoritos" -> R.id.btnLibraryFavorites; else -> R.id.btnLibraryVideos }
        ids.forEach { id ->
            val selected = id == active
            findViewById<Button>(id).apply {
                setTextColor(if (selected) 0xFFBFC6CD.toInt() else 0xFFBDBDBD.toInt())
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(if (selected) 0xFF414141.toInt() else 0x00000000)
                    cornerRadius = dp(18).toFloat()
                    if (selected) setStroke(dp(1), 0xFF666666.toInt())
                }
            }
        }
        if (mode == "Carpetas") {
            if (selectedFolder.isNotBlank()) {
                libraryItems.addView(TextView(this).apply {
                    text = "‹   Todas las carpetas"
                    textSize = 13f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setTextColor(0xFFBFC6CD.toInt())
                    setPadding(dp(8), dp(10), 0, dp(15))
                    setOnClickListener { selectedFolder = ""; renderLibrary("Carpetas") }
                })
                libraryVideos.filter { it.folder == selectedFolder }.forEach { addLibraryVideoRow(it) }
            } else {
                val folders = libraryVideos.map { it.folder }.distinct().filter { query.isBlank() || it.lowercase(Locale.ROOT).contains(query) }.sorted()
                if (folders.isEmpty()) showLibraryEmpty("No se encontraron carpetas con vídeos")
                folders.forEach { folder ->
                    val count = libraryVideos.count { it.folder == folder }
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = android.view.Gravity.CENTER_VERTICAL
                        setPadding(dp(16), dp(14), dp(16), dp(14))
                        background = android.graphics.drawable.GradientDrawable().apply {
                            setColor(0xFF242424.toInt()); cornerRadius = dp(14).toFloat()
                            setStroke(dp(1), 0xFF505050.toInt())
                        }
                        isClickable = true; isFocusable = true
                        setOnClickListener { selectedFolder = folder; renderLibrary("Carpetas") }
                    }
                    row.addView(TextView(this).apply {
                        text = "▰"; textSize = 22f; setTextColor(0xFFBFC6CD.toInt())
                        gravity = android.view.Gravity.CENTER
                    }, LinearLayout.LayoutParams(dp(38), dp(42)))
                    val details = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0) }
                    details.addView(TextView(this).apply {
                        text = folder.substringAfterLast('/'); textSize = 14f
                        setTypeface(null, android.graphics.Typeface.BOLD); setTextColor(0xFFF2F4F7.toInt())
                    })
                    details.addView(TextView(this).apply {
                        text = "$count vídeos"; textSize = 11f; setTextColor(0xFFAAAAAA.toInt())
                        setPadding(0, dp(4), 0, 0)
                    })
                    row.addView(details, LinearLayout.LayoutParams(0, -2, 1f))
                    row.addView(TextView(this).apply { text = "›"; textSize = 24f; setTextColor(0xFF999999.toInt()) })
                    libraryItems.addView(row, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(5), 0, dp(5)) })
                }
            }
            return
        }
        if (chosen.isEmpty()) {
            showLibraryEmpty(when (mode) {
                "Favoritos" -> "Todavía no tienes favoritos"
                "Recientes" -> "Aún no has reproducido vídeos"
                else -> if (query.isNotBlank()) "No hay resultados para tu búsqueda" else "No se encontraron vídeos en el dispositivo"
            })
            return
        }
        chosen.forEach { addLibraryVideoRow(it) }
    }
    private fun addLibraryVideoRow(video: LibraryVideo) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(9), dp(9), dp(12), dp(9))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xFF242424.toInt())
                cornerRadius = dp(15).toFloat()
                setStroke(dp(1), 0xFF505050.toInt())
            }
            isClickable = true
            isFocusable = true
        }
        val thumbFrame = android.widget.FrameLayout(this).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xFF303030.toInt()); cornerRadius = dp(10).toFloat()
            }
            clipToOutline = true
        }
        val thumb = ImageView(this).apply {
            layoutParams = android.widget.FrameLayout.LayoutParams(-1, -1)
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(0xFF303030.toInt())
            setImageResource(R.drawable.mpm_ic_play)
        }
        thumbFrame.addView(thumb)
        thumbFrame.addView(TextView(this).apply {
            text = "▶"
            gravity = android.view.Gravity.CENTER
            textSize = 12f
            setTextColor(0xFFFFFFFF.toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0x990B0E13.toInt()); shape = android.graphics.drawable.GradientDrawable.OVAL
            }
        }, android.widget.FrameLayout.LayoutParams(dp(28), dp(28), android.view.Gravity.CENTER))
        row.addView(thumbFrame, LinearLayout.LayoutParams(dp(126), dp(78)))
        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(13), 0, dp(4), 0)
        }
        info.addView(TextView(this).apply {
            text = video.name
            textSize = 13.5f
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(0xFFF3F5F8.toInt())
        })
        info.addView(TextView(this).apply {
            text = formatTime(video.duration) + "   ·   " + video.folder.substringAfterLast('/')
            textSize = 10.5f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(0xFFAAAAAA.toInt())
            setPadding(0, dp(6), 0, 0)
        })
        row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        row.setOnClickListener { playlist.clear(); playlist.add(video.uri); playlistIndex = 0; play(video.uri) }
        row.setOnLongClickListener {
            MaterialAlertDialogBuilder(this).setTitle(video.name).setItems(arrayOf("Reproducir", "Añadir a favoritos", "Información")) { _, which ->
                when (which) {
                    0 -> { playlist.clear(); playlist.add(video.uri); playlistIndex = 0; play(video.uri) }
                    1 -> {
                        val set = getSharedPreferences("mpm_player", MODE_PRIVATE).getStringSet("favorites", emptySet())?.toMutableSet() ?: mutableSetOf()
                        set.add(video.uri.toString())
                        getSharedPreferences("mpm_player", MODE_PRIVATE).edit().putStringSet("favorites", set).apply()
                        renderLibrary(libraryMode)
                    }
                    2 -> { currentUri = video.uri; showMediaInfo() }
                }
            }.show()
            true
        }
        libraryItems.addView(row, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(5), 0, dp(5)) })
        if (Build.VERSION.SDK_INT >= 29) thumbnailExecutor.execute {
            try {
                val bmp = contentResolver.loadThumbnail(video.uri, android.util.Size(dp(126), dp(78)), null)
                runOnUiThread { if (!isDestroyed && thumb.parent != null) thumb.setImageBitmap(bmp) }
            } catch (e: Exception) { Log.d("MPM_PLAYER", "Miniatura no disponible: ${video.name}") }
        }
    }

    private fun initPlayer() {
        val opts = ArrayList<String>()
        opts.add("--file-caching=2000")
        opts.add("--network-caching=2000")
        opts.add("--avcodec-threads=4")
        opts.add("--avcodec-fast")
        // LibVLC se reserva para la emisión a dispositivos; la decodificación local usa libmpv.
        // En modo software se desactiva explícitamente la aceleración.
        if (!isHw) {
            opts.add("--avcodec-hw=none")
        }

        libVLC = runCatching { LibVLC(this, opts) }.onFailure { Log.w("MPM_PLAYER", "La emisión a dispositivos no está disponible", it) }.getOrNull()
        mediaPlayer = MediaPlayer(this, libVLC, isHw)

        mediaPlayer?.setEventListener { ev ->
            val eventType = ev.type
            val eventTime = if (eventType == MediaPlayer.Event.TimeChanged) ev.timeChanged else 0L
            handler.post {
                if (isFinishing || isDestroyed) return@post
            val eventName = when (eventType) {
                MediaPlayer.Event.Opening -> "Opening"
                MediaPlayer.Event.Buffering -> "Buffering"
                MediaPlayer.Event.Playing -> "Playing"
                MediaPlayer.Event.Paused -> "Paused"
                MediaPlayer.Event.Stopped -> "Stopped"
                MediaPlayer.Event.EndReached -> "EndReached"
                MediaPlayer.Event.EncounteredError -> "EncounteredError"
                else -> "Event-${eventType}"
            }
            playbackEvents.add(eventName)
            if (playbackEvents.size > 20) playbackEvents.removeAt(0)
            Log.d("MPM_PLAYER", "MPV event: $eventName")
            when (eventType) {
                MediaPlayer.Event.Opening -> {
                    Log.i("MPM_STARTUP", "libmpv Opening · URI=$currentUri")
                    txtStatus.text = "Abriendo vídeo…"
                }
                MediaPlayer.Event.Playing -> {
                    isPreparingPlayback = false
                    Log.i("MPM_STARTUP", "Reproducción confirmada · URI=$currentUri · videoTracks=${runCatching { mediaPlayer?.videoTracks?.size ?: 0 }.getOrDefault(-1)} · audioTracks=${runCatching { mediaPlayer?.audioTracks?.size ?: 0 }.getOrDefault(-1)}")
                    isLibraryVisible = false
                    welcomeScreen.visibility = View.GONE
                    txtStatus.text = currentUri?.let { getPlayerTitle(it) } ?: "Reproduciendo"
                    btnPlay.setImageResource(R.drawable.mpm_ic_pause)
                    btnPlay.contentDescription = "Pausar"
                    btnCenterPlay.setImageResource(R.drawable.mpm_ic_play)
                    // Hide Android system bars during playback for an edge-to-edge desktop-style player.
                    enterImmersiveMode()
                    setControlsVisible(true)
                }
                MediaPlayer.Event.Paused -> {
                    if (isLibraryVisible) {
                        setControlsVisible(false)
                    } else {
                    txtStatus.text = currentUri?.let { getPlayerTitle(it) } ?: "Pausa"
                    btnPlay.setImageResource(R.drawable.mpm_ic_play)
                    btnPlay.contentDescription = "Reproducir"
                    btnCenterPlay.setImageResource(R.drawable.mpm_ic_play)
                    setControlsVisible(true)
                    }
                }
                MediaPlayer.Event.Stopped -> {
                    if (isPreparingPlayback) {
                        Log.d("MPM_PLAYER", "Se ignora Stopped de la sesión anterior durante el cambio de vídeo")
                    } else {
                        isLibraryVisible = true
                        welcomeScreen.visibility = View.VISIBLE
                        setControlsVisible(false)
                        txtStatus.text = "Detenido"
                        btnPlay.setImageResource(R.drawable.mpm_ic_play)
                        btnCenterPlay.setImageResource(R.drawable.mpm_ic_play)
                    }
                }
                MediaPlayer.Event.TimeChanged -> {
                    val t = eventTime
                    val l = mediaPlayer?.length ?: 0L
                    if (l > 0) {
                        if (!isSeeking) {
                            seekBar.progress = ((t.toFloat() / l) * 1000).toInt()
                            txtTime.text = formatTime(t)
                            txtRemaining.text = "-${formatTime((l - t).coerceAtLeast(0L))}"
                        }
                        val a = repeatA
                        val b = repeatB
                        if (a != null && b != null && b > a && t >= b) mediaPlayer?.time = a
                        if (t - lastProgressSaveAt >= 5000L) {
                            lastProgressSaveAt = t
                            savePlaybackProgress()
                        }
                    }
                }
                MediaPlayer.Event.EndReached -> {
                    currentUri?.let { clearPlaybackProgress(it) }
                    val currentIndex = playlistIndex
                    val nextIndex = when {
                        playlist.isEmpty() || currentIndex !in playlist.indices -> -1
                        playbackMode == 2 -> currentIndex
                        playbackMode == 3 && playlist.size > 1 -> {
                            val candidates = playlist.indices.filter { it != currentIndex }
                            candidates.random()
                        }
                        currentIndex < playlist.lastIndex -> currentIndex + 1
                        playbackMode == 1 -> 0
                        else -> -1
                    }
                    if (nextIndex >= 0) {
                        playlistIndex = nextIndex
                        val next = playlist[nextIndex]
                        handler.post {
                            play(next, 0L)
                            showOsd(if (playbackMode == 2) "Repitiendo vídeo" else "Siguiente: " + getDisplayName(next))
                        }
                    } else handler.post { txtStatus.text = "Lista finalizada" }
                }
                MediaPlayer.Event.EncounteredError -> {
                    isPreparingPlayback = false
                    txtStatus.text = "Error al abrir"
                    val report = playbackDiagnostics + "\n\nEventos libmpv: " + playbackEvents.joinToString(" → ") + "\n\nComprueba que el archivo sea accesible y que su formato/códec sea compatible."
                    Log.e("MPM_PLAYER", report)
                    MaterialAlertDialogBuilder(this)
                        .setTitle("Diagnóstico de reproducción")
                        .setMessage(report)
                        .setPositiveButton("Cerrar", null)
                        .show()
                }
            }
            }
        }
        updateDecoderUi()
    }

    private fun rebuildPlayer() {
        stopRendererDiscovery()
        activeRendererName = null
        mediaPlayer?.setRenderer(null)
        mediaPlayer?.stop()
        releaseCurrentAssetDescriptor()
        if (viewsAttached) {
            mediaPlayer?.detachViews()
            viewsAttached = false
        }
        mediaPlayer?.release()
        libVLC?.release()
        initPlayer()
    }

    private fun play(uri: Uri, startPos: Long = -1L) {
        Log.e("MPM_PLAY_TRACE", "play() entry startPos=$startPos uri=$uri thread=${Thread.currentThread().name}")
        isLibraryVisible = false
        if (!orientationLocked) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        videoLayout.visibility = View.VISIBLE
        if (startPos < 0L) {
            Log.e("MPM_PLAY_TRACE", "before getPlaybackProgress thread=${Thread.currentThread().name}")
            val saved = getPlaybackProgress(uri)
            Log.e("MPM_PLAY_TRACE", "after getPlaybackProgress saved=$saved")
            if (saved > 10_000L) {
                val name = getDisplayName(uri)
                MaterialAlertDialogBuilder(this)
                    .setTitle("Continuar reproducción")
                    .setMessage("¿Quieres continuar ${name} desde ${formatTime(saved)} o empezar desde el principio?")
                    .setPositiveButton("Continuar") { _, _ -> play(uri, saved) }
                    .setNegativeButton("Empezar de cero") { _, _ ->
                        clearPlaybackProgress(uri)
                        play(uri, 0L)
                    }
                    .setNeutralButton("Cancelar", null)
                    .show()
                return
            }
            play(uri, 0L)
            return
        }
        if (!viewsAttached) {
            Log.e("MPM_PLAY_TRACE", "before videoLayout.post thread=${Thread.currentThread().name}")
            videoLayout.post {
                Log.e("MPM_PLAY_TRACE", "inside videoLayout.post thread=${Thread.currentThread().name} viewsAttached=$viewsAttached")
                if (isFinishing || isDestroyed) return@post
                val player = mediaPlayer ?: run {
                    isPreparingPlayback = false
                    txtStatus.text = "El subsistema de emisión no está disponible"
                    return@post
                }
                if (!viewsAttached || !player.getVideoOut().areViewsAttached()) {
                    try {
                        Log.e("MPM_PLAY_TRACE", "before attachViews subtitles=true textureView=false")
                        player.attachViews(videoLayout, null, true, false)
                        viewsAttached = player.getVideoOut().areViewsAttached()
                        Log.e("MPM_PLAY_TRACE", "after attachViews attached=$viewsAttached")
                        if (!viewsAttached) throw IllegalStateException("libmpv no pudo asociar la superficie de vídeo")
                    } catch (attachError: Exception) {
                        isPreparingPlayback = false
                        Log.e("MPM_PLAYER", "Error al asociar la superficie de vídeo", attachError)
                        txtStatus.text = "No se pudo preparar la pantalla de vídeo"
                        MaterialAlertDialogBuilder(this)
                            .setTitle("Error de salida de vídeo")
                            .setMessage(attachError.message ?: attachError.javaClass.simpleName)
                            .setPositiveButton("Cerrar", null).show()
                        return@post
                    }
                }
                Log.e("MPM_PLAY_TRACE", "before recursive play")
                play(uri, startPos)
            }
            return
        }

        val requestId = playbackRequestId.incrementAndGet()
        isPreparingPlayback = true
        currentUri = uri
        if (playlistIndex < 0 || playlist.getOrNull(playlistIndex) != uri) {
            playlist.clear()
            playlist.add(uri)
            playlistIndex = 0
        }
        rememberRecent(uri)
        lastProgressSaveAt = 0L
        playbackEvents.clear()
        txtStatus.text = "Preparando vídeo…"
        welcomeScreen.visibility = View.GONE

        // SAF providers and media probing can block, so prepare media off the UI thread.
        playbackExecutor.execute {
            var afd: AssetFileDescriptor? = null
            var media: Media? = null
            try {
                // Stopping a previous native playback session can block; never do it on Android's UI thread.
                try { mediaPlayer?.stop() } catch (stopError: Exception) {
                    Log.w("MPM_PLAYER", "No se pudo detener la sesión anterior", stopError)
                }
                releaseCurrentAssetDescriptor()
                var displayName = "desconocido"
                var fileSize = "desconocido"
                val mimeType = contentResolver.getType(uri) ?: "desconocido"
                try {
                    contentResolver.query(uri, null, null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            val nameIndex = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            val sizeIndex = c.getColumnIndex(OpenableColumns.SIZE)
                            if (nameIndex >= 0) displayName = c.getString(nameIndex) ?: displayName
                            if (sizeIndex >= 0) fileSize = c.getString(sizeIndex) ?: fileSize
                        }
                    }
                } catch (queryError: Exception) {
                    Log.w("MPM_PLAYER", "No se pudieron consultar los metadatos del archivo", queryError)
                }
                // libmpv cannot reliably open every Android content:// provider URI.
                // Keep the provider descriptor alive and let FFmpeg read its process-local FD.
                var playbackPath: String? = null
                if (uri.scheme == "content") {
                    afd = runCatching { contentResolver.openAssetFileDescriptor(uri, "r") }
                        .onFailure { Log.w("MPM_PLAYER", "No se pudo abrir el descriptor del proveedor; se intentará el URI directo", it) }
                        .getOrNull()
                    playbackPath = afd?.takeIf { it.startOffset == 0L }?.let { descriptor ->
                        runCatching {
                            val fd = descriptor.parcelFileDescriptor.fd
                            if (fd >= 0) "/proc/self/fd/$fd" else null
                        }.getOrNull()
                    }
                }
                val preparedMedia = Media(uri, playbackPath)
                media = preparedMedia
                val inputMode = if (playbackPath != null) "descriptor SAF (/proc/self/fd)" else if (uri.scheme == "content") "content:// directo (respaldo)" else "URI directa"
                val descriptorInfo = afd?.let { descriptor ->
                    val statSize = runCatching { descriptor.parcelFileDescriptor.statSize }.getOrDefault(-1L)
                    "AFD startOffset: ${descriptor.startOffset} bytes\nAFD length: ${descriptor.length} bytes\nPFD statSize: $statSize bytes\nFD path: ${playbackPath ?: "no disponible; se usará URI"}"
                } ?: "AFD: no disponible; se usará URI directa"
                val diagnostics = "Archivo: $displayName\nTamaño: $fileSize bytes\nTipo: $mimeType\nURI: $uri\nEsquema: ${uri.scheme}\nEntrada libmpv: $inputMode\n$descriptorInfo\nHW/SW: ${if (isHw) "HW" else "SW"}"
                runOnUiThread {
                    if (isFinishing || isDestroyed || requestId != playbackRequestId.get()) {
                        preparedMedia.release()
                        try { afd?.close() } catch (_: Exception) {}
                        afd = null
                        return@runOnUiThread
                    }
                    try {
                        playbackDiagnostics = diagnostics
                        Log.d("MPM_PLAYER", diagnostics)
                        currentAssetDescriptor = afd
                        afd = null
                        val player = mediaPlayer ?: throw IllegalStateException("MediaPlayer no está disponible")
                        player.media = preparedMedia
                        preparedMedia.release()
                        val playResult = player.play()
                        val colorResult = applyVideoColorSettings()
                        if (colorResult != 0) {
                            Log.w("MPM_PLAYER", "No se pudieron aplicar los ajustes de color al iniciar: $colorResult")
                        }
                        val runtimeSnapshots = mutableListOf<String>()
                        fun runtimeSnapshot(stage: String): String {
                            val activePlayer = mediaPlayer
                            val activeMedia = activePlayer?.media
                            val videoTracks = runCatching { activePlayer?.videoTracks?.size ?: 0 }.getOrDefault(-1)
                            val audioTracks = runCatching { activePlayer?.audioTracks?.size ?: 0 }.getOrDefault(-1)
                            val mediaState = runCatching { activeMedia?.state?.toString() ?: "null" }.getOrDefault("no disponible")
                            val seekable = runCatching { activePlayer?.isSeekable?.toString() ?: "null" }.getOrDefault("no disponible")
                            val attached = runCatching { activePlayer?.getVideoOut()?.areViewsAttached()?.toString() ?: "null" }.getOrDefault("no disponible")
                            return "[$stage] play()=$playResult, isPlaying=${activePlayer?.isPlaying}, mediaState=$mediaState, length=${activePlayer?.length}, time=${activePlayer?.time}, seekable=$seekable, videoTracks=$videoTracks, audioTracks=$audioTracks, viewsAttached=$attached, videoLayout=${videoLayout.width}x${videoLayout.height}, laidOut=${videoLayout.isLaidOut}"
                        }
                        Log.e("MPM_PLAY_TRACE", runtimeSnapshot("inmediato").also { runtimeSnapshots.add(it) })
                        listOf(1000L, 4000L, 10000L).forEach { delay ->
                            handler.postDelayed({
                                if (requestId == playbackRequestId.get()) {
                                    val snapshot = runtimeSnapshot("${delay}ms")
                                    runtimeSnapshots.add(snapshot)
                                    Log.e("MPM_PLAY_TRACE", snapshot)
                                }
                            }, delay)
                        }
                        if (startPos > 0L) {
                            handler.postDelayed({
                                if (requestId == playbackRequestId.get()) mediaPlayer?.time = startPos
                            }, 900L)
                        }
                        handler.postDelayed({
                            if (requestId == playbackRequestId.get() &&
                                isPreparingPlayback && mediaPlayer?.isPlaying != true) {
                                val report = playbackDiagnostics +
                                    "\n\nlibmpv sigue preparando el vídeo después de 90 segundos." +
                                    "\nResultado de play(): $playResult" +
                                    "\n\nEstado del reproductor:\n" + runtimeSnapshots.joinToString("\n") +
                                    "\n\nEventos libmpv: " + playbackEvents.joinToString(" → ")
                                txtStatus.text = "Cargando vídeo…"
                                Log.w("MPM_PLAYER", report)
                                showOsd("La carga está tardando más de lo habitual")
                            }
                        }, 90_000L)
                    } catch (playError: Exception) {
                        try { preparedMedia.release() } catch (_: Exception) {}
                        releaseCurrentAssetDescriptor()
                        try { afd?.close() } catch (_: Exception) {}
                        afd = null
                        isPreparingPlayback = false
                        playbackDiagnostics = "Excepción: ${playError.javaClass.name}\nMensaje: ${playError.message}\nURI: $uri"
                        Log.e("MPM_PLAYER", playbackDiagnostics, playError)
                        txtStatus.text = "No se pudo abrir el archivo"
                        MaterialAlertDialogBuilder(this).setTitle("Error al abrir archivo")
                            .setMessage(playbackDiagnostics).setPositiveButton("Cerrar", null).show()
                    }
                }
                media = null
            } catch (e: Exception) {
                try { media?.release() } catch (_: Exception) {}
                try { afd?.close() } catch (_: Exception) {}
                runOnUiThread {
                    if (!isFinishing && !isDestroyed && requestId == playbackRequestId.get()) {
                        isPreparingPlayback = false
                        playbackDiagnostics = "Excepción: ${e.javaClass.name}\nMensaje: ${e.message}\nURI: $uri"
                        Log.e("MPM_PLAYER", playbackDiagnostics, e)
                        txtStatus.text = "No se pudo abrir el archivo"
                        MaterialAlertDialogBuilder(this).setTitle("Error al abrir archivo")
                            .setMessage(playbackDiagnostics).setPositiveButton("Cerrar", null).show()
                    }
                }
            }
        }
    }

    private fun progressKey(uri: Uri): String = "progress_" + uri.toString().hashCode().toString()

    private fun getPlaybackProgress(uri: Uri): Long =
        getSharedPreferences("mpm_player", MODE_PRIVATE).getLong(progressKey(uri), 0L)

    private fun savePlaybackProgress() {
        val uri = currentUri ?: return
        val player = mediaPlayer ?: return
        val position = player.time
        val duration = player.length
        if (position > 0L && duration > 0L && position < duration - 10_000L) {
            getSharedPreferences("mpm_player", MODE_PRIVATE).edit()
                .putLong(progressKey(uri), position).apply()
        }
    }

    private fun clearPlaybackProgress(uri: Uri) {
        getSharedPreferences("mpm_player", MODE_PRIVATE).edit()
            .remove(progressKey(uri)).apply()
    }

    private fun releaseCurrentAssetDescriptor() {
        try {
            currentAssetDescriptor?.close()
        } catch (e: Exception) {
            Log.w("MPM_PLAYER", "No se pudo cerrar el descriptor anterior", e)
        } finally {
            currentAssetDescriptor = null
        }
    }

    private fun pickFile() {
        filePickerPending = true
        resumeAfterFilePicker = mediaPlayer?.isPlaying == true
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                      type = "video/*"
        }
        try {
            fileLauncher.launch(intent)
        } catch (e: Exception) {
            filePickerPending = false
            resumeAfterFilePicker = false
            Toast.makeText(this, "No se pudo abrir el selector de archivos", Toast.LENGTH_LONG).show()
        }
    }

    private fun persistReadPermission(uri: Uri, flags: Int) {
        val granted = flags and Intent.FLAG_GRANT_READ_URI_PERMISSION
        if (granted != 0) {
            try {
                contentResolver.takePersistableUriPermission(uri, granted)
            } catch (e: Exception) {
                Log.w("MPM_PLAYER", "El proveedor no permite conservar el permiso del archivo", e)
            }
        }
    }

    private fun getDisplayName(uri: Uri): String {
        // Never query a document provider synchronously from the UI thread.
        return libraryVideos.firstOrNull { it.uri == uri }?.name
            ?: uri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "Vídeo"
    }

    private fun saveFavorite() {
        val uri = currentUri
        if (uri == null) {
            Toast.makeText(this, "Primero abre un video", Toast.LENGTH_SHORT).show()
            return
        }
        val favorites = getSharedPreferences("mpm_player", MODE_PRIVATE)
            .getStringSet("favorites", emptySet())?.toMutableSet() ?: mutableSetOf()
        favorites.add(uri.toString())
        getSharedPreferences("mpm_player", MODE_PRIVATE).edit()
            .putStringSet("favorites", favorites).apply()
        showOsd("Añadido a favoritos")
    }

    private fun showFavorites() {
        val favorites = getSharedPreferences("mpm_player", MODE_PRIVATE)
            .getStringSet("favorites", emptySet())?.toList().orEmpty()
        if (favorites.isEmpty()) {
            MaterialAlertDialogBuilder(this).setTitle("Favoritos")
                .setMessage("Todavía no has guardado videos")
                .setPositiveButton("Aceptar", null).show()
            return
        }
        var selected = 0
        val adapter = object : BaseAdapter() {
            override fun getCount(): Int = favorites.size
            override fun getItem(position: Int): Any = favorites[position]
            override fun getItemId(position: Int): Long = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup?): View {
                val row = convertView as? LinearLayout ?: LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    setPadding(dp(8), dp(6), dp(8), dp(6))
                    val image = ImageView(this@MainActivity).apply {
                        tag = "favorite_thumbnail"
                        layoutParams = LinearLayout.LayoutParams(dp(76), dp(58))
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        setBackgroundColor(0xFF303030.toInt())
                    }
                    val label = TextView(this@MainActivity).apply {
                        tag = "favorite_label"
                        setTextColor(0xFFFFFFFF.toInt())
                        textSize = 14f
                        maxLines = 2
                        setPadding(dp(12), 0, 0, 0)
                    }
                    addView(image)
                    addView(label, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                }
                val image = row.findViewWithTag<ImageView>("favorite_thumbnail")
                val label = row.findViewWithTag<TextView>("favorite_label")
                val uri = Uri.parse(favorites[position])
                label.text = getDisplayName(uri)
                image.setImageDrawable(null)
                image.setImageResource(android.R.drawable.ic_menu_report_image)
                val expectedTag = "favorite_thumbnail:" + uri.toString()
                image.tag = "favorite_thumbnail"
                image.contentDescription = expectedTag
                val cacheFile = File(cacheDir, "favorite_" + uri.toString().hashCode() + ".jpg")
                if (cacheFile.exists() && cacheFile.length() > 0L) {
                    val target = image
                    thumbnailExecutor.execute {
                        val cachedBitmap = BitmapFactory.decodeFile(cacheFile.absolutePath)
                        runOnUiThread {
                            if (target.contentDescription == expectedTag && cachedBitmap != null) {
                                target.setImageBitmap(cachedBitmap)
                            }
                        }
                    }
                } else {
                    val target = image
                    thumbnailExecutor.execute {
                        var bitmap: Bitmap? = null
                        try {
                            val retriever = MediaMetadataRetriever()
                            try {
                                retriever.setDataSource(this@MainActivity, uri)
                                bitmap = retriever.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                                    ?: retriever.getFrameAtTime(3_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                                    ?: retriever.getFrameAtTime(500_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                                    ?: retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                                    ?: retriever.getFrameAtTime(-1, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                            } finally {
                                retriever.release()
                            }
                            bitmap?.let { frame ->
                                FileOutputStream(cacheFile).use { out ->
                                    frame.compress(Bitmap.CompressFormat.JPEG, 82, out)
                                }
                            }
                        } catch (e: Exception) {
                            Log.w("MPM_PLAYER", "No se pudo generar miniatura del favorito", e)
                        }
                        runOnUiThread {
                            if (target.contentDescription == expectedTag && bitmap != null) {
                                target.setImageBitmap(bitmap)
                            }
                        }
                    }
                }
                return row
            }
        }
        MaterialAlertDialogBuilder(this).setTitle("Videos favoritos")
            .setSingleChoiceItems(adapter, 0) { _, which -> selected = which.coerceIn(favorites.indices) }
            .setPositiveButton("Abrir") { _, _ ->
                favorites.getOrNull(selected)?.let { value ->
                    val uri = Uri.parse(value)
                    try {
                        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    } catch (_: Exception) { }
                    play(uri)
                }
            }
            .setNeutralButton("Quitar") { _, _ ->
                favorites.getOrNull(selected)?.let { value ->
                    val updated = favorites.toMutableSet()
                    updated.remove(value)
                    getSharedPreferences("mpm_player", MODE_PRIVATE).edit()
                        .putStringSet("favorites", updated).apply()
                    showOsd("Favorito eliminado")
                }
            }
            .setNegativeButton("Cerrar", null).show()
    }

    private fun pickExternalSubtitle() {
        if (currentUri == null) {
            Toast.makeText(this, "Primero abre un video", Toast.LENGTH_SHORT).show()
            return
        }
        subtitlePickerPending = true
        resumeAfterSubtitlePicker = mediaPlayer?.isPlaying == true
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            type = "*/*"
        }
        try {
            subtitleLauncher.launch(intent)
        } catch (e: Exception) {
            subtitlePickerPending = false
            Toast.makeText(this, "No se pudo abrir el selector de subtítulos", Toast.LENGTH_LONG).show()
        }
    }

    private fun finishSubtitlePicker() {
        subtitlePickerPending = false
        val shouldResume = resumeAfterSubtitlePicker
        resumeAfterSubtitlePicker = false
        videoLayout.postDelayed({ restoreVideoOutput(shouldResume) }, 250)
    }

    private fun restoreVideoOutput(shouldResume: Boolean) {
        val player = mediaPlayer ?: return
        if (currentUri == null) return
        try {
            // No desmontar la superficie al volver del selector: hacerlo provoca
            // un parpadeo negro y puede reiniciar la salida de video.
            if (!viewsAttached || !player.getVideoOut().areViewsAttached()) {
                player.attachViews(videoLayout, null, true, false)
                viewsAttached = player.getVideoOut().areViewsAttached()
            }
            videoLayout.requestLayout()
            if (shouldResume && !player.isPlaying) player.play()
        } catch (e: Exception) {
            Log.w("MPM_PLAYER", "No se pudo restaurar la salida de video", e)
        }
    }

    private fun attachExternalSubtitle(uri: Uri) {
        Thread {
            try {
                val displayName = getDisplayName(uri)
                val extension = displayName.substringAfterLast('.', "srt")
                    .lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }.take(8).ifBlank { "srt" }
                val subtitleFile = java.io.File(cacheDir, "mpm_subtitle_${System.currentTimeMillis()}.$extension")
                contentResolver.openInputStream(uri)?.use { input ->
                    subtitleFile.outputStream().use { output -> input.copyTo(output) }
                } ?: throw IllegalStateException("No se pudo leer el subtítulo")
                runOnUiThread {
                    val added = mediaPlayer?.addSlave(0, Uri.fromFile(subtitleFile), true) ?: false // subtítulo externo
                    if (added) showOsd("Subtítulo cargado: $displayName")
                    else Toast.makeText(this, "libmpv no pudo cargar este subtítulo", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                Log.e("MPM_PLAYER", "Error al cargar subtítulo externo", e)
                runOnUiThread {
                    MaterialAlertDialogBuilder(this).setTitle("Error de subtítulos")
                        .setMessage(e.message ?: "No se pudo cargar el archivo")
                        .setPositiveButton("Aceptar", null).show()
                }
            }
        }.start()
    }

    private fun toggleOrientationLock() {
        orientationLocked = !orientationLocked
        if (orientationLocked) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
            showOsd("Orientación bloqueada")
        } else {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
            showOsd("Rotación automática activada")
        }
        rotationMode = if (orientationLocked) 1 else 0
        updateOrientationLockIcon()
        enterImmersiveMode()
        videoLayout.post { videoLayout.requestLayout() }
    }

    private fun updateOrientationLockIcon() {
        val button = findViewById<ImageButton>(R.id.btnOrientationLock) ?: return
        button.setImageResource(if (orientationLocked) R.drawable.mpm_ic_rotation_locked else R.drawable.mpm_ic_rotation_auto)
        button.contentDescription = if (orientationLocked) "Desbloquear orientación" else "Bloquear orientación"
    }

    private fun stopPlaybackToLibrary() {
        savePlaybackProgress()
        mediaPlayer?.stop()
        releaseCurrentAssetDescriptor()
        currentUri = null
        isLibraryVisible = true
        welcomeScreen.visibility = View.VISIBLE
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        rotationMode = 2
        setControlsVisible(false)
        showSystemBars()
        renderLibrary(libraryMode)
        txtStatus.text = "Detenido"
        txtTime.text = "00:00:00"
        txtRemaining.text = "-00:00:00"
        seekBar.progress = 0
    }

    private fun applyDisplayUnderNotch() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (displayUnderNotch) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER
                }
            }
        }
        if (immersiveMode) enterImmersiveMode() else showSystemBars()
        window.decorView.requestLayout()
    }

    // La biblioteca y la reproducción normal conservan las barras del sistema,
    // como en un reproductor de escritorio. Solo se ocultan en pantalla completa.
    private fun showSystemBars() {
        immersiveMode = false
        WindowCompat.setDecorFitsSystemWindows(window, true)
        window.statusBarColor = 0xFF202020.toInt()
        window.navigationBarColor = 0xFF202020.toInt()
        WindowInsetsControllerCompat(window, window.decorView).let { controller ->
            controller.show(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
        }
    }

    private fun enterImmersiveMode() {
        immersiveMode = true
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).let { controller ->
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun startAppFrameMeasurement() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || frameMetricsListener != null) return
        appFrameCount = 0
        appFps = 0f
        appFpsWindowStart = android.os.SystemClock.elapsedRealtime()
        val listener = Window.OnFrameMetricsAvailableListener { _, _, _ ->
            appFrameCount++
            val now = android.os.SystemClock.elapsedRealtime()
            val elapsed = now - appFpsWindowStart
            if (elapsed >= 1000L) {
                appFps = appFrameCount * 1000f / elapsed.toFloat()
                appFrameCount = 0
                appFpsWindowStart = now
            }
        }
        frameMetricsListener = listener
        window.addOnFrameMetricsAvailableListener(listener, handler)
        handler.removeCallbacks(fpsUiRunnable)
        handler.post(fpsUiRunnable)
    }

    private fun stopAppFrameMeasurement() {
        frameMetricsListener?.let { listener ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                runCatching { window.removeOnFrameMetricsAvailableListener(listener) }
            }
        }
        frameMetricsListener = null
        handler.removeCallbacks(fpsUiRunnable)
    }

    // El contador de fotogramas mostrados no está expuesto de forma fiable por la API usada; se informa N/D.
    // No usar el frame rate nominal del archivo, porque no refleja tirones ni cuadros perdidos.
    private fun currentVideoFpsLabel(): String {
        val now = android.os.SystemClock.elapsedRealtime()
        val stats = runCatching { mediaPlayer?.media?.stats }.getOrNull()
        val displayed = stats?.displayedPictures ?: return "N/D"
        if (lastDisplayedPictures >= 0 && now > lastVideoStatsAt && displayed >= lastDisplayedPictures) {
            val elapsed = now - lastVideoStatsAt
            if (elapsed >= 500L) {
                measuredVideoFps = (displayed - lastDisplayedPictures) * 1000f / elapsed.toFloat()
                lastDisplayedPictures = displayed
                lastVideoStatsAt = now
            }
        } else {
            lastDisplayedPictures = displayed
            lastVideoStatsAt = now
            measuredVideoFps = -1f
        }
        return if (lastVideoStatsAt > 0L && measuredVideoFps >= 0f) {
            String.format(Locale.US, "%.1f", measuredVideoFps)
        } else "N/D"
    }

    private fun applyPreferredRefreshRate() {
        // No fijar la pantalla a su Hz máximo: libmpv conserva la cadencia
        // original del video y Android puede gestionar el refresco disponible.
        // Un refresco de 90/120 Hz no convierte un video de 24 FPS en 90/120 FPS.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                window.attributes = window.attributes.apply {
                    preferredRefreshRate = 0f
                    preferredDisplayModeId = 0
                }
            } catch (e: Exception) {
                Log.w("MPM_PLAYER", "No se pudo dejar la frecuencia de pantalla en modo automático", e)
            }
        }
    }

    private fun displayRefreshRateLabel(): String {
        return try {
            // Mostrar el refresco actual, no el máximo que admite el dispositivo.
            windowManager.defaultDisplay.refreshRate.toInt().toString() + " Hz"
        } catch (_: Exception) {
            "Hz automático"
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            window.decorView.post {
                if (immersiveMode) enterImmersiveMode() else showSystemBars()
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 8+: al salir de la app durante una reproducción, ofrecer PiP.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            mediaPlayer?.isPlaying == true && currentUri != null && !isFinishing) {
            try {
                val builder = android.app.PictureInPictureParams.Builder()
                    .setAspectRatio(android.util.Rational(16, 9))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    builder.setAutoEnterEnabled(true)
                }
                enterPictureInPictureMode(builder.build())
            } catch (e: Exception) {
                Log.w("MPM_PLAYER", "No se pudo activar Picture-in-Picture", e)
            }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (isInPictureInPictureMode) {
            handler.removeCallbacks(controlsHideRunnable)
            topBar.visibility = View.GONE
            bottomBar.visibility = View.GONE
            centerControls.visibility = View.GONE
            btnScreenshotFloat.visibility = View.GONE
        } else if (!isLibraryVisible) {
            setControlsVisible(true)
        }
    }

    override fun onResume() {
        super.onResume()
        startAppFrameMeasurement()
        // Reassert the full sensor policy when returning from a picker or system UI.
        // FULL_SENSOR permits all four rotations even when the device rotation toggle is off.
        if (!isLibraryVisible && !orientationLocked) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        }
        window.decorView.post {
            if (immersiveMode) enterImmersiveMode() else showSystemBars()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        videoLayout.post {
            if (!isFinishing && !isDestroyed) {
                applyResponsiveControls()
                setControlsVisible(isControlsVisible)
                videoLayout.requestLayout()
                if (immersiveMode) enterImmersiveMode() else showSystemBars()
            }
        }
    }

    private fun applyAspect(index: Int) {
        aspectIndex = index.coerceIn(aspects.indices)
        mediaPlayer?.aspectRatio = aspectValues[aspectIndex]
        showOsd("Aspecto: ${aspects[aspectIndex]}")
    }

    private fun cycleAspect() {
        applyAspect((aspectIndex + 1) % aspects.size)
    }

    private fun showAspectMenu() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Relación de aspecto")
            .setSingleChoiceItems(aspects, aspectIndex) { dialog, which ->
                applyAspect(which)
                dialog.dismiss()
            }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun pickAudio() {
        val tracks = mediaPlayer?.audioTracks ?: return
        if (tracks.isEmpty()) return
        val names = tracks.map { it.name }.toTypedArray()
        val cur = mediaPlayer?.audioTrack ?: -1
        val sel = tracks.indexOfFirst { it.id == cur }.coerceAtLeast(0)

        MaterialAlertDialogBuilder(this)
            .setTitle("Audio (MPM Player)")
            .setSingleChoiceItems(names, sel) { d, i ->
                mediaPlayer?.audioTrack = tracks[i].id
                showOsd("Audio: ${tracks[i].name}")
                d.dismiss()
            }
            .setNegativeButton("Cerrar", null).show()
    }

    private fun pickSubtitles() {
        val tracks = mediaPlayer?.spuTracks.orEmpty()
        val current = mediaPlayer?.spuTrack ?: -1
        val options = mutableListOf("Cargar subtítulo externo…", "Desactivados")
        options.addAll(tracks.map { it.name.ifBlank { "Pista" } })
        val selected = if (current == -1) 1 else {
            val index = tracks.indexOfFirst { it.id == current }
            if (index < 0) 1 else index + 2
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Subtítulos · MPM Player")
            .setSingleChoiceItems(options.toTypedArray(), selected) { dialog, which ->
                when (which) {
                    0 -> { dialog.dismiss(); pickExternalSubtitle() }
                    1 -> {
                        mediaPlayer?.spuTrack = -1
                        showOsd("Subtítulos desactivados")
                        dialog.dismiss()
                    }
                    else -> {
                        tracks.getOrNull(which - 2)?.let { track ->
                            mediaPlayer?.spuTrack = track.id
                            showOsd("Subtítulo: ${track.name}")
                        }
                        dialog.dismiss()
                    }
                }
            }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun initGestures() {
        gestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean {
                val audio = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
                gestureStartVolume = audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
                gestureStartBrightness = window.attributes.screenBrightness.takeIf { it >= 0f } ?: 0.5f
                gestureStartTime = mediaPlayer?.time ?: 0L
                gestureMode = ""
                return true
            }

            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
                val start = e1 ?: return false
                val dx = e2.x - start.x
                val dy = e2.y - start.y
                if (gestureMode.isEmpty()) gestureMode =
                    if (kotlin.math.abs(dx) > kotlin.math.abs(dy)) "seek"
                    else if (start.x > videoLayout.width / 2f) "volume" else "brightness"
                when (gestureMode) {
                    "seek" -> {
                        val delta = (dx / videoLayout.width.coerceAtLeast(1) * 120000).toLong()
                        val target = (gestureStartTime + delta).coerceAtLeast(0L)
                        mediaPlayer?.let { p -> p.time = if (p.length > 0) target.coerceAtMost(p.length) else target }
                        showOsd("Búsqueda: " + formatTime(mediaPlayer?.time ?: target))
                    }
                    "volume" -> {
                        val audio = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
                        val max = audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
                        val value = (gestureStartVolume - dy / videoLayout.height.coerceAtLeast(1) * max * 1.5f).toInt().coerceIn(0, max)
                        audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, value, 0)
                        showOsd("Volumen: " + (value * 100 / max.coerceAtLeast(1)) + "%")
                    }
                    "brightness" -> {
                        val value = (gestureStartBrightness - dy / videoLayout.height.coerceAtLeast(1) * 1.5f).coerceIn(0.03f, 1f)
                        window.attributes = window.attributes.apply { screenBrightness = value }
                        showOsd("Brillo: " + (value * 100).toInt() + "%")
                    }
                }
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                setControlsVisible(!isControlsVisible)
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                val player = mediaPlayer ?: return true
                val delta = seekIntervalSeconds * 1000L
                when {
                    e.x < videoLayout.width * 0.38f -> {
                        player.time = (player.time - delta).coerceAtLeast(0L)
                        showOsd("-${seekIntervalSeconds}s")
                    }
                    e.x > videoLayout.width * 0.62f -> {
                        player.time = (player.time + delta).let { if (player.length > 0) it.coerceAtMost(player.length) else it }
                        showOsd("+${seekIntervalSeconds}s")
                    }
                    else -> showOsd("Toca los laterales dos veces para buscar")
                }
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                showAspectMenu()
            }
        })
        videoLayout.setOnTouchListener { _, event ->
            // Ignore player gestures unless the video surface is the active screen.
            if (isLibraryVisible || videoLayout.visibility != View.VISIBLE) {
                false
            } else {
                gestureDetector.onTouchEvent(event)
                true
            }
        }
    }

    private fun toggleFloatingScreenshot() {
        val prefs = getSharedPreferences("mpm_player", MODE_PRIVATE)
        val enabled = !prefs.getBoolean("floating_screenshot", false)
        prefs.edit().putBoolean("floating_screenshot", enabled).apply()
        btnScreenshotFloat.visibility = if (enabled && isControlsVisible && currentUri != null) View.VISIBLE else View.GONE
        showOsd(if (enabled) "Botón flotante de captura activado" else "Botón flotante de captura desactivado")
    }

    private fun showSeekIntervalDialog() {
        val labels = arrayOf("5 segundos", "10 segundos", "15 segundos", "30 segundos")
        val values = intArrayOf(5, 10, 15, 30)
        val selected = values.indexOf(seekIntervalSeconds).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle("Intervalo de doble toque")
            .setSingleChoiceItems(labels, selected) { dialog, which ->
                seekIntervalSeconds = values[which]
                getSharedPreferences("mpm_player", MODE_PRIVATE).edit()
                    .putInt("seek_interval_seconds", seekIntervalSeconds).apply()
                showOsd("Avance: ${seekIntervalSeconds} segundos")
                dialog.dismiss()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun rememberRecent(uri: Uri) {
                  val prefs = getSharedPreferences("mpm_player", MODE_PRIVATE)
                  val recent = prefs.getString("recent_files_ordered", "")?.split("\\n")?.filter { it.isNotBlank() }?.toMutableList()
                      ?: prefs.getStringSet("recent_files", emptySet())?.toMutableList() ?: mutableListOf()
                  recent.remove(uri.toString()); recent.add(0, uri.toString())
                  val limited = recent.take(30)
                  prefs.edit().putStringSet("recent_files", limited.toSet())
                      .putString("recent_files_ordered", limited.joinToString("\\n")).apply()
              }
              private fun showRecentFiles() {
                  val recent = getSharedPreferences("mpm_player", MODE_PRIVATE).getStringSet("recent_files", emptySet())?.toList().orEmpty()
                  if (recent.isEmpty()) { MaterialAlertDialogBuilder(this).setTitle("Archivos recientes").setMessage("Todavía no hay archivos recientes.").setPositiveButton("Aceptar", null).show(); return }
                  val orderedSaved = getSharedPreferences("mpm_player", MODE_PRIVATE)
                      .getString("recent_files_ordered", "")?.split("\\n")?.filter { it.isNotBlank() }.orEmpty()
                  val ordered = (orderedSaved + recent).distinct().filter { recent.contains(it) }
                  MaterialAlertDialogBuilder(this).setTitle("Archivos recientes").setItems(ordered.map { getDisplayName(Uri.parse(it)) }.toTypedArray()) { _, which ->
                      val uri = Uri.parse(ordered[which]); playlist.clear(); playlist.add(uri); playlistIndex = 0; play(uri)
                  }.setNegativeButton("Cerrar", null).show()
              }
    private fun showPlaylist() {
        if (playlist.isEmpty()) {
            MaterialAlertDialogBuilder(this).setTitle("Lista de reproducción")
                .setMessage("Abre uno o varios vídeos para crear tu lista.")
                .setPositiveButton("Abrir archivos") { _, _ -> pickFile() }
                .setNegativeButton("Cerrar", null).show()
            return
        }

        val dialog = android.app.Dialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(14))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xFF252525.toInt())
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), 0xFF484848.toInt())
            }
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val heading = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        heading.addView(TextView(this).apply {
            text = "Lista de reproducción"
            textSize = 18f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(0xFFF4F6F9.toInt())
        })
        heading.addView(TextView(this).apply {
            text = "${playlist.size} archivos · MPC playlist"
            textSize = 11f
            setTextColor(0xFFB0B0B0.toInt())
            setPadding(0, dp(3), 0, 0)
        })
        header.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(TextView(this).apply {
            text = "✕"
            textSize = 19f
            gravity = android.view.Gravity.CENTER
            setTextColor(0xFFE0E0E0.toInt())
            setOnClickListener { dialog.dismiss() }
        }, LinearLayout.LayoutParams(dp(42), dp(42)))
        root.addView(header)

        val divider = View(this).apply { setBackgroundColor(0xFF424242.toInt()) }
        root.addView(divider, LinearLayout.LayoutParams(-1, dp(1)).apply {
            topMargin = dp(10); bottomMargin = dp(8)
        })

        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            isFillViewport = false
            addView(list, android.widget.FrameLayout.LayoutParams(-1, -2))
        }
        fun renderRows() {
            list.removeAllViews()
            playlist.forEachIndexed { index, uri ->
                val selected = index == playlistIndex
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    setPadding(dp(11), dp(8), dp(10), dp(8))
                    background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(if (selected) 0xFF454545.toInt() else 0xFF303030.toInt())
                        cornerRadius = dp(10).toFloat()
                        if (selected) setStroke(dp(1), 0xFF858585.toInt())
                    }
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        playlistIndex = index
                        play(uri, 0L)
                        dialog.dismiss()
                    }
                }
                row.addView(TextView(this).apply {
                    text = if (selected) "▶" else String.format(Locale.US, "%02d", index + 1)
                    gravity = android.view.Gravity.CENTER
                    textSize = 12f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setTextColor(if (selected) 0xFFD0D0D0.toInt() else 0xFFAAAAAA.toInt())
                }, LinearLayout.LayoutParams(dp(34), dp(42)))
                val details = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                details.addView(TextView(this).apply {
                    text = getDisplayName(uri)
                    textSize = 13f
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setTextColor(if (selected) 0xFFFFFFFF.toInt() else 0xFFE0E0E0.toInt())
                    setTypeface(null, if (selected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                })
                details.addView(TextView(this).apply {
                    text = if (selected) "REPRODUCIENDO" else "PULSA PARA REPRODUCIR"
                    textSize = 9f
                    letterSpacing = 0.08f
                    setTextColor(if (selected) 0xFFD0D0D0.toInt() else 0xFF999999.toInt())
                    setPadding(0, dp(3), 0, 0)
                })
                row.addView(details, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(TextView(this).apply {
                    text = "›"
                    textSize = 22f
                    setTextColor(0xFFAAAAAA.toInt())
                })
                list.addView(row, LinearLayout.LayoutParams(-1, -2).apply {
                    bottomMargin = dp(6)
                })
            }
        }
        renderRows()
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        fun footerAction(label: String, primary: Boolean = false, action: () -> Unit) {
            footer.addView(TextView(this).apply {
                text = label
                gravity = android.view.Gravity.CENTER
                textSize = 12f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(if (primary) 0xFF202020.toInt() else 0xFFE0E0E0.toInt())
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(if (primary) 0xFFD0D0D0.toInt() else 0xFF383838.toInt())
                    cornerRadius = dp(9).toFloat()
                }
                setOnClickListener { action() }
            }, LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                if (label != "LIMPIAR") marginEnd = dp(7)
                else marginStart = dp(7)
            })
        }
        footerAction("AÑADIR ARCHIVOS", true) { dialog.dismiss(); pickFile() }
        footerAction("LIMPIAR") {
            playlist.clear()
            playlistIndex = -1
            dialog.dismiss()
            showOsd("Lista vaciada")
        }
        root.addView(footer)

        dialog.setContentView(root)
        dialog.show()
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0x00000000))
        val width = minOf(dp(440), resources.displayMetrics.widthPixels - dp(24))
        val height = (resources.displayMetrics.heightPixels * 0.78f).toInt()
        dialog.window?.setLayout(width, height)
        dialog.window?.setGravity(android.view.Gravity.END or android.view.Gravity.CENTER_VERTICAL)
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        dialog.window?.attributes = dialog.window?.attributes?.apply { dimAmount = 0.55f }
    }


    private fun showStatisticsPanel() {
        val player = mediaPlayer
        val uri = currentUri
        if (player == null || uri == null) {
            Toast.makeText(this, "Primero abre un video", Toast.LENGTH_SHORT).show()
            return
        }
        val dialog = android.app.Dialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xE6222222.toInt())
                cornerRadius = dp(8).toFloat()
                setStroke(dp(1), 0x665F5F5F)
            }
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
        header.addView(TextView(this).apply {
            text = "ESTADÍSTICAS DE REPRODUCCIÓN"
            setTextColor(0xFFF0F0F0.toInt()); textSize = 13f
            typeface = android.graphics.Typeface.MONOSPACE
        }, LinearLayout.LayoutParams(0, dp(34), 1f))
        header.addView(TextView(this).apply {
            text = "×"; textSize = 24f; gravity = android.view.Gravity.CENTER
            setTextColor(0xFFE0E0E0.toInt()); setOnClickListener { dialog.dismiss() }
        }, LinearLayout.LayoutParams(dp(36), dp(34)))
        root.addView(header)
        root.addView(View(this).apply { setBackgroundColor(0x665F5F5F) },
            LinearLayout.LayoutParams(-1, dp(1)).apply { bottomMargin = dp(8) })
        val report = TextView(this).apply {
            setTextColor(0xFFE0E0E0.toInt()); textSize = 12f
            typeface = android.graphics.Typeface.MONOSPACE
            setLineSpacing(dp(3).toFloat(), 1f); setTextIsSelectable(true)
        }
        root.addView(report, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(TextView(this).apply {
            text = "ACTUALIZACIÓN EN VIVO · N/D = dato no expuesto por el motor"
            setTextColor(0xFFAAAAAA.toInt()); textSize = 9f
            typeface = android.graphics.Typeface.MONOSPACE; setPadding(0, dp(10), 0, 0)
        })
        fun renderStats() {
            val elapsed = runCatching { player.time.coerceAtLeast(0L) }.getOrDefault(0L)
            val duration = runCatching { player.length.coerceAtLeast(0L) }.getOrDefault(0L)
            val percent = runCatching { player.position.coerceIn(0f, 1f) * 100f }.getOrNull()
            val video = runCatching { player.videoTracks }.getOrNull().orEmpty()
            val videoFps = currentVideoFpsLabel()
            val audio = runCatching { player.audioTracks }.getOrNull().orEmpty()
            val subs = runCatching { player.spuTracks }.getOrNull().orEmpty()
            val audioId = runCatching { player.audioTrack }.getOrDefault(-1)
            val subId = runCatching { player.spuTrack }.getOrDefault(-1)
            report.text = buildString {
                append("ESTADO\n")
                append(if (runCatching { player.isPlaying }.getOrDefault(false)) "Reproduciendo" else "En pausa / preparando").append("\n")
                append("Archivo: ").append(getDisplayName(uri)).append("\n")
                append("Tiempo: ").append(formatTime(elapsed)).append(" / ").append(if (duration > 0L) formatTime(duration) else "N/D").append("\n")
                append("Progreso: ").append(percent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "N/D").append("\n")
                append("Velocidad: ").append(runCatching { String.format(Locale.US, "%.2f×", player.rate) }.getOrDefault("N/D")).append("\n")
                append("FPS reales del vídeo: ").append(videoFps).append("\n\n")
                append("MOTOR Y PISTAS\nMotor: libmpv\n")
                append("Decodificación solicitada: ").append(if (isHw) "Hardware" else "Software").append("\n")
                append("Vídeo: ").append(video.size).append(" pistas").append("\n")
                append("Audio: ").append(audio.size).append(" pistas")
                audio.firstOrNull { it.id == audioId }?.name?.let { append(" · ").append(it) }
                append("\nSubtítulos: ").append(subs.size).append(" pistas")
                subs.firstOrNull { it.id == subId }?.name?.let { append(" · ").append(it) }
                append("\n\nCONTADORES DEL DECODIFICADOR\n")
                append("FPS de vídeo mostrados (medición libmpv): ").append(videoFps).append("\n")
                append("Fotogramas mostrados: ").append(runCatching { player.media?.stats?.displayedPictures?.toString() }.getOrNull() ?: "N/D").append("\n")
                append("Fotogramas perdidos: ").append(runCatching { player.media?.stats?.lostPictures?.toString() }.getOrNull() ?: "N/D").append("\n")
                append("Bitrate de salida y uso CPU/GPU: N/D si el motor no los expone.")
            }
        }
        val ticker = object : Runnable {
            override fun run() {
                if (dialog.isShowing) {
                    renderStats()
                    handler.postDelayed(this, 1000L)
                }
            }
        }
        dialog.setContentView(root)
        dialog.show()
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0x00000000))
        dialog.window?.setLayout(minOf(dp(460), resources.displayMetrics.widthPixels - dp(28)),
            (resources.displayMetrics.heightPixels * 0.72f).toInt())
        dialog.window?.setGravity(android.view.Gravity.CENTER)
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        dialog.window?.attributes = dialog.window?.attributes?.apply { dimAmount = 0.32f }
        dialog.setOnDismissListener { handler.removeCallbacks(ticker) }
        renderStats()
        handler.postDelayed(ticker, 1000L)
    }

    private fun showMediaInfo() {
        val uri = currentUri ?: run {
            Toast.makeText(this, "Primero abre un archivo", Toast.LENGTH_SHORT).show()
            return
        }
        val title = getDisplayName(uri)
        Thread {
            val videoRows = mutableListOf<String>()
            val audioRows = mutableListOf<String>()
            var trackCount = 0
            var durationFromFile: String? = null
            var containerBitrate: String? = null
            var fileWidth: String? = null
            var fileHeight: String? = null
            var fileRotation: String? = null
            var probeError: String? = null
            fun readInt(f: android.media.MediaFormat, key: String): Int? =
                runCatching { if (f.containsKey(key)) f.getInteger(key) else null }.getOrNull()
            fun readFloat(f: android.media.MediaFormat, key: String): Float? =
                runCatching { if (!f.containsKey(key)) null else runCatching { f.getFloat(key) }.getOrElse { f.getInteger(key).toFloat() } }.getOrNull()
            val extractor = android.media.MediaExtractor()
            try {
                extractor.setDataSource(this, uri, null)
                trackCount = extractor.trackCount
                for (index in 0 until trackCount) {
                    val format = extractor.getTrackFormat(index)
                    val mime = runCatching { format.getString(android.media.MediaFormat.KEY_MIME) }.getOrNull() ?: "tipo desconocido"
                    val bitrate = readInt(format, android.media.MediaFormat.KEY_BIT_RATE)?.takeIf { it > 0 }?.let { String.format(Locale.US, "%.2f Mbps", it / 1000000.0) }
                    if (mime.startsWith("video/")) {
                        val width = readInt(format, android.media.MediaFormat.KEY_WIDTH)
                        val height = readInt(format, android.media.MediaFormat.KEY_HEIGHT)
                        val fps = readFloat(format, android.media.MediaFormat.KEY_FRAME_RATE)
                        videoRows.add("Pista ${videoRows.size + 1} · $mime\nResolución: ${if (width != null && height != null) "$width × $height" else "No disponible"}\nFrecuencia: ${fps?.takeIf { it > 0f }?.let { String.format(Locale.US, "%.3f fps", it) } ?: "No disponible"}\nBitrate: ${bitrate ?: "No disponible"}")
                        if (fileWidth == null && width != null) fileWidth = width.toString()
                        if (fileHeight == null && height != null) fileHeight = height.toString()
                    } else if (mime.startsWith("audio/")) {
                        val channels = readInt(format, android.media.MediaFormat.KEY_CHANNEL_COUNT)
                        val sampleRate = readInt(format, android.media.MediaFormat.KEY_SAMPLE_RATE)
                        audioRows.add("Pista ${audioRows.size + 1} · $mime\nCanales: ${channels?.toString() ?: "No disponible"}\nFrecuencia: ${sampleRate?.let { "$it Hz" } ?: "No disponible"}\nBitrate: ${bitrate ?: "No disponible"}")
                    }
                }
            } catch (e: Exception) {
                probeError = e.message ?: e.javaClass.simpleName
                Log.w("MPM_PLAYER", "MediaExtractor no pudo analizar el archivo", e)
            } finally { runCatching { extractor.release() } }
            try {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(this, uri)
                    durationFromFile = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0L }?.let { formatTime(it) }
                    containerBitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()?.takeIf { it > 0L }?.let { "$it bps" }
                    if (fileWidth == null) fileWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    if (fileHeight == null) fileHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    fileRotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                } finally { retriever.release() }
            } catch (e: Exception) { Log.d("MPM_PLAYER", "Metadatos alternativos no disponibles", e) }
            val duration = mediaPlayer?.length?.takeIf { it > 0L }?.let { formatTime(it) } ?: durationFromFile ?: "No disponible"
            val report = buildString {
                append("ARCHIVO\n").append(title).append("\n\nREPRODUCCIÓN\n")
                append("Estado: ").append(if (mediaPlayer?.isPlaying == true) "Reproduciendo" else "En pausa / preparando").append("\n")
                append("Duración: ").append(duration).append("\nMotor: libmpv\nDecodificación: ").append(if (isHw) "Hardware" else "Software").append("\n\n")
                append("VÍDEO · MediaExtractor de Android\n")
                if (videoRows.isNotEmpty()) videoRows.forEach { append(it).append("\n\n") } else {
                    append("Pista: no identificada por el analizador del sistema\n")
                    if (fileWidth != null && fileHeight != null) append("Resolución: ").append(fileWidth).append(" × ").append(fileHeight).append("\n")
                    append("Códec: No disponible\n")
                }
                if (!fileRotation.isNullOrBlank() && fileRotation != "0") append("Rotación: ").append(fileRotation).append("°\n")
                append("\nAUDIO · MediaExtractor de Android\n")
                if (audioRows.isNotEmpty()) audioRows.forEach { append(it).append("\n\n") } else append("Pista: no identificada por el analizador del sistema\n")
                append("Pistas detectadas: ").append(trackCount).append("\n")
                if (!containerBitrate.isNullOrBlank()) append("\nBITRATE DEL ARCHIVO\n").append(containerBitrate).append("\n")
                if (!probeError.isNullOrBlank()) append("\nNota del análisis: ").append(probeError).append("\n")
                append("\nLos datos no disponibles no se estiman ni se inventan.")
            }
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    val dialog = android.app.Dialog(this)
                    val panel = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(16), dp(12), dp(16), dp(12))
                        background = android.graphics.drawable.GradientDrawable().apply {
                            setColor(0xFF202020.toInt())
                            setStroke(dp(1), 0xFF555555.toInt())
                            cornerRadius = dp(5).toFloat()
                        }
                    }
                    val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
                    header.addView(TextView(this).apply {
                        text = "PROPIEDADES DEL ARCHIVO"
                        textSize = 13f; typeface = android.graphics.Typeface.MONOSPACE
                        setTextColor(0xFFF2F2F2.toInt())
                    }, LinearLayout.LayoutParams(0, dp(38), 1f))
                    header.addView(TextView(this).apply {
                        text = "×"; textSize = 23f; gravity = android.view.Gravity.CENTER
                        setTextColor(0xFFE0E0E0.toInt()); setOnClickListener { dialog.dismiss() }
                    }, LinearLayout.LayoutParams(dp(36), dp(38)))
                    panel.addView(header)
                    panel.addView(View(this).apply { setBackgroundColor(0xFF555555.toInt()) },
                        LinearLayout.LayoutParams(-1, dp(1)))
                    val reportView = TextView(this).apply {
                        text = report
                        textSize = 12f
                        typeface = android.graphics.Typeface.MONOSPACE
                        setTextColor(0xFFE2E2E2.toInt())
                        setTextIsSelectable(true)
                        setPadding(dp(4), dp(12), dp(4), dp(12))
                    }
                    val scroll = ScrollView(this).apply { isFillViewport = false; addView(reportView) }
                    panel.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
                    panel.addView(TextView(this).apply {
                        text = "CERRAR"
                        gravity = android.view.Gravity.CENTER
                        textSize = 11f; typeface = android.graphics.Typeface.MONOSPACE
                        setTextColor(0xFFD0D0D0.toInt())
                        setPadding(0, dp(12), 0, dp(4))
                        setOnClickListener { dialog.dismiss() }
                    }, LinearLayout.LayoutParams(-1, dp(42)))
                    dialog.setContentView(panel)
                    dialog.show()
                    dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0x00000000))
                    dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.94f).toInt(),
                        (resources.displayMetrics.heightPixels * 0.78f).toInt())
                    dialog.window?.setGravity(android.view.Gravity.CENTER)
                }
            }
        }.start()
    }

private fun showOsd(msg: String) {
        txtOsd.text = msg
        txtOsd.visibility = View.VISIBLE
        handler.removeCallbacks(osdRunnable)
        handler.postDelayed(osdRunnable, 1600)
    }

    private val osdRunnable = Runnable { txtOsd.visibility = View.GONE }

    private fun updateDecoderUi() {
        val decoder = if (isHw) "HW" else "SW"
        btnHwSw.text = decoder
        btnHwSw.setTextColor(0xFFB8B8B8.toInt())
        val appValue = if (appFps > 0f) String.format(Locale.US, "%.1f FPS", appFps) else "N/D FPS"
        txtDecoderInfo.text = appValue
    }

    private fun formatTime(ms: Long): String {
        val s = (ms / 1000) % 60
        val m = (ms / 60000) % 60
        val h = ms / 3600000
        return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Android's three-button Back must close the current video, not the Activity.
        if (::welcomeScreen.isInitialized && welcomeScreen.visibility != View.VISIBLE && currentUri != null) {
            stopPlaybackToLibrary()
            return
        }
        super.onBackPressed()
    }

    override fun onPause() {
        super.onPause()
        stopAppFrameMeasurement()
        handler.removeCallbacks(controlsHideRunnable)
        savePlaybackProgress()
        if (subtitlePickerPending) {
            resumeAfterSubtitlePicker = mediaPlayer?.isPlaying == true || resumeAfterSubtitlePicker
        }
        if (filePickerPending) {
            resumeAfterFilePicker = mediaPlayer?.isPlaying == true || resumeAfterFilePicker
        }
        // Android llama onPause() al entrar en PiP; no pausar el motor en ese caso.
        val stayingInPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isInPictureInPictureMode
        if (!stayingInPip && !subtitlePickerPending && !filePickerPending) {
            mediaPlayer?.pause()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        stopRendererDiscovery()
        mediaPlayer?.setRenderer(null)
        mediaPlayer?.stop()
        mediaPlayer?.release()
        releaseCurrentAssetDescriptor()
        libVLC?.release()
    }

}
