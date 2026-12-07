package com.mpmplayer.android

import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    private val openMedia = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let {
            try {
                contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {}
            launchPlayer(it)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(9, 9, 9)
        window.navigationBarColor = android.graphics.Color.rgb(9, 9, 9)
        window.decorView.systemUiVisibility = 0
        if (intent?.action == Intent.ACTION_VIEW) {
            intent.data?.let { launchPlayer(it); return }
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
            text = "Tu contenido,\nsin complicaciones."
            textSize = 25f
            setTextColor(0xFFF0F0F0.toInt())
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(0, dp(9), 0, dp(18))
        })
        page.addView(action("▣", "ABRIR ARCHIVO", "Seleccionar vídeo o audio") {
            openMedia.launch(arrayOf("video/*", "audio/*"))
        })
        page.addView(action("▤", "EXPLORAR CARPETAS", "Abrir una ubicación del dispositivo") {
            startActivity(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE))
        })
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

    private fun launchPlayer(uri: Uri) {
        startActivity(Intent(this, PlayerActivity::class.java).setData(uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
