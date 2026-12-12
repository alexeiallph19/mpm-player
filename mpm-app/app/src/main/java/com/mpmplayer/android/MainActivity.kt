package com.mpmplayer.android

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import android.provider.DocumentsContract
import android.widget.ImageView
import java.util.Locale
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.GridLayout
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AlertDialog
import android.text.InputType
import android.widget.EditText

class MainActivity : AppCompatActivity() {
    private val openMedia = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let {
            try {
                contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {}
            launchPlayer(it)
        }
    }

    private lateinit var libraryList: GridLayout
    private lateinit var libraryStatus: TextView
    private lateinit var permissionRow: View
    private var activeSection: String = "all"
    private var selectedMediaFolder: String? = null
    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let {
            try { contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } catch (_: SecurityException) {}
            activeSection = "folders"
            showFolderContents(it)
        }
    }
    private val permissionRequest = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) refreshActiveSection() else { libraryStatus.text = "Permite el acceso a vídeos."; permissionRow.visibility = View.VISIBLE }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(9, 9, 9)
        window.navigationBarColor = android.graphics.Color.rgb(9, 9, 9)
        window.decorView.systemUiVisibility = 0
        if (intent?.action == Intent.ACTION_VIEW) {
            intent.data?.let { launchPlayer(it); return }
        }
        if (intent?.action == Intent.ACTION_SEND) {
            val item = intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)
            @Suppress("DEPRECATION")
            val sharedUri = item?.uri ?: intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            if (sharedUri != null) {
                val mime = intent.type ?: runCatching { contentResolver.getType(sharedUri) }.getOrNull()
                if (sharedUri.scheme == "http" || sharedUri.scheme == "https" ||
                    mime?.startsWith("video/") == true || mime?.startsWith("audio/") == true) {
                    launchPlayer(sharedUri)
                    return
                }
            }
            val shared = item?.text?.toString() ?: intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()
            val candidate = shared?.split(Regex("\\s+"))?.firstOrNull {
                it.startsWith("https://", true) || it.startsWith("http://", true)
            }
            if (candidate != null) {
                try { launchPlayer(Uri.parse(candidate)); return } catch (_: Exception) {}
            }
        }
        showHome()
    }

    private fun showHome() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(28), dp(22), dp(20))
            setBackgroundColor(0xFF090909.toInt())
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(page) }

        page.addView(TextView(this).apply {
            text = "MPM"
            textSize = 42f
            letterSpacing = 0.04f
            setTextColor(0xFFF4F4F4.toInt())
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        })
        page.addView(TextView(this).apply {
            text = "PLAYER  /  MULTIMEDIA"
            textSize = 10f
            letterSpacing = 0.24f
            setTextColor(0xFF969696.toInt())
        })
        page.addView(rule(), LinearLayout.LayoutParams(-1, dp(1)).apply {
            topMargin = dp(24); bottomMargin = dp(26)
        })
        page.addView(sectionLabel("BIBLIOTECA"))
        page.addView(TextView(this).apply {
            text = "Tus vídeos, en un solo lugar."
            textSize = 25f
            setTextColor(0xFFF0F0F0.toInt())
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(0, dp(9), 0, dp(18))
        })
        libraryStatus = TextView(this).apply { text = "Buscando vídeos…"; textSize = 12f; setTextColor(0xFFAAAAAA.toInt()); setPadding(0, dp(10), 0, dp(10)) }
        page.addView(libraryStatus)
        val sectionBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        sectionBar.addView(sectionChip("TODO", "all"))
        sectionBar.addView(sectionChip("DESCARGAS", "downloads"))
        sectionBar.addView(sectionChip("CARPETAS", "folders"))
        sectionBar.addView(sectionChip("FAVORITOS", "favorites"))
        sectionBar.addView(sectionChip("HISTORIAL", "history"))
        val sectionScroll = android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(sectionBar) }
        page.addView(sectionScroll, LinearLayout.LayoutParams(-1, dp(42)).apply { bottomMargin = dp(8) })
        libraryList = GridLayout(this).apply {
            columnCount = (resources.configuration.screenWidthDp / 170).coerceIn(2, 4)
            useDefaultMargins = false
            alignmentMode = GridLayout.ALIGN_BOUNDS
            setPadding(dp(0), dp(2), dp(0), dp(4))
        }
        page.addView(libraryList, LinearLayout.LayoutParams(-1, -2))
        page.addView(action("★", "FAVORITOS", "Tus vídeos guardados") { showSavedMedia("library_favorites", "Favoritos") })
        page.addView(action("◷", "HISTORIAL", "Continuar viendo archivos recientes") { showSavedMedia("library_history", "Historial") })
        page.addView(action("↕", "ORDENAR BIBLIOTECA", "Nombre, fecha o tamaño") { showSortOptions() })
        permissionRow = action("▣", "PERMITIR ACCESO A VÍDEOS", "Necesario para detectar archivos") {
            val p = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE
            permissionRequest.launch(p)
        }
        permissionRow.visibility = View.GONE
        page.addView(permissionRow)
        page.addView(action("↻", "ACTUALIZAR BIBLIOTECA", "Volver a buscar vídeos") { checkLibraryPermission() })
        page.addView(sectionLabel("REPRODUCCIÓN EN LÍNEA"))
        page.addView(action("↗", "ABRIR ENLACE", "Reproducir un vídeo desde Internet") { showUrlDialog() })
        page.addView(sectionLabel("ARCHIVOS Y CARPETAS"))
        page.addView(action("▣", "ABRIR ARCHIVO", "Seleccionar vídeo o audio") {
            openMedia.launch(arrayOf("video/*", "audio/*"))
        })
        page.addView(action("▤", "EXPLORAR CARPETAS", "Mostrar vídeos de una carpeta") { folderPicker.launch(null) })
        page.addView(rule(), LinearLayout.LayoutParams(-1, dp(1)).apply {
            topMargin = dp(22); bottomMargin = dp(18)
        })
        page.addView(sectionLabel("PREFERENCIAS"))
        page.addView(action("⚙", "CONFIGURACIÓN", "Reproducción, pantalla y controles") {
            startActivity(Intent(this, SettingsActivity::class.java))
        })
        page.addView(View(this), LinearLayout.LayoutParams(1, dp(28)))
        page.addView(TextView(this).apply {
            text = "MPM PLAYER  •  ANDROID"
            textSize = 9f
            letterSpacing = 0.16f
            setTextColor(0xFF666666.toInt())
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(16), 0, dp(8))
        })
        setContentView(scroll)
        checkLibraryPermission()
    }

    private fun checkLibraryPermission() {
        val p = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED) loadLibrary()
        else { libraryStatus.text = "Concede acceso para detectar vídeos."; permissionRow.visibility = View.VISIBLE }
    }
    override fun onResume() {
        super.onResume()
        if (::libraryList.isInitialized && hasLibraryPermission()) refreshActiveSection()
    }
    private fun hasLibraryPermission(): Boolean {
        val p = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE
        return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    }
    private fun refreshActiveSection() {
        when (activeSection) {
            "favorites" -> showSavedMedia("library_favorites", "Favoritos")
            "history" -> showSavedMedia("library_history", "Historial")
            "downloads" -> loadLibrary("downloads")
            "folders" -> { libraryList.removeAllViews(); libraryStatus.text = "Elige una carpeta para explorar sus vídeos."; }
            else -> { selectedMediaFolder = null; loadLibrary("all") }
        }
    }
    private fun selectSection(section: String) {
        activeSection = section
        when (section) {
            "downloads" -> loadLibrary("downloads")
            "folders" -> folderPicker.launch(null)
            "favorites" -> showSavedMedia("library_favorites", "Favoritos")
            "history" -> showSavedMedia("library_history", "Historial")
            else -> loadLibrary("all")
        }
    }
    private fun sectionChip(label: String, section: String): TextView = TextView(this).apply {
        text = label; textSize = 10f; letterSpacing = 0.05f; gravity = Gravity.CENTER
        setTextColor(0xFFF2F2F2.toInt()); setPadding(dp(12), dp(9), dp(12), dp(9))
        background = GradientDrawable().apply { setColor(if (activeSection == section) 0xFF303030.toInt() else 0xFF151515.toInt()); setStroke(dp(1), 0xFF383838.toInt()); cornerRadius = dp(4).toFloat() }
        isClickable = true; isFocusable = true; setOnClickListener { selectSection(section) }
        layoutParams = LinearLayout.LayoutParams(-2, dp(36)).apply { marginEnd = dp(6) }
    }
    private fun loadLibrary(section: String = "all") {
        if (!::libraryList.isInitialized) return
        libraryList.removeAllViews()
        val cols = arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.DURATION, MediaStore.Video.Media.SIZE)
        val sort = getSharedPreferences("mpm_settings", MODE_PRIVATE).getString("library_sort", "recent")
        val order = when (sort) {
            "name" -> MediaStore.Video.Media.DISPLAY_NAME + " COLLATE NOCASE ASC"
            "size" -> MediaStore.Video.Media.SIZE + " DESC"
            else -> MediaStore.Video.Media.DATE_ADDED + " DESC"
        }
        data class LibraryVideo(val uri: Uri, val name: String, val duration: Long, val size: Long, val folder: String)
        val videos = mutableListOf<LibraryVideo>()
        val selection = if (section == "downloads") MediaStore.Video.Media.RELATIVE_PATH + " LIKE ?" else null
        val selectionArgs = if (section == "downloads") arrayOf("%Download/%") else null
        try {
            val queryColumns = cols + MediaStore.Video.Media.RELATIVE_PATH
            contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, queryColumns, selection, selectionArgs, order)?.use { c ->
                val id = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val name = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val dur = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val size = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val path = c.getColumnIndexOrThrow(MediaStore.Video.Media.RELATIVE_PATH)
                while (c.moveToNext()) {
                    val uri = Uri.withAppendedPath(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, c.getLong(id).toString())
                    val relative = c.getString(path).orEmpty().trimEnd('/')
                    val folder = relative.ifBlank { "Almacenamiento interno" }
                    videos.add(LibraryVideo(uri, c.getString(name) ?: "Vídeo", c.getLong(dur), c.getLong(size), folder))
                }
            }
            val columns = libraryList.columnCount.coerceAtLeast(1)
            val folderPath = selectedMediaFolder
            if (section == "all" && folderPath == null) {
                val groups = videos.groupBy { it.folder }
                groups.toSortedMap(String.CASE_INSENSITIVE_ORDER).forEach { (folder, items) ->
                    val tile = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(14), dp(15), dp(10), dp(15))
                        background = GradientDrawable().apply {
                            setColor(0xFF171717.toInt())
                            setStroke(dp(1), 0xFF303030.toInt())
                            cornerRadius = dp(10).toFloat()
                        }
                        isClickable = true
                        isFocusable = true
                        setOnClickListener {
                            selectedMediaFolder = folder
                            showMediaStoreFolderContents(folder)
                        }
                    }
                    tile.addView(TextView(this).apply {
                        text = "▰"
                        textSize = 25f
                        setTextColor(0xFFBDBDBD.toInt())
                        setPadding(0, 0, dp(12), 0)
                    })
                    val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                    labels.addView(TextView(this).apply {
                        text = folder.substringAfterLast('/').ifBlank { "Almacenamiento interno" }
                        textSize = 14f
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                        setTextColor(0xFFF3F3F3.toInt())
                    })
                    labels.addView(TextView(this).apply {
                        text = "${items.size} vídeos"
                        textSize = 11f
                        setTextColor(0xFF999999.toInt())
                        setPadding(0, dp(3), 0, 0)
                    })
                    tile.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
                    tile.addView(TextView(this).apply { text = "›"; textSize = 24f; setTextColor(0xFF777777.toInt()) })
                    libraryList.addView(tile, GridLayout.LayoutParams().apply {
                        width = 0; height = -2
                        columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                        setMargins(dp(5), dp(5), dp(5), dp(5))
                    })
                }
            } else {
                videos.filter { folderPath == null || it.folder == folderPath }.forEach { item ->
                    libraryList.addView(mediaRow(item.uri, item.name, item.duration, item.size))
                }
            }
            val count = if (folderPath == null) videos.size else videos.count { it.folder == folderPath }
            libraryStatus.text = when {
                count == 0 -> if (section == "downloads") "No hay vídeos en Descargas." else "No se encontraron vídeos."
                section == "downloads" -> "$count vídeos descargados"
                folderPath != null -> "$folderPath · $count vídeos"
                else -> "${videos.map { it.folder }.distinct().size} carpetas · $count vídeos"
            }
            permissionRow.visibility = View.GONE
        } catch (e: Exception) { libraryStatus.text = "Error al leer vídeos: ${e.localizedMessage}" }
    }
    private fun showMediaStoreFolderContents(folder: String) {
        libraryList.removeAllViews()
        val back = TextView(this).apply {
            text = "‹   Todas las carpetas"
            textSize = 13f
            setTextColor(0xFFE0E0E0.toInt())
            setPadding(dp(8), dp(12), dp(8), dp(12))
            isClickable = true
            setOnClickListener {
                selectedMediaFolder = null
                loadLibrary("all")
            }
        }
        libraryList.addView(back, GridLayout.LayoutParams().apply {
            width = -1; height = -2
            columnSpec = GridLayout.spec(0, libraryList.columnCount.coerceAtLeast(1))
        })
        val cols = arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.DURATION, MediaStore.Video.Media.SIZE, MediaStore.Video.Media.RELATIVE_PATH)
        var count = 0
        try {
            contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cols, null, null, MediaStore.Video.Media.DISPLAY_NAME + " COLLATE NOCASE ASC")?.use { c ->
                val id = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val name = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val duration = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val size = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val path = c.getColumnIndexOrThrow(MediaStore.Video.Media.RELATIVE_PATH)
                while (c.moveToNext()) {
                    val relative = c.getString(path).orEmpty().trimEnd('/')
                    if (!relative.equals(folder, true)) continue
                    val uri = Uri.withAppendedPath(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, c.getLong(id).toString())
                    libraryList.addView(mediaRow(uri, c.getString(name) ?: "Vídeo", c.getLong(duration), c.getLong(size)))
                    count++
                }
            }
            libraryStatus.text = "${folder.substringAfterLast('/')} · $count vídeos"
        } catch (e: Exception) {
            libraryStatus.text = "No se pudo abrir la carpeta: ${e.localizedMessage}"
        }
    }

    private fun showFolderContents(tree: Uri) {
        libraryList.removeAllViews()
        var count = 0
        try {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val cols = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE)
            contentResolver.query(children, cols, null, null, DocumentsContract.Document.COLUMN_DISPLAY_NAME + " ASC")?.use { c ->
                val id = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val name = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mime = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val size = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)
                while (c.moveToNext()) {
                    val type = c.getString(mime) ?: ""
                    if (!type.startsWith("video/") && !type.startsWith("audio/")) continue
                    val uri = DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(id))
                    libraryList.addView(mediaRow(uri, c.getString(name) ?: "Archivo", 0L, c.getLong(size)))
                    count++
                }
            }
            libraryStatus.text = if (count == 0) "No hay archivos multimedia en esta carpeta." else "$count archivos multimedia"
        } catch (e: Exception) { libraryStatus.text = "No se pudo leer la carpeta: ${e.localizedMessage}" }
    }
    private fun mediaRow(uri: Uri, name: String, duration: Long, size: Long): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(7), dp(7), dp(7), dp(9))
            background = GradientDrawable().apply { setColor(0xFF151515.toInt()); setStroke(dp(1), 0xFF292929.toInt()); cornerRadius = dp(5).toFloat() }
            isClickable = true; isFocusable = true; setOnClickListener { launchPlayer(uri) }
        }
        val preview = FrameLayout(this).apply { setBackgroundColor(0xFF242424.toInt()) }
        val image = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(0xFF242424.toInt()); contentDescription = name }
        try { if (Build.VERSION.SDK_INT >= 29) image.setImageBitmap(contentResolver.loadThumbnail(uri, android.util.Size(dp(300), dp(170)), null)) } catch (_: Exception) { }
        preview.addView(image, FrameLayout.LayoutParams(-1, -1))
        val playMark = TextView(this).apply { text = "▶"; textSize = 18f; gravity = Gravity.CENTER; setTextColor(0xFFEDEDED.toInt()); background = GradientDrawable().apply { setColor(0x99000000.toInt()); shape = GradientDrawable.OVAL } }
        preview.addView(playMark, FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER))
        val meta = if (duration > 0) {
            val totalSeconds = duration / 1000
            val hours = totalSeconds / 3600
            val minutes = (totalSeconds % 3600) / 60
            val seconds = totalSeconds % 60
            if (hours > 0) String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
            else String.format(Locale.US, "%02d:%02d", minutes, seconds)
        } else if (size > 0) String.format(Locale.US, "%.1f MB", size / 1e6) else "VÍDEO"
        val durationLabel = TextView(this).apply { text = meta; textSize = 9f; setTextColor(0xFFFFFFFF.toInt()); setPadding(dp(6), dp(3), dp(6), dp(3)); background = GradientDrawable().apply { setColor(0xCC080808.toInt()); cornerRadius = dp(3).toFloat() } }
        preview.addView(durationLabel, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(5), dp(5)) })
        card.addView(preview, LinearLayout.LayoutParams(-1, dp(104)))
        card.addView(TextView(this).apply { text = name; textSize = 11f; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setTextColor(0xFFF1F1F1.toInt()); setPadding(dp(2), dp(8), dp(2), 0) }, LinearLayout.LayoutParams(-1, -2))
        return card.apply { layoutParams = GridLayout.LayoutParams().apply { width = 0; height = -2; columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f); setMargins(dp(4), dp(5), dp(4), dp(5)) } }
    }
    private fun showSavedMedia(key: String, heading: String) {
        activeSection = if (key == "library_favorites") "favorites" else "history"
        if (!::libraryList.isInitialized) return
        libraryList.removeAllViews()
        val uris = getSharedPreferences("mpm_settings", MODE_PRIVATE).getString(key, "").orEmpty()
            .split("\n").filter { it.isNotBlank() }
        var count = 0
        uris.forEach { raw ->
            try {
                val uri = Uri.parse(raw)
                var name = uri.lastPathSegment ?: "Archivo"
                try {
                    contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                            if (i >= 0) name = c.getString(i) ?: name
                        }
                    }
                } catch (_: Exception) { }
                libraryList.addView(mediaRow(uri, name, 0L, 0L))
                count++
            } catch (_: Exception) { }
        }
        libraryStatus.text = if (count == 0) "Todavía no hay elementos en " + heading.lowercase(Locale.ROOT) else heading + ": " + count
    }

    private fun showSortOptions() {
        val labels = arrayOf("Más recientes", "Nombre (A-Z)", "Tamaño (mayor primero)")
        val keys = arrayOf("recent", "name", "size")
        val prefs = getSharedPreferences("mpm_settings", MODE_PRIVATE)
        val selected = keys.indexOf(prefs.getString("library_sort", "recent")).coerceAtLeast(0)
        androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Ordenar biblioteca")
            .setSingleChoiceItems(labels, selected) { dialog, which ->
                prefs.edit().putString("library_sort", keys[which]).apply()
                dialog.dismiss()
                loadLibrary()
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun sectionLabel(value: String) = TextView(this).apply {
        text = value
        textSize = 10f
        letterSpacing = 0.20f
        setTextColor(0xFF888888.toInt())
    }

    private fun action(icon: String, title: String, detail: String, click: () -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = GradientDrawable().apply {
                setColor(0xFF151515.toInt())
                setStroke(dp(1), 0xFF303030.toInt())
                cornerRadius = dp(3).toFloat()
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { click() }
        }
        row.addView(TextView(this).apply {
            text = icon
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(0xFFEAEAEA.toInt())
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }, LinearLayout.LayoutParams(dp(38), dp(38)))
        val copy = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        copy.addView(TextView(this).apply {
            text = title
            textSize = 12f
            letterSpacing = 0.08f
            setTextColor(0xFFF2F2F2.toInt())
            typeface = Typeface.DEFAULT_BOLD
        })
        copy.addView(TextView(this).apply {
            text = detail
            textSize = 11f
            setTextColor(0xFF929292.toInt())
            setPadding(0, dp(4), 0, 0)
        })
        row.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(TextView(this).apply {
            text = "›"
            textSize = 25f
            setTextColor(0xFF777777.toInt())
        })
        return row.apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(9) }
        }
    }

    private fun rule() = View(this).apply { setBackgroundColor(0xFF303030.toInt()) }

    private fun showUrlDialog() {
        val field = EditText(this).apply {
            hint = "https://servidor/video.m3u8"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle("Reproducir enlace")
            .setMessage("Pega un enlace directo de vídeo, HLS (.m3u8) o DASH (.mpd).")
            .setView(field)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Reproducir") { _, _ ->
                val raw = field.text.toString().trim()
                val uri = runCatching { Uri.parse(raw) }.getOrNull()
                if (uri != null && (uri.scheme == "https" || uri.scheme == "http") && !uri.host.isNullOrBlank()) {
                    launchPlayer(uri)
                } else {
                    AlertDialog.Builder(this).setMessage("El enlace no es válido. Usa una dirección http:// o https:// completa.").setPositiveButton("Aceptar", null).show()
                }
            }.show()
    }

    private fun launchPlayer(uri: Uri) {
        startActivity(Intent(this, PlayerActivity::class.java).setData(uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
