package ai.venice.dlsbot

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class CaptureService : Service() {

    private var mp: MediaProjection? = null
    private var vd: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private lateinit var wm: WindowManager
    private var panel: OverlayView? = null
    private var dbgView: DebugView? = null

    private val injector by lazy { TouchInjector(this) }
    @Volatile private var vision: Vision? = null
    private val fsm by lazy { Fsm(injector) }
    private val worker = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean(false)
    private val loop = Handler(Looper.getMainLooper())

    @Volatile private var running = false
    @Volatile private var frames = 0L
    private var lastOcr = 0L
    private var scoreText = "0-0"
    private var timerText = "00:00"

    override fun onBind(i: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { shutdown(); return START_NOT_STICKY }
        if (running) return START_STICKY
        running = true

        if (!showOverlays()) {
            toast("Thiếu quyền overlay — bấm nút 1 trong app")
            running = false; stopSelf(); return START_NOT_STICKY
        }
        say("đang khởi động…")

        runCatching { startForegroundTyped() }
            .onFailure { say("startForeground lỗi: ${it.javaClass.simpleName}") }

        worker.execute {
            val r = injector.start()
            say(if (r == "OK") "injector OK" else "injector: $r")
        }

        val code = intent?.getIntExtra(EXTRA_CODE, 0) ?: 0
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>(EXTRA_DATA)
        if (data == null) { say("thiếu dữ liệu projection"); return START_NOT_STICKY }

        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val proj = try { mpm.getMediaProjection(code, data) } catch (e: Exception) {
            say("projection lỗi: ${e.message}"); null
        }
        if (proj == null) { say("KHÔNG có quyền quay màn hình"); return START_NOT_STICKY }
        mp = proj
        proj.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { if (running) shutdown() }
        }, loop)

        return try {
            reader = ImageReader.newInstance(Config.W, Config.H, PixelFormat.RGBA_8888, 2)
            vd = proj.createVirtualDisplay("dlsbot", Config.W, Config.H, 160,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader!!.surface, null, loop)
            reader!!.setOnImageAvailableListener({ r -> onFrame(r) }, loop)
            say("capture OK — chờ frame…")
            loop.postDelayed({ if (frames == 0L) say("KHÔNG nhận được frame") }, 2500)
            START_STICKY
        } catch (e: Exception) {
            say("virtualDisplay lỗi: ${e.message}"); START_NOT_STICKY
        }
    }

    private fun onFrame(r: ImageReader) {
        val img = try { r.acquireLatestImage() } catch (e: Exception) { null } ?: return
        try {
            if (!busy.compareAndSet(false, true)) return
            frames++
            val bmp = img.toBitmap()
            worker.execute {
                try {
                    val v = vision ?: runCatching { Vision() }.getOrNull()?.also { vision = it }
                    if (v == null) { say("OpenCV chưa nạp được"); return@execute }
                    val f = v.process(bmp)
                    fsm.tick(f)
                    maybeOcr(bmp)
                    say("F${frames % 1000} ${if (injector.ready) "INJ" else "NO-INJ"}\n" +
                        "$scoreText $timerText\n${fsm.debug}")
                    if (Flags.debugDraw) loop.post { dbgView?.update(f) }
                    if (Flags.wantSnapshot) { Flags.wantSnapshot = false; snapshot(bmp, f) }
                } catch (e: Exception) { Log.e(TAG, "pipe", e) }
                finally { busy.set(false) }
            }
        } finally { img.close() }
    }

    private fun snapshot(src: Bitmap, f: Frame) {
        runCatching {
            val dir = File(getExternalFilesDir(null), "snap").apply { mkdirs() }
            val out = File(dir, "snap_${System.currentTimeMillis()}.png")
            val c = android.graphics.Canvas(src)
            val p = android.graphics.Paint().apply {
                style = android.graphics.Paint.Style.STROKE; strokeWidth = 3f
            }
            f.ball?.let { p.color = android.graphics.Color.YELLOW; c.drawCircle(it.x, it.y, 14f, p) }
            p.color = android.graphics.Color.CYAN
            f.mates.forEach { c.drawCircle(it.x, it.y, 20f, p) }
            p.color = android.graphics.Color.RED
            f.opps.forEach { c.drawCircle(it.x, it.y, 20f, p) }
            out.outputStream().use { src.compress(Bitmap.CompressFormat.PNG, 95, it) }
            say("snap: ${out.name}")
        }.onFailure { Log.e(TAG, "snap", it) }
    }

    private fun android.media.Image.toBitmap(): Bitmap {
        val plane = planes[0]
        val rowPx = plane.rowStride / plane.pixelStride
        val bmp = Bitmap.createBitmap(rowPx, height, Bitmap.Config.ARGB_8888)
        bmp.copyPixelsFromBuffer(plane.buffer)
        return if (rowPx == width) bmp else Bitmap.createBitmap(bmp, 0, 0, width, height)
    }

    private fun maybeOcr(bmp: Bitmap) {
        val now = System.currentTimeMillis()
        if (now - lastOcr < Config.OCR_MS) return
        lastOcr = now
        runCatching {
            val crop = Bitmap.createBitmap(bmp, Config.SCORE_L, Config.SCORE_T, Config.SCORE_W + 190, Config.SCORE_H)
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                .process(InputImage.fromBitmap(crop, 0))
                .addOnSuccessListener { t ->
                    val raw = t.text.replace("\n", " ")
                    Regex("""(\d)\s*[-–]\s*(\d)""").find(raw)?.let { scoreText = "${it.groupValues[1]}-${it.groupValues[2]}" }
                    Regex("""(\d{1,2}):(\d{2})""").find(raw)?.let { timerText = "${it.groupValues[1].padStart(2, '0')}:${it.groupValues[2]}" }
                }
        }
    }

    private fun say(t: String) = loop.post { panel?.set(t) }

    private fun showOverlays(): Boolean {
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val base = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

        val d = DebugView(this)
        val dlp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, base, PixelFormat.TRANSLUCENT
        )
        if (!runCatching { wm.addView(d, dlp) }.isSuccess) return false
        dbgView = d

        val v = OverlayView(this).apply { set("khởi động…") }
        val lp = WindowManager.LayoutParams(380, 150,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, base, PixelFormat.TRANSLUCENT)
            .apply { gravity = Gravity.TOP or Gravity.START; x = 8; y = 150 }
        return runCatching { wm.addView(v, lp) }.also { if (it.isSuccess) panel = v }.isSuccess
    }

    private fun startForegroundTyped() {
        val ch = NotificationChannel(CH, "DLS Bot", NotificationManager.IMPORTANCE_LOW)
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(ch)
        val n = NotificationCompat.Builder(this, CH)
            .setContentTitle("DLS Bot").setSmallIcon(android.R.drawable.ic_menu_camera).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(NID, n)
    }

    private fun toast(s: String) = loop.post {
        android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_LONG).show()
    }

    private fun shutdown() {
        if (!running) return
        running = false
        fsm.reset(); injector.stop()
        panel?.let { runCatching { wm.removeView(it) } }; panel = null
        dbgView?.let { runCatching { wm.removeView(it) } }; dbgView = null
        runCatching { vd?.release() }; vd = null
        runCatching { reader?.close() }; reader = null
        runCatching { mp?.stop() }; mp = null
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }

    override fun onDestroy() { shutdown(); super.onDestroy() }

    companion object {
        private const val TAG = "CaptureService"
        private const val CH = "dlsbot"; private const val NID = 42
        const val ACTION_STOP = "ai.venice.dlsbot.STOP"
        const val EXTRA_CODE = "code"; const val EXTRA_DATA = "data"
    }
}