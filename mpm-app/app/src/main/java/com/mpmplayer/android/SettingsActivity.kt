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

class SettingsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF090909.toInt()
        window.navigationBarColor = 0xFF090909.toInt()
        val prefs = getSharedPreferences("mpm_settings", MODE_PRIVATE)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(28), dp(22), dp(24))
            setBackgroundColor(0xFF090909.toInt())
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(page) }

        page.addView(TextView(this).apply {
            text = "MPM  /  PLAYER"
            textSize = 10f
            letterSpacing = 0.22f
            setTextColor(0xFF888888.toInt())
        })
        page.addView(TextView(this).apply {
            text = "Configuración"
            textSize = 27f
            setTextColor(0xFFF2F2F2.toInt())
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setPadding(0, dp(7), 0, dp(22))
        })
        heading(page, "REPRODUCCIÓN")
        page.addView(toggleRow("Decodificación por hardware", "Usar el decodificador disponible del dispositivo.", "hwdec", true, prefs))
        page.addView(toggleRow("Reanudar reproducción", "Recordar la posición de cada archivo.", "resume", true, prefs))
        page.addView(toggleRow("Recordar audio y subtítulos", "Conservar las pistas elegidas para cada vídeo.", "remember_tracks", true, prefs))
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
        page.addView(toggleRow("Indicador visual de gestos", "Mostrar el nivel de brillo o volumen mientras deslizas.", "gesture_hud", true, prefs))
        page.addView(TextView(this).apply {
            text = "Sensibilidad de los gestos: " + prefs.getInt("gesture_sensitivity", 100) + "%   ›"
            textSize = 12f; setTextColor(0xFFEAEAEA.toInt()); setPadding(dp(13), dp(16), dp(13), dp(16))
            background = GradientDrawable().apply { setColor(0xFF151515.toInt()); setStroke(dp(1), 0xFF2D2D2D.toInt()); cornerRadius = dp(5).toFloat() }
            setOnClickListener {
                val levels = intArrayOf(50, 75, 100, 125, 150, 175, 200)
                val labels = levels.map { "$it%" }.toTypedArray()
                androidx.appcompat.app.AlertDialog.Builder(this@SettingsActivity).setTitle("Sensibilidad de gestos")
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
            text = "MPM Player 0.9.5\nReproductor multimedia independiente para Android.\nMotor interno: libmpv."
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
            setTextColor(0xFF858585.toInt())
            setPadding(0, dp(22), 0, dp(9))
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
                setColor(0xFF151515.toInt())
                setStroke(dp(1), 0xFF2D2D2D.toInt())
                cornerRadius = dp(3).toFloat()
            }
        }
        val textColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        textColumn.addView(TextView(this).apply {
            text = title
            textSize = 13f
            setTextColor(0xFFF0F0F0.toInt())
            typeface = Typeface.DEFAULT_BOLD
        })
        textColumn.addView(TextView(this).apply {
            text = detail
            textSize = 10f
            setTextColor(0xFF969696.toInt())
            setPadding(0, dp(4), 0, 0)
        })
        row.addView(textColumn, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(SwitchCompat(this).apply {
            isChecked = prefs.getBoolean(key, default)
            setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean(key, checked).apply() }
        })
        row.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
        return row
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
