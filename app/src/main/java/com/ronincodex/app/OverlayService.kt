package com.ronincodex.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.core.app.NotificationCompat

/**
 * Hosts two small floating windows: the fire panel (damage readout + three
 * body-part buttons) and, on demand, the calibration panel (a draggable
 * crosshair plus save buttons). Runs as a foreground service so Android
 * does not kill it while the user is inside another app (the game).
 */
class OverlayService : Service() {

    companion object {
        private const val CHANNEL_ID = "ronincodex_overlay"
        private const val NOTIF_ID = 1
        @Volatile var instance: OverlayService? = null
    }

    private lateinit var windowManager: WindowManager
    private var firePanel: View? = null
    private var calibPanel: View? = null
    private var crosshair: View? = null
    private var crosshairParams: WindowManager.LayoutParams? = null
    private var calibTarget: CalibTarget = CalibTarget.NONE

    private enum class CalibTarget { NONE, LEG, BODY, HEAD, OCR_TL, OCR_BR }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIF_ID, buildNotification())
        if (firePanel == null) showFirePanel()
        return START_STICKY
    }

    private fun overlayType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

    private fun panelParams(): WindowManager.LayoutParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        overlayType(),
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = 24
        y = 100
    }

    private fun showFirePanel() {
        val inflater = LayoutInflater.from(this)
        val view = inflater.inflate(R.layout.overlay_fire, null)
        val params = panelParams()
        makeDraggable(view, params)

        view.findViewById<Button>(R.id.btnLeg).setOnClickListener { fire(CalibrationStore.BodyPart.LEG) }
        view.findViewById<Button>(R.id.btnBody).setOnClickListener { fire(CalibrationStore.BodyPart.BODY) }
        view.findViewById<Button>(R.id.btnHead).setOnClickListener { fire(CalibrationStore.BodyPart.HEAD) }
        view.findViewById<Button>(R.id.btnCalibrate).setOnClickListener { showCalibrationPanel() }
        view.findViewById<Button>(R.id.btnCloseOverlay).setOnClickListener { stopSelf() }

        windowManager.addView(view, params)
        firePanel = view
    }

    private fun fire(part: CalibrationStore.BodyPart) {
        val point = CalibrationStore.getPoint(this, part)
        if (point == null) {
            updateDamageText("Сначала откалибруй: ${part.label}")
            return
        }
        CalibrationStore.setLastBodyPart(this, part)
        FireAccessibilityService.instance?.tapAt(point.first.toFloat(), point.second.toFloat())
            ?: updateDamageText("Включи службу спец. возможностей")
        CaptureService.beginOcrWindow()
    }

    fun showDamage(damage: Int) {
        updateDamageText("$damage")
    }

    private fun updateDamageText(text: String) {
        firePanel?.findViewById<TextView>(R.id.txtDamage)?.post {
            firePanel?.findViewById<TextView>(R.id.txtDamage)?.text = text
        }
    }

    // ---- Calibration ----

    private fun showCalibrationPanel() {
        if (calibPanel != null) return
        val inflater = LayoutInflater.from(this)
        val view = inflater.inflate(R.layout.overlay_calibration, null)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 320
        }

        view.findViewById<Button>(R.id.btnCalibLeg).setOnClickListener { selectCalibTarget(CalibTarget.LEG, "Нога") }
        view.findViewById<Button>(R.id.btnCalibBody).setOnClickListener { selectCalibTarget(CalibTarget.BODY, "Тело") }
        view.findViewById<Button>(R.id.btnCalibHead).setOnClickListener { selectCalibTarget(CalibTarget.HEAD, "Голова") }
        view.findViewById<Button>(R.id.btnCalibOcrTopLeft).setOnClickListener {
            selectCalibTarget(CalibTarget.OCR_TL, "Зона урона — угол 1")
        }
        view.findViewById<Button>(R.id.btnCalibOcrBottomRight).setOnClickListener {
            selectCalibTarget(CalibTarget.OCR_BR, "Зона урона — угол 2")
        }
        view.findViewById<Button>(R.id.btnSavePoint).setOnClickListener { saveCalibPoint() }
        view.findViewById<Button>(R.id.btnExitCalibration).setOnClickListener { hideCalibrationPanel() }

        windowManager.addView(view, params)
        calibPanel = view
        selectCalibTarget(CalibTarget.BODY, "Тело")
    }

    private fun selectCalibTarget(target: CalibTarget, label: String) {
        calibTarget = target
        calibPanel?.findViewById<TextView>(R.id.txtCalibTarget)?.text = "Метка: $label — перетащи и сохрани"
        showCrosshair()
    }

    private fun showCrosshair() {
        if (crosshair == null) {
            val dot = View(this).apply { setBackgroundColor(Color.parseColor("#FFD1432D")) }
            val params = WindowManager.LayoutParams(
                36, 36, overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = 400
                y = 600
            }
            dot.setOnTouchListener { v, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> true
                    MotionEvent.ACTION_MOVE -> {
                        params.x = event.rawX.toInt() - v.width / 2
                        params.y = event.rawY.toInt() - v.height / 2
                        windowManager.updateViewLayout(v, params)
                        true
                    }
                    else -> false
                }
            }
            windowManager.addView(dot, params)
            crosshair = dot
            crosshairParams = params
        }
    }

    private fun saveCalibPoint() {
        val params = crosshairParams ?: return
        val x = params.x
        val y = params.y
        when (calibTarget) {
            CalibTarget.LEG -> CalibrationStore.savePoint(this, CalibrationStore.BodyPart.LEG, x, y)
            CalibTarget.BODY -> CalibrationStore.savePoint(this, CalibrationStore.BodyPart.BODY, x, y)
            CalibTarget.HEAD -> CalibrationStore.savePoint(this, CalibrationStore.BodyPart.HEAD, x, y)
            CalibTarget.OCR_TL -> CalibrationStore.saveOcrCorner(this, topLeft = true, x = x, y = y)
            CalibTarget.OCR_BR -> CalibrationStore.saveOcrCorner(this, topLeft = false, x = x, y = y)
            CalibTarget.NONE -> {}
        }
        calibPanel?.findViewById<TextView>(R.id.txtCalibTarget)?.text = "Сохранено: $calibTarget"
    }

    private fun hideCalibrationPanel() {
        crosshair?.let { windowManager.removeView(it) }
        crosshair = null
        crosshairParams = null
        calibPanel?.let { windowManager.removeView(it) }
        calibPanel = null
        calibTarget = CalibTarget.NONE
    }

    private fun makeDraggable(view: View, params: WindowManager.LayoutParams) {
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        view.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (event.rawX - touchX).toInt()
                    params.y = startY + (event.rawY - touchY).toInt()
                    windowManager.updateViewLayout(v, params)
                    true
                }
                else -> false
            }
        }
    }

    private fun buildNotification(): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "roninCodex overlay", NotificationManager.IMPORTANCE_LOW
            )
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(channel)
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("roninCodex")
            .setContentText("Панель активна")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        hideCalibrationPanel()
        firePanel?.let { windowManager.removeView(it) }
        firePanel = null
        if (instance === this) instance = null
        super.onDestroy()
    }
}
