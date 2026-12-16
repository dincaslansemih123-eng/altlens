package com.altlens

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.Image
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import java.util.concurrent.Executor

/**
 * Ekranı yarım saniyede bir okur, altyazı alanındaki İngilizce metni bulur, Türkçeye çevirir ve oyunun üstünde gösterir.
 * Günlük süre dolunca çeviri durur ama altyazılar sıraya alınır; süre yenilenince sıradakiler çevrilir ve geçmişe yazılır.
 */
class CaptureService : Service() {

    companion object {
        const val ACTION_STOP = "com.altlens.STOP"
        const val CH_LIVE = "altlens_live"
        const val CH_EVENT = "altlens_event"
        const val TICK_MS = 600L
        const val MAX_QUEUE = 50

        @Volatile
        var active = false

        /** Ana ekranda gösterilen durum yazısı. */
        @Volatile
        var status = "Kapalı"
    }

    private val main = Handler(Looper.getMainLooper())
    private var thread: HandlerThread? = null
    private var worker: Handler? = null
    private val exec = Executor { r -> worker?.post(r) }

    private lateinit var quota: Quota
    private lateinit var overlay: Overlay

    private var projection: MediaProjection? = null
    private var vd: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var rw = 0
    private var rh = 0

    // Aşağıdaki durum alanlarına yalnızca worker iş parçacığından dokunulur.
    private var manualPaused = false
    private var quotaPaused = false
    private var lastTickAt = 0L
    private var ocrBusy = false
    private var emptyTicks = 0
    private var subtitleTopY = -1
    private var lastBottomPx = 0
    private var holdUntil = 0L
    private var pendingKey = ""
    private var stableCount = 0
    private var lastKey = ""
    private val queue = ArrayList<String>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        quota = Quota(this)
        overlay = Overlay(this)
        overlay.onPillClick = {
            worker?.post {
                manualPaused = !manualPaused
                lastTickAt = 0L
                updatePill()
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (active) return START_NOT_STICKY

        createChannels()
        val notif = liveNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(1, notif)
        }

        val code = intent?.getIntExtra("code", 0) ?: 0
        val data = intent?.getParcelableExtra<Intent>("data")
        if (data == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (!overlay.show()) {
            status = "Ekran üstü izni yok"
            stopSelf()
            return START_NOT_STICKY
        }

        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val proj = mpm.getMediaProjection(code, data)
        proj.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                if (active) stopSelf()
            }
        }, main)
        projection = proj

        active = true
        status = "Canlı"
        val t = HandlerThread("altlens-worker")
        t.start()
        thread = t
        val w = Handler(t.looper)
        worker = w
        w.post(tickRunnable)

        Engine.downloadModel { ok, msg ->
            if (!ok) {
                Log.w("Altlens", "Model indirilemedi: $msg")
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        active = false
        status = "Kapalı"
        worker?.removeCallbacksAndMessages(null)
        thread?.quitSafely()
        try {
            vd?.release()
        } catch (e: Exception) {
        }
        reader?.close()
        try {
            projection?.stop()
        } catch (e: Exception) {
        }
        overlay.hide()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    // ---------------------------------------------------------------- döngü

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!active) return
            try {
                doTick()
            } catch (e: Throwable) {
                Log.e("Altlens", "tick hatası", e)
            }
            worker?.postDelayed(this, TICK_MS)
        }
    }

    private fun doTick() {
        val now = SystemClock.elapsedRealtime()
        val dt = if (lastTickAt == 0L) 0L else minOf(now - lastTickAt, 1500L)
        lastTickAt = now

        if (!manualPaused && !quotaPaused) quota.add(dt)

        val remaining = quota.remainingMs()
        if (remaining <= 0L && !quotaPaused) {
            quotaPaused = true
            notifyUser("Süren doldu", "Çeviri duraklatıldı. Altyazılar kaydediliyor, süre yenilenince çevrilecek.")
        } else if (remaining > 0L && quotaPaused) {
            quotaPaused = false
            lastTickAt = 0L
            flushQueue()
        }
        updatePill()

        if (manualPaused) return
        captureAndRead()
    }

    private fun updatePill() {
        val text = when {
            manualPaused -> "Duraklatıldı · dokun"
            quotaPaused -> "Süre doldu · ${queue.size} satır bekliyor"
            else -> "Canlı · ${quota.remainingLabel()}"
        }
        status = when {
            manualPaused -> "Duraklatıldı"
            quotaPaused -> "Süre doldu, ${queue.size} satır bekliyor"
            else -> "Canlı"
        }
        main.post { overlay.setPill(text) }
    }

    private fun showSubtitle(text: String) {
        val w = rw
        val density = resources.displayMetrics.density
        var bottom = if (subtitleTopY > 0) {
            // Kutuyu, okunan altyazının hemen üstüne koy.
            (rh - subtitleTopY) + (14 * density).toInt()
        } else {
            rh * (100 - quota.bandTopPct) / 100 + (12 * density).toInt()
        }
        bottom = bottom.coerceIn(0, (rh * 0.85f).toInt())
        if (text.isNotEmpty()) lastBottomPx = bottom
        main.post { overlay.setSubtitle(text, w, bottom) }
    }

    // ---------------------------------------------------------------- ekran okuma

    private fun ensureDisplay() {
        val dm = getSystemService(DISPLAY_SERVICE) as DisplayManager
        val display = dm.getDisplay(Display.DEFAULT_DISPLAY)
        val m = DisplayMetrics()
        @Suppress("DEPRECATION")
        display.getRealMetrics(m)
        if (m.widthPixels == rw && m.heightPixels == rh && vd != null) return

        rw = m.widthPixels
        rh = m.heightPixels
        val newReader = ImageReader.newInstance(rw, rh, PixelFormat.RGBA_8888, 2)
        val old = reader
        reader = newReader
        val current = vd
        if (current == null) {
            vd = projection?.createVirtualDisplay(
                "altlens", rw, rh, m.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                newReader.surface, null, null
            )
        } else {
            current.resize(rw, rh, m.densityDpi)
            current.surface = newReader.surface
        }
        old?.close()
    }

    private fun captureAndRead() {
        ensureDisplay()
        val r = reader ?: return
        val img = r.acquireLatestImage() ?: return
        val bmp = try {
            bandBitmap(img)
        } finally {
            img.close()
        }
        if (bmp == null) return
        if (ocrBusy) {
            bmp.recycle()
            return
        }
        ocrBusy = true
        val topPx = rh * quota.bandTopPct / 100
        Engine.recognizer.process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener(exec) { result ->
                ocrBusy = false
                bmp.recycle()
                onOcr(result, topPx)
            }
            .addOnFailureListener(exec) {
                ocrBusy = false
                bmp.recycle()
            }
    }

    /** Ekranın yalnızca alt bandını bitmap'e çevirir (altyazılar orada olur). */
    private fun bandBitmap(img: Image): Bitmap? {
        val plane = img.planes[0]
        val buf = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val h = img.height
        val w = img.width
        val top = h * quota.bandTopPct / 100
        val rows = h - top
        if (rows <= 0 || pixelStride <= 0) return null
        val bufW = rowStride / pixelStride
        return try {
            buf.position(top * rowStride)
            val full = Bitmap.createBitmap(bufW, rows, Bitmap.Config.ARGB_8888)
            full.copyPixelsFromBuffer(buf)
            if (bufW == w) {
                full
            } else {
                val cropped = Bitmap.createBitmap(full, 0, 0, w, rows)
                full.recycle()
                cropped
            }
        } catch (e: Exception) {
            Log.w("Altlens", "bitmap hatası", e)
            null
        }
    }

    /** OCR sonucundan, kendi çeviri kutumuzun altında kalan satırları atıp yalnızca oyunun altyazısını alır. */
    private fun onOcr(result: Text, topPx: Int) {
        val pad = (4 * resources.displayMetrics.density).toInt()
        val visible = overlay.boxVisible
        val boxBottom = rh - lastBottomPx
        val boxTop = boxBottom - overlay.boxHeight
        val lines = ArrayList<Pair<Int, String>>()
        for (block in result.textBlocks) {
            for (line in block.lines) {
                val r = line.boundingBox ?: continue
                val top = topPx + r.top
                val bottom = topPx + r.bottom
                val center = (top + bottom) / 2
                if (visible && center >= boxTop - pad && center <= boxBottom + pad) continue
                lines.add(Pair(top, line.text))
            }
        }
        lines.sortBy { it.first }
        subtitleTopY = if (lines.isEmpty()) -1 else lines[0].first
        onText(clean(lines.joinToString(" ") { it.second }))
    }

    private fun clean(raw: String): String {
        val t = raw.replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
        if (t.length < 3) return ""
        val letters = t.count { it.isLetter() }
        return if (letters * 2 < t.length) "" else t
    }

    // ---------------------------------------------------------------- satır işleme

    private fun onText(text: String) {
        if (text.isEmpty()) {
            emptyTicks++
            if (emptyTicks >= 3 && SystemClock.elapsedRealtime() >= holdUntil) {
                pendingKey = ""
                stableCount = 0
                lastKey = ""
                showSubtitle("")
            }
            return
        }
        emptyTicks = 0
        val key = text.lowercase()
        if (key == pendingKey) {
            stableCount++
        } else {
            pendingKey = key
            stableCount = 1
        }
        // Aynı metni iki kez üst üste görürsek altyazı oturmuş demektir.
        if (stableCount == 2 && key != lastKey) {
            lastKey = key
            handleLine(text)
        }
    }

    private fun handleLine(text: String) {
        if (quotaPaused) {
            if (queue.isEmpty() || queue[queue.size - 1] != text) {
                if (queue.size >= MAX_QUEUE) queue.removeAt(0)
                queue.add(text)
            }
            return
        }
        Engine.translate(text, quota.online) { tr ->
            worker?.post {
                if (tr != null) {
                    History.add(this, text, tr)
                    holdUntil = SystemClock.elapsedRealtime() + 3500L + 60L * tr.length
                    showSubtitle(tr)
                }
            }
        }
    }

    /** Süre yenilenince sıradaki satırları sırayla çevirir. */
    private fun flushQueue() {
        val items = ArrayList(queue)
        queue.clear()
        if (items.isEmpty()) {
            notifyUser("Süren yenilendi", "Çeviri kaldığı yerden devam ediyor.")
            return
        }
        flushNext(items, 0)
    }

    private fun flushNext(items: List<String>, i: Int) {
        if (i >= items.size) {
            notifyUser("Süren yenilendi", "${items.size} bekleyen satır çevrildi. Uygulamada görebilirsin.")
            return
        }
        Engine.translate(items[i], quota.online) { tr ->
            worker?.post {
                if (tr != null) History.add(this, items[i], tr)
                flushNext(items, i + 1)
            }
        }
    }

    // ---------------------------------------------------------------- bildirimler

    private fun createChannels() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CH_LIVE, "Çeviri çalışıyor", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_EVENT, "Süre bildirimleri", NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    private fun openAppIntent(): PendingIntent {
        val i = Intent(this, MainActivity::class.java)
        return PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun liveNotification(): Notification {
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, CaptureService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CH_LIVE)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("Altlens çalışıyor")
            .setContentText("Oyun altyazıları Türkçeye çevriliyor")
            .setContentIntent(openAppIntent())
            .addAction(0, "Durdur", stop)
            .setOngoing(true)
            .build()
    }

    private fun notifyUser(title: String, text: String) {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val n = Notification.Builder(this, CH_EVENT)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openAppIntent())
            .setAutoCancel(true)
            .build()
        nm.notify(2, n)
    }
}
