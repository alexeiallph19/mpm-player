package com.mpmplayer.android

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.widget.SwitchCompat
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class SettingsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF090909.toInt()
        window.navigationBarColor = 0xFF090909.toInt()
        val prefs = getSharedPreferences("mpm_settings", MODE_PRIVATE)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(28))
            setBackgroundColor(0xFF080A0D.toInt())
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(page) }

        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(22))
        }
        toolbar.addView(TextView(this).apply {
            text = "‹"
            textSize = 30f
            gravity = Gravity.CENTER
            setTextColor(0xFFF2F4F7.toInt())
            background = GradientDrawable().apply {
                setColor(0xFF1A2029.toInt())
                cornerRadius = dp(13).toFloat()
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(13) })
        val toolbarTitle = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        toolbarTitle.addView(TextView(this).apply {
            text = "MPM PLAYER"
            textSize = 9f
            letterSpacing = 0.18f
            setTextColor(0xFFFF8A35.toInt())
        })
        toolbarTitle.addView(TextView(this).apply {
            text = "Ajustes"
            textSize = 23f
            setTextColor(0xFFF4F6F8.toInt())
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        toolbar.addView(toolbarTitle)
        page.addView(toolbar)
        heading(page, "REPRODUCCIÓN")
        page.addView(toggleRow("Decodificación por hardware", "Usar el decodificador disponible del dispositivo.", "hwdec", true, prefs))
        heading(page, "BIBLIOTECA")
        page.addView(TextView(this).apply {
            text = "La biblioteca permite guardar favoritos, consultar el historial y ordenar por fecha, nombre o tamaño."
            textSize = 11f
            setTextColor(0xFF969696.toInt())
            setPadding(0, dp(3), 0, dp(8))
        })
        heading(page, "INTERFAZ Y GESTOS")
        page.addView(toggleRow("Gestos de doble toque", "Toca dos veces a un lado del vídeo para avanzar o retroceder.", "gestures", true, prefs))
        page.addView(toggleRow("Gesto de brillo (lado izquierdo)", "Desliza verticalmente en el lado izquierdo del vídeo para ajustar el brillo.", "brightness_gesture", true, prefs))
        page.addView(toggleRow("Gesto de volumen (lado derecho)", "Desliza verticalmente en el lado derecho del vídeo para ajustar el volumen.", "volume_gesture", true, prefs))
        page.addView(TextView(this).apply {
            text = "Sensibilidad de los gestos: " + prefs.getInt("gesture_sensitivity", 100) + "%   ›"
            textSize = 12f; setTextColor(0xFFEAEAEA.toInt()); setPadding(dp(13), dp(16), dp(13), dp(16))
            background = GradientDrawable().apply { setColor(0xFF151515.toInt()); setStroke(dp(1), 0xFF2D2D2D.toInt()); cornerRadius = dp(12).toFloat() }
            setOnClickListener {
                val levels = intArrayOf(50, 75, 100, 125, 150, 175, 200)
                val labels = levels.map { "$it%" }.toTypedArray()
                MaterialAlertDialogBuilder(this@SettingsActivity).setTitle("Sensibilidad de gestos")
                    .setSingleChoiceItems(labels, levels.indexOf(prefs.getInt("gesture_sensitivity", 100)).coerceAtLeast(0)) { dialog, which ->
                        prefs.edit().putInt("gesture_sensitivity", levels[which]).apply()
                        text = "Sensibilidad de los gestos: " + levels[which] + "%   ›"
                        dialog.dismiss()
                    }.setNegativeButton("Cancelar", null).show()
            }
        })
        page.addView(toggleRow("Entrar automáticamente en PiP", "Al salir de la app, mantener el vídeo en una ventana flotante.", "pip_auto", false, prefs))
        page.addView(TextView(this).apply {
            text = "Intervalo de avance y retroceso: " + prefs.getInt("seek_seconds", 10) + " segundos   ›"
            textSize = 12f
            setTextColor(0xFFEAEAEA.toInt())
            setPadding(dp(13), dp(16), dp(13), dp(16))
            background = GradientDrawable().apply {
                setColor(0xFF151515.toInt())
                setStroke(dp(1), 0xFF2D2D2D.toInt())
                cornerRadius = dp(5).toFloat()
            }
            setOnClickListener {
                val values = intArrayOf(5, 10, 15, 30, 60)
                androidx.appcompat.app.AlertDialog.Builder(this@SettingsActivity)
                    .setTitle("Intervalo de salto")
                    .setSingleChoiceItems(arrayOf("5 segundos", "10 segundos", "15 segundos", "30 segundos", "60 segundos"),
                        values.indexOf(prefs.getInt("seek_seconds", 10)).coerceAtLeast(0)) { dialog, which ->
                        prefs.edit().putInt("seek_seconds", values[which]).apply()
                        text = "Intervalo de avance y retroceso: " + values[which] + " segundos   ›"
                        dialog.dismiss()
                    }.setNegativeButton("Cancelar", null).show()
            }
        })
        heading(page, "PANTALLA")
        page.addView(toggleRow("Mantener pantalla encendida", "Evitar que la pantalla se apague durante el vídeo.", "keep_screen", true, prefs))
        page.addView(toggleRow("Giro automático", "Permitir cambiar entre las orientaciones compatibles.", "rotate", true, prefs))
        heading(page, "ACERCA DE")
        page.addView(TextView(this).apply {
            text = "MPM Player\nReproductor multimedia independiente para Android.\nMotor interno: libmpv."
            textSize = 12f
            setLineSpacing(dp(5).toFloat(), 1f)
            setTextColor(0xFF9A9A9A.toInt())
            setPadding(0, dp(5), 0, dp(12))
        })
        setContentView(scroll)
    }

    private fun heading(parent: LinearLayout, text: String) {
        parent.addView(TextView(this).apply {
            this.text = text
            textSize = 10f
            letterSpacing = 0.18f
            setTextColor(0xFFFF8A35.toInt())
            setPadding(dp(2), dp(24), 0, dp(10))
        })
    }

    private fun toggleRow(
        title: String,
        detail: String,
        key: String,
        default: Boolean,
        prefs: android.content.SharedPreferences
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(13), dp(12), dp(10), dp(12))
            background = GradientDrawable().apply {
                setColor(0xFF141A22.toInt())
                setStroke(dp(1), 0xFF28313D.toInt())
                cornerRadius = dp(15).toFloat()
            }
        }
        val textColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        textColumn.addView(TextView(this).apply {
            text = title
            textSize = 13f
            setTextColor(0xFFF0F2F5.toInt())
            typeface = Typeface.DEFAULT_BOLD
        })
        textColumn.addView(TextView(this).apply {
            text = detail
            textSize = 10f
            setTextColor(0xFF9AA4B2.toInt())
            setPadding(0, dp(4), 0, 0)
        })
        row.addView(textColumn, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(SwitchCompat(this).apply {
            isChecked = prefs.getBoolean(key, default)
            thumbTintList = android.content.res.ColorStateList.valueOf(0xFFF2F2F2.toInt())
            trackTintList = android.content.res.ColorStateList.valueOf(0xFF596273.toInt())
            setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean(key, checked).apply() }
        })
        row.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
        return row
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
