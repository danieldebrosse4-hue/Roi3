package com.asistente

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.abs

class Burbuja : Service() {
    private var icono: TextView? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val avisos = getSystemService(NotificationManager::class.java)
        avisos.createNotificationChannel(NotificationChannel("roi", "Roi", NotificationManager.IMPORTANCE_LOW))
        startForeground(1, Notification.Builder(this, "roi")
            .setContentTitle("Roi activo")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .build())
        if (!Settings.canDrawOverlays(this)) return

        val ventanas = getSystemService(WindowManager::class.java)
        val lado = (60 * resources.displayMetrics.density).toInt()
        val p = WindowManager.LayoutParams(
            lado, lado,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        p.gravity = Gravity.TOP or Gravity.START
        p.y = 300

        val vista = TextView(this)
        vista.text = "Roi"
        vista.setTextColor(Color.WHITE)
        vista.gravity = Gravity.CENTER
        vista.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.rgb(30, 100, 220))
        }

        var x0 = 0f
        var y0 = 0f
        var px = 0
        var py = 0
        var movido = false
        vista.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    x0 = e.rawX; y0 = e.rawY; px = p.x; py = p.y; movido = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - x0
                    val dy = e.rawY - y0
                    if (abs(dx) > 15 || abs(dy) > 15) movido = true
                    if (movido) {
                        p.x = px + dx.toInt()
                        p.y = py + dy.toInt()
                        ventanas.updateViewLayout(vista, p)
                    }
                }
                MotionEvent.ACTION_UP -> if (!movido) {
                    startActivity(Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        .putExtra("activar", true))
                }
            }
            true
        }
        ventanas.addView(vista, p)
        icono = vista
    }

    override fun onDestroy() {
        icono?.let { getSystemService(WindowManager::class.java).removeView(it) }
        super.onDestroy()
    }
}
