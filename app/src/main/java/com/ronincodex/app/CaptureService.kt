package com.ronincodex.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.ronincodex.app.db.AppDatabase
import com.ronincodex.app.db.ShotRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.nio.ByteBuffer

/**
 * Captures the screen via MediaProjection, and — only for a short window
 * right after a shot is fired — OCRs the calibrated damage-number region
 * and logs the result against the current weapon/body part.
 */
class CaptureService : Service() {

    companion object {
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        private const val CHANNEL_ID = "ronincodex_capture"
        private const val NOTIF_ID = 2
        private const val OCR_WINDOW_MS = 900L

        @Volatile private var instance: CaptureService? = null

        fun beginOcrWindow() {
            instance?.armOcr()
        }
    }

    private lateinit var mediaProjection: MediaProjection
    private lateinit var virtualDisplay: VirtualDisplay
    private lateinit var imageReader: ImageReader
    private lateinit var handlerThread: HandlerThread
    private lateinit var handler: Handler
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    @Volatile private var ocrArmed = false
    private val serviceScope = CoroutineScope(Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) return START_NOT_STICKY
        startForeground(NOTIF_ID, buildNotification())

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val resultData: Intent? = intent.getParcelableExtra(EXTRA_RESULT_DATA)
        if (resultData == null) return START_NOT_STICKY

        val projectionManager =
            getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjection = projectionManager.getMediaProjection(resultCode, resultData)

        val metrics = DisplayMetrics()
        (getSystemService(Context.WINDOW_SERVICE) as WindowManager)
            .defaultDisplay.getRealMetrics(metrics)
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val density = metrics.densityDpi

        handlerThread = HandlerThread("ronincodex-capture").apply { start() }
        handler = Handler(handlerThread.looper)

        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader.setOnImageAvailableListener({ reader ->
            if (!ocrArmed) {
                reader.acquireLatestImage()?.close()
                return@setOnImageAvailableListener
            }
            val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val bitmap = imageToBitmap(image, width, height)
                processFrame(bitmap)
            } finally {
                image.close()
            }
        }, handler)

        virtualDisplay = mediaProjection.createVirtualDisplay(
            "ronincodex-capture",
            width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader.surface, null, handler
        )

        instance = this
        return START_STICKY
    }

    private fun armOcr() {
        ocrArmed = true
        handler.postDelayed({ ocrArmed = false }, OCR_WINDOW_MS)
    }

    private fun imageToBitmap(image: android.media.Image, width: Int, height: Int): Bitmap {
        val plane = image.planes[0]
        val buffer: ByteBuffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * width
        val bitmap = Bitmap.createBitmap(
            width + rowPadding / pixelStride, height, Bitmap.Config.ARGB_8888
        )
        bitmap.copyPixelsFromBuffer(buffer)
        return if (rowPadding == 0) bitmap else Bitmap.createBitmap(bitmap, 0, 0, width, height)
    }

    private fun processFrame(full: Bitmap) {
        val rect = CalibrationStore.getOcrRect(this) ?: return
        val left = rect[0].coerceIn(0, full.width - 1)
        val top = rect[1].coerceIn(0, full.height - 1)
        val right = rect[2].coerceIn(left + 1, full.width)
        val bottom = rect[3].coerceIn(top + 1, full.height)
        val cropped = Bitmap.createBitmap(full, left, top, right - left, bottom - top)

        recognizer.process(InputImage.fromBitmap(cropped, 0))
            .addOnSuccessListener { visionText ->
                val match = Regex("\\d+").find(visionText.text) ?: return@addOnSuccessListener
                val damage = match.value.toIntOrNull() ?: return@addOnSuccessListener
                ocrArmed = false
                onDamageRead(damage)
            }
    }

    private fun onDamageRead(damage: Int) {
        val weapon = CalibrationStore.getWeapon(this)
        val part = CalibrationStore.getLastBodyPart(this)
        OverlayService.instance?.showDamage(damage)
        serviceScope.launch {
            AppDatabase.get(this@CaptureService).shotDao().insert(
                ShotRecord(
                    timestampMillis = System.currentTimeMillis(),
                    weapon = weapon,
                    bodyPart = part.label,
                    damage = damage
                )
            )
        }
    }

    private fun buildNotification(): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "roninCodex capture", NotificationManager.IMPORTANCE_LOW
            )
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(channel)
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("roninCodex")
            .setContentText("Сбор статистики урона активен")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        if (this::virtualDisplay.isInitialized) virtualDisplay.release()
        if (this::imageReader.isInitialized) imageReader.close()
        if (this::mediaProjection.isInitialized) mediaProjection.stop()
        if (this::handlerThread.isInitialized) handlerThread.quitSafely()
        if (instance === this) instance = null
        super.onDestroy()
    }
}
