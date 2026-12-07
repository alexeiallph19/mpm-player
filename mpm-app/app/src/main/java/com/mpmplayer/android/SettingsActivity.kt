package com.mpmplayer.android

import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class SettingsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("mpm_settings", MODE_PRIVATE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(26), dp(22), dp(20))
            setBackgroundColor(0xFF0A0A0A.toInt())
        }
        root.addView(TextView(this).apply {
            text = "CONFIGURACIÓN"
            textSize = 22f
            letterSpacing = 0.08f
            setTextColor(-1)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        root.addView(TextView(this).apply {
            text = "REPRODUCCIÓN"
            textSize = 11f
            letterSpacing = 0.16f
            setTextColor(0xFF888888.toInt())
            setPadding(0, dp(28), 0, dp(10))
        })
        root.addView(toggle("Decodificación por hardware", "hwdec", true, prefs))
        root.addView(toggle("Reanudar desde la última posición", "resume", true, prefs))
        root.addView(toggle("Mantener pantalla encendida", "keep_screen", true, prefs))
        root.addView(TextView(this).apply {
            text = "PANTALLA"
            textSize = 11f
            letterSpacing = 0.16f
            setTextColor(0xFF888888.toInt())
            setPadding(0, dp(28), 0, dp(10))
        })
        root.addView(toggle("Girar automáticamente", "rotate", true, prefs))
        root.addView(TextView(this).apply {
            text = "ACERCA DE MPM PLAYER\nVersión 0.2.0\nReproductor multimedia para Android."
            textSize = 12f
            setLineSpacing(dp(4).toFloat(), 1f)
            setTextColor(0xFFAAAAAA.toInt())
            setPadding(0, dp(30), 0, 0)
        })
        setContentView(root)
    }

    private fun toggle(label: String, key: String, default: Boolean, prefs: android.content.SharedPreferences) =
        Switch(this).apply {
            text = label
            textSize = 14f
            setTextColor(-1)
            gravity = Gravity.CENTER_VERTICAL
            isChecked = prefs.getBoolean(key, default)
            setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean(key, checked).apply() }
            setPadding(0, dp(10), 0, dp(10))
        }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
