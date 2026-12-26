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
import java.util.concurrent.Executors
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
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
    private val thumbnailExecutor = Executors.newFixedThreadPool(2) { task -> Thread(task, "MPM-library-thumbnails").apply { isDaemon = true } }
    private var activeSection: String = "all"
    private var selectedMediaFolder: String? = null
    private var folderReturnSection: String = "folders"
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

    private lateinit var contentPage: LinearLayout
    private var currentTab: String = "videos"
    private lateinit var bottomNavigation: LinearLayout

    private fun showHome() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF090B0E.toInt())
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(12))
            setBackgroundColor(0xFF090B0E.toInt())
        }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(TextView(this).apply {
            text = "MPM"
            textSize = 21f
            letterSpacing = 0.08f
            setTextColor(0xFFF5F6F8.toInt())
            typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
        })
        brand.addView(TextView(this).apply {
            text = "PLAYER"
            textSize = 8f
            letterSpacing = 0.24f
            setTextColor(0xFF8B95A3.toInt())
        })
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        fun headerAction(symbol: String, description: String, action: () -> Unit): TextView =
            TextView(this).apply {
                text = symbol
                contentDescription = description
                textSize = 21f
                gravity = Gravity.CENTER
                setTextColor(0xFFE9EDF3.toInt())
                background = GradientDrawable().apply {
                    setColor(0xFF171C23.toInt())
                    cornerRadius = dp(13).toFloat()
                }
                isClickable = true
                isFocusable = true
                setOnClickListener { action() }
            }
        header.addView(headerAction("↕", "Ordenar", { showSortOptions() }),
            LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(9) })
        header.addView(headerAction("＋", "Abrir archivo", {
            openMedia.launch(arrayOf("video/*", "audio/*"))
        }), LinearLayout.LayoutParams(dp(42), dp(42)))
        root.addView(header)
        root.addView(View(this).apply { setBackgroundColor(0xFF1C222B.toInt()) },
            LinearLayout.LayoutParams(-1, dp(1)))
        contentPage = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(17), dp(18), dp(22))
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            addView(contentPage)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        bottomNavigation = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(8), dp(18), dp(8))
            setBackgroundColor(0xFF0D1015.toInt())
        }
        listOf("videos" to "Biblioteca", "settings" to "Ajustes").forEach { (tab, label) ->
            val item = LinearLayout(this).apply {
                tag = tab
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(7), dp(10), dp(6))
                isClickable = true
                isFocusable = true
                background = GradientDrawable().apply {
                    setColor(if (tab == currentTab) 0xFF202833.toInt() else 0x00000000)
                    cornerRadius = dp(12).toFloat()
                }
                setOnClickListener { renderTab(tab) }
            }
            item.addView(TextView(this).apply {
                text = if (tab == "videos") "▦" else "⚙"
                textSize = 19f
                gravity = Gravity.CENTER
                setTextColor(if (tab == currentTab) 0xFFE8EDF5.toInt() else 0xFF77818E.toInt())
            })
            item.addView(TextView(this).apply {
                text = label
                textSize = 10f
                gravity = Gravity.CENTER
                setTextColor(if (tab == currentTab) 0xFFF5F6F8.toInt() else 0xFF858D99.toInt())
            })
            bottomNavigation.addView(item, LinearLayout.LayoutParams(0, -2, 1f).apply {
                marginStart = dp(5); marginEnd = dp(5)
            })
        }
        root.addView(bottomNavigation)
        root.setOnApplyWindowInsetsListener { view, insets ->
            val bottomInset = if (Build.VERSION.SDK_INT >= 30)
                insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
            else insets.systemWindowInsetBottom
            view.setPadding(0, 0, 0, bottomInset)
            insets
        }
        setContentView(root)
        root.requestApplyInsets()
        renderTab("videos")
    }

    private fun renderTab(tab: String) {
        currentTab = tab
        if (::bottomNavigation.isInitialized) {
            for (i in 0 until bottomNavigation.childCount) {
                val item = bottomNavigation.getChildAt(i)
                val selected = item.tag == tab
                if (item is LinearLayout && item.childCount >= 2) {
                    (item.getChildAt(0) as? TextView)?.setTextColor(if (selected) 0xFFFFFFFF.toInt() else 0xFF858585.toInt())
                    (item.getChildAt(1) as? TextView)?.setTextColor(if (selected) 0xFFFFFFFF.toInt() else 0xFF858585.toInt())
                }
            }
        }
        contentPage.removeAllViews()
        libraryList = GridLayout(this).apply {
            columnCount = 2
            useDefaultMargins = false
            alignmentMode = GridLayout.ALIGN_BOUNDS
        }
        when (tab) {
            "videos" -> {
                activeSection = if (activeSection.isBlank()) "all" else activeSection
                contentPage.addView(TextView(this).apply {
                    text = when (activeSection) {
                        "favorites" -> "Favoritos"
                        "history" -> "Continuar viendo"
                        "downloads" -> "Descargas"
                        "folders" -> "Carpetas"
                        else -> "Biblioteca"
                    }
                    textSize = 27f
                    setTextColor(0xFFF4F6F8.toInt())
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setPadding(0, dp(2), 0, dp(3))
                })
                libraryStatus = TextView(this).apply {
                    text = "Tu colección local"
                    textSize = 12f
                    setTextColor(0xFF8E98A6.toInt())
                    setPadding(0, 0, 0, dp(15))
                }
                contentPage.addView(libraryStatus)
                val sectionBar = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                listOf("Todo" to "all", "Carpetas" to "folders", "Descargas" to "downloads",
                    "Favoritos" to "favorites", "Historial" to "history").forEach { (label, section) ->
                    val tabView = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        setPadding(dp(9), dp(8), dp(9), dp(8))
                        isClickable = true
                        isFocusable = true
                        setOnClickListener {
                            activeSection = section
                            selectedMediaFolder = null
                            renderTab("videos")
                            selectSection(section)
                        }
                    }
                    tabView.addView(TextView(this).apply {
                        text = label
                        textSize = 12f
                        gravity = Gravity.CENTER
                        setTextColor(if (activeSection == section) 0xFFF4F6F8.toInt() else 0xFF7F8996.toInt())
                        typeface = if (activeSection == section)
                            Typeface.create("sans-serif-medium", Typeface.NORMAL) else Typeface.DEFAULT
                    })
                    tabView.addView(View(this).apply {
                        setBackgroundColor(if (activeSection == section) 0xFFB7C7DC.toInt() else 0x00000000)
                    }, LinearLayout.LayoutParams(dp(18), dp(2)).apply { topMargin = dp(7) })
                    sectionBar.addView(tabView, LinearLayout.LayoutParams(0, -2, 1f))
                }
                contentPage.addView(sectionBar)
                contentPage.addView(View(this).apply { setBackgroundColor(0xFF242B35.toInt()) },
                    LinearLayout.LayoutParams(-1, dp(1)).apply { bottomMargin = dp(12) })
                val actionRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, 0, 0, dp(8))
                }
                val countHint = TextView(this).apply {
                    text = "VÍDEOS"
                    textSize = 9f
                    letterSpacing = 0.14f
                    setTextColor(0xFF778392.toInt())
                }
                actionRow.addView(countHint, LinearLayout.LayoutParams(0, -2, 1f))
                val refresh = TextView(this).apply {
                    text = "Actualizar"
                    textSize = 11f
                    setTextColor(0xFFB8C5D5.toInt())
                    setPadding(dp(10), dp(7), dp(5), dp(7))
                    isClickable = true
                    setOnClickListener { checkLibraryPermission() }
                }
                actionRow.addView(refresh)
                contentPage.addView(actionRow)
                libraryList = GridLayout(this).apply {
                    columnCount = 2
                    useDefaultMargins = false
                    alignmentMode = GridLayout.ALIGN_BOUNDS
                }
                contentPage.addView(libraryList, LinearLayout.LayoutParams(-1, -2))
                permissionRow = action("▣", "PERMITIR ACCESO A VÍDEOS", "Necesario para detectar archivos") {
                    val p = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE
                    permissionRequest.launch(p)
                }
                permissionRow.visibility = View.GONE
                contentPage.addView(permissionRow)
                checkLibraryPermission()
            }
            "folders" -> {
                activeSection = "folders"
                contentPage.addView(sectionLabel("BIBLIOTECA LOCAL"))
                contentPage.addView(TextView(this).apply {
                    text = "Carpetas"
                    textSize = 30f
                    setTextColor(0xFFF4F5F7.toInt())
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setPadding(0, dp(4), 0, dp(5))
                })
                contentPage.addView(TextView(this).apply {
                    text = "Explora tus ubicaciones y continúa donde guardas tus vídeos."
                    textSize = 12f
                    setTextColor(0xFF9299A3.toInt())
                    setPadding(0, 0, 0, dp(15))
                })
                libraryStatus = TextView(this).apply {
                    text = "Buscando carpetas…"
                    textSize = 11f
                    setTextColor(0xFF9299A3.toInt())
                    setPadding(0, dp(4), 0, dp(10))
                }
                contentPage.addView(libraryStatus)
                contentPage.addView(libraryList, LinearLayout.LayoutParams(-1, -2))
                permissionRow = action("▣", "PERMITIR ACCESO", "Necesario para mostrar tus carpetas") {
                    val p = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE
                    permissionRequest.launch(p)
                }
                permissionRow.visibility = View.GONE
                contentPage.addView(permissionRow)
                contentPage.addView(action("＋", "AÑADIR UBICACIÓN", "Elegir una carpeta del almacenamiento") {
                    folderPicker.launch(null)
                })
                checkLibraryPermission()
            }
            "settings" -> {
                contentPage.addView(sectionLabel("PREFERENCIAS"))
                contentPage.addView(TextView(this).apply {
                    text = "Ajustes"
                    textSize = 27f
                    setTextColor(0xFFF2F2F2.toInt())
                    setPadding(0, dp(5), 0, dp(18))
                })
                contentPage.addView(action("⚙", "CONFIGURACIÓN", "Reproducción, pantalla y controles") {
                    startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
                })
                contentPage.addView(sectionLabel("REPRODUCCIÓN"))
                contentPage.addView(action("↗", "ABRIR ENLACE", "Reproducir desde una dirección HTTP o HTTPS") { showUrlDialog() })
                contentPage.addView(action("▣", "ABRIR ARCHIVO", "Seleccionar vídeo o audio") {
                    openMedia.launch(arrayOf("video/*", "audio/*"))
                })
            }
            else -> {
                contentPage.addView(sectionLabel("TU BIBLIOTECA"))
                contentPage.addView(TextView(this).apply {
                    text = "Todo tu contenido.\nListo para reproducir."
                    textSize = 27f
                    setTextColor(0xFFF2F2F2.toInt())
                    typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                    setPadding(0, dp(8), 0, dp(18))
                })
                contentPage.addView(action("▣", "EXPLORAR VÍDEOS", "Ver los archivos multimedia detectados") { renderTab("videos") })
                contentPage.addView(action("▰", "EXPLORAR CARPETAS", "Abrir una ubicación del dispositivo") { renderTab("folders") })
                contentPage.addView(action("★", "FAVORITOS", "Tus archivos guardados") {
                    renderTab("videos")
                    selectSection("favorites")
                })
                contentPage.addView(action("◷", "HISTORIAL", "Continuar reproduciendo archivos recientes") {
                    renderTab("videos")
                    selectSection("history")
                })
                contentPage.addView(action("↗", "ABRIR ENLACE", "Reproducir desde Internet") { showUrlDialog() })
                contentPage.addView(action("＋", "ABRIR ARCHIVO", "Seleccionar vídeo o audio manualmente") {
                    openMedia.launch(arrayOf("video/*", "audio/*"))
                })
                contentPage.addView(TextView(this).apply {
                    text = "MPM PLAYER  •  ANDROID"
                    textSize = 9f
                    letterSpacing = 0.16f
                    setTextColor(0xFF666666.toInt())
                    gravity = Gravity.CENTER
                    setPadding(0, dp(28), 0, dp(10))
                })
            }
        }
    }

    @Deprecated("Use OnBackPressedDispatcher")
    override fun onBackPressed() {
        if ((currentTab == "videos" || currentTab == "folders") && selectedMediaFolder != null) {
            selectedMediaFolder = null
            activeSection = folderReturnSection
            loadLibrary(folderReturnSection)
        } else if (currentTab == "videos" && activeSection != "all") {
            selectSection("all")
        } else if (currentTab != "folders") {
            super.onBackPressed()
        } else {
            super.onBackPressed()
        }
    }

    private fun checkLibraryPermission() {
        val p = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED) loadLibrary()
        else { libraryStatus.text = "Concede acceso para detectar vídeos."; permissionRow.visibility = View.VISIBLE }
    }
    override fun onResume() {
        super.onResume()
        // MainActivity remains alive while SettingsActivity is on top. Keep the current
        // library and scroll position instead of querying MediaStore on every return.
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
            "folders" -> loadLibrary("folders")
            else -> loadLibrary(if (currentTab == "folders") "folders" else "all")
        }
    }
    private fun selectSection(section: String) {
        activeSection = section
        when (section) {
            "downloads" -> loadLibrary("downloads")
            "folders" -> loadLibrary("folders")
            "favorites" -> showSavedMedia("library_favorites", "Favoritos")
            "history" -> showSavedMedia("library_history", "Historial")
            else -> loadLibrary("all")
        }
    }
    private fun sectionChip(label: String, section: String): TextView = TextView(this).apply {
        text = label; textSize = 10f; letterSpacing = 0.05f; gravity = Gravity.CENTER
        setTextColor(if (activeSection == section) 0xFFFFFFFF.toInt() else 0xFFB8BEC8.toInt()); setPadding(dp(12), dp(8), dp(12), dp(8))
        background = GradientDrawable().apply { setColor(if (activeSection == section) 0xFF79AFFF.toInt() else 0xFF202328.toInt()); setStroke(dp(1), if (activeSection == section) 0xFF79AFFF.toInt() else 0xFF343941.toInt()); cornerRadius = dp(20).toFloat() }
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
            if (section == "folders" && folderPath == null) {
                val groups = videos.groupBy { it.folder }
                groups.toSortedMap(String.CASE_INSENSITIVE_ORDER).forEach { (folder, items) ->
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(4), dp(13), dp(4), dp(13))
                        isClickable = true
                        isFocusable = true
                        background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x22FFFFFF), GradientDrawable().apply { setColor(0xFF15171B.toInt()); cornerRadius = dp(12).toFloat() }, null)
                        setOnClickListener {
                            folderReturnSection = "folders"
                            selectedMediaFolder = folder
                            activeSection = "all"
                            loadLibrary("all")
                        }
                    }
                    row.addView(TextView(this).apply {
                        text = "▱"
                        textSize = 22f
                        gravity = Gravity.CENTER
                        setTextColor(0xFFB8C6D8.toInt())
                        background = GradientDrawable().apply {
                            setColor(0xFF1D2630.toInt())
                            cornerRadius = dp(14).toFloat()
                        }
                        setPadding(dp(10), dp(8), dp(10), dp(8))
                        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(14) }
                    })
                    val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                    labels.addView(TextView(this).apply {
                        text = folder.substringAfterLast('/').ifBlank { "Almacenamiento interno" }
                        textSize = 15f
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                        setTextColor(0xFFF4F5F7.toInt())
                    })
                    labels.addView(TextView(this).apply {
                        text = if (items.size == 1) "1 vídeo" else "${items.size} vídeos"
                        textSize = 12f
                        setTextColor(0xFF9299A3.toInt())
                        setPadding(0, dp(4), 0, 0)
                    })
                    row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
                    row.addView(TextView(this).apply {
                        text = "›"
                        textSize = 25f
                        setTextColor(0xFF747D89.toInt())
                        gravity = Gravity.CENTER
                    }, LinearLayout.LayoutParams(dp(28), -2))
                    val group = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(row, LinearLayout.LayoutParams(-1, -2))
                        addView(View(this@MainActivity).apply { setBackgroundColor(0xFF24272B.toInt()) },
                            LinearLayout.LayoutParams(-1, dp(1)))
                    }
                    libraryList.addView(group, GridLayout.LayoutParams().apply {
                        width = -1
                        height = -2
                        columnSpec = GridLayout.spec(0, 2)
                    })
                }
            } else {
                if (folderPath != null) {
                    val back = TextView(this).apply {
                        text = "‹   Todas las carpetas"
                        textSize = 13f
                        setTextColor(0xFFE0E0E0.toInt())
                        setPadding(dp(8), dp(12), dp(8), dp(12))
                        isClickable = true
                        isFocusable = true
                        setOnClickListener {
                            selectedMediaFolder = null
                            activeSection = folderReturnSection
                            loadLibrary(folderReturnSection)
                        }
                    }
                    libraryList.addView(back, GridLayout.LayoutParams().apply {
                        width = -1
                        height = -2
                        columnSpec = GridLayout.spec(0, 2)
                    })
    
                }
                videos.filter { folderPath == null || it.folder.equals(folderPath, true) }.forEach { item ->
                    libraryList.addView(mediaRow(item.uri, item.name, item.duration, item.size))
                }
            }
            val count = if (folderPath == null) videos.size else videos.count { it.folder.equals(folderPath, true) || it.folder.substringAfterLast('/').equals(folderPath.substringAfterLast('/'), true) }
            libraryStatus.text = when {
                count == 0 -> if (section == "downloads") "No hay vídeos en Descargas." else "No se encontraron vídeos."
                section == "folders" -> "${videos.map { it.folder }.distinct().size} carpetas disponibles"
                section == "downloads" -> "$count vídeos descargados"
                folderPath != null -> "$folderPath · $count vídeos"
                else -> "${videos.map { it.folder }.distinct().size} carpetas · $count vídeos"
            }
            permissionRow.visibility = View.GONE
        } catch (e: Exception) { libraryStatus.text = "Error al leer vídeos: ${e.localizedMessage}" }
    }
    private fun showMediaStoreFolderContents(folder: String) {
        selectedMediaFolder = folder
        activeSection = "all"
        loadLibrary("all")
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
             setPadding(0, 0, 0, dp(9))
            background = GradientDrawable().apply { setColor(0x00000000); cornerRadius = dp(8).toFloat() }
            isClickable = true; isFocusable = true; setOnClickListener { launchPlayer(uri) }
        }
        val preview = FrameLayout(this).apply {
            background = GradientDrawable().apply { setColor(0xFF171C23.toInt()); cornerRadius = dp(9).toFloat() }
            clipToOutline = true
        }
        val image = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(0xFF20242A.toInt())
            contentDescription = name
            tag = uri.toString()
        }
        thumbnailExecutor.execute {
            val bitmap = try {
                if (Build.VERSION.SDK_INT >= 29) contentResolver.loadThumbnail(uri, android.util.Size(dp(480), dp(270)), null) else null
            } catch (_: Exception) { null }
            if (bitmap != null) runOnUiThread {
                if (!isFinishing && !isDestroyed && image.tag == uri.toString()) image.setImageBitmap(bitmap)
                else bitmap.recycle()
            }
        }
        preview.addView(image, FrameLayout.LayoutParams(-1, -1))
        val playMark = TextView(this).apply {
            text = "▶"; textSize = 11f; gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            background = GradientDrawable().apply { setColor(0x99070A0E.toInt()); shape = GradientDrawable.OVAL }
        }
        preview.addView(playMark, FrameLayout.LayoutParams(dp(28), dp(28), Gravity.BOTTOM or Gravity.START).apply {
            setMargins(dp(8), 0, 0, dp(8))
        })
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
        card.addView(TextView(this).apply {
            text = name; textSize = 12f; maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(0xFFE6EAF0.toInt())
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(dp(2), dp(8), dp(2), dp(1))
        }, LinearLayout.LayoutParams(-1, -2))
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
        MaterialAlertDialogBuilder(this).setTitle("Ordenar biblioteca")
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
        MaterialAlertDialogBuilder(this)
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
                    MaterialAlertDialogBuilder(this).setMessage("El enlace no es válido. Usa una dirección http:// o https:// completa.").setPositiveButton("Aceptar", null).show()
                }
            }.show()
    }

    private fun launchPlayer(uri: Uri) {
        startActivity(Intent(this, PlayerActivity::class.java).setData(uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
