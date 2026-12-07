package com.mpmplayer.android

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    private val openMedia = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let { launchPlayer(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
        if (intent?.action == Intent.ACTION_VIEW) {
            intent.data?.let { launchPlayer(it); return }
        }
        showHome()
    }

    private fun showHome() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(26), dp(34), dp(26), dp(22))
            setBackgroundColor(0xFF090909.toInt())
        }
        root.addView(TextView(this).apply {
            text = "MPM"
            textSize = 46f
            letterSpacing = 0.10f
            setTextColor(-1)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "PLAYER"
            textSize = 12f
            letterSpacing = 0.38f
            setTextColor(0xFF999999.toInt())
        })
        root.addView(rule(), LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(28); bottomMargin = dp(22) })
        root.addView(TextView(this).apply {
            text = "REPRODUCCIÓN MULTIMEDIA"
            textSize = 11f
            letterSpacing = 0.12f
            setTextColor(0xFF888888.toInt())
            gravity = Gravity.START
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        root.addView(action("ABRIR ARCHIVO", "Selecciona un vídeo o archivo de audio") {
            openMedia.launch(arrayOf("video/*", "audio/*"))
        })
        root.addView(action("CARPETAS", "Explorar el almacenamiento del dispositivo") {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            startActivity(i)
        })
        root.addView(action("CONFIGURACIÓN", "Preferencias de reproducción y pantalla") {
            startActivity(Intent(this, SettingsActivity::class.java))
        })
        root.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        root.addView(TextView(this).apply {
            text = "MPM PLAYER  •  ANDROID"
            textSize = 10f
            letterSpacing = 0.12f
            setTextColor(0xFF666666.toInt())
        })
        setContentView(root)
    }

    private fun action(title: String, detail: String, click: () -> Unit): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            setBackgroundColor(0xFF1A1A1A.toInt())
            isClickable = true
            isFocusable = true
            setOnClickListener { click() }
        }
        box.addView(TextView(this).apply {
            text = title
            textSize = 14f
            letterSpacing = 0.08f
            setTextColor(-1)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        box.addView(TextView(this).apply {
            text = detail
            textSize = 12f
            setTextColor(0xFF999999.toInt())
            setPadding(0, dp(5), 0, 0)
        })
        return box.also { (it.layoutParams as? LinearLayout.LayoutParams)?.bottomMargin = dp(10) }
            .apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) } }
    }

    private fun rule() = View(this).apply { setBackgroundColor(0xFF333333.toInt()) }
    private fun launchPlayer(uri: Uri) {
        startActivity(Intent(this, PlayerActivity::class.java).setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
