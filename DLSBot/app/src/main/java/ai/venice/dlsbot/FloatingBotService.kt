package ai.venice.dlsbot

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.ImageView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlin.math.abs

/**
 * Trạng thái + điều khiển bot cho nút nổi.
 * - Đang chạy  -> gửi ACTION_STOP tới CaptureService
 * - Đang tắt   -> mở MainActivity và tự chạy startBot() (cần Activity để hiện hộp thoại quay màn hình)
 */
object BotController {
    @Volatile var isRunning = false
        private set
    var onChange: (() -> Unit)? = null

    fun setRunning(v: Boolean) {
        isRunning = v
        onChange?.invoke()   // gọi từ main thread
    }

    fun toggle(ctx: Context) {
        if (isRunning) {
            ctx.startService(Intent(ctx, CaptureService::class.java).setAction(CaptureService.ACTION_STOP))
            setRunning(false)
        } else {
            ctx.startActivity(
                Intent(ctx, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(MainActivity.EXTRA_AUTO_START, true)
            )
        }
    }
}

class FloatingBotService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var iconView: ImageView
    private lateinit var params: WindowManager.LayoutParams

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createFloatingIcon()
        BotController.onChange = { refreshIcon() }
    }

    private fun createFloatingIcon() {
        val size = (56 * resources.displayMetrics.density).toInt()

        iconView = ImageView(this).apply {
            setPadding(size / 5, size / 5, size / 5, size / 5)
            setColorFilter(Color.WHITE)
            elevation = 12f
        }
        refreshIcon()

        params = WindowManager.LayoutParams(
            size, size,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 20
            y = 300
        }

        iconView.setOnTouchListener(DragClickListener())
        windowManager.addView(iconView, params)
    }

    /** Đổi màu + icon theo trạng thái: xanh = đang chạy, đỏ = đã tắt */
    private fun refreshIcon() {
        val on = BotController.isRunning
        iconView.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (on) Color.parseColor("#2E7D32") else Color.parseColor("#C62828"))
        }
        // TODO: thay bằng icon riêng của bạn (R.drawable.ic_bot_on / ic_bot_off)
        iconView.setImageResource(
            if (on) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        )
    }

    /** Kéo để di chuyển, chạm nhẹ để bật/tắt bot */
    private inner class DragClickListener : android.view.View.OnTouchListener {
        private var startX = 0
        private var startY = 0
        private var touchX = 0f
        private var touchY = 0f
        private var moved = false
        private val slop = 10 * resources.displayMetrics.density

        override fun onTouch(v: android.view.View, e: MotionEvent): Boolean {
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x; startY = params.y
                    touchX = e.rawX; touchY = e.rawY
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - touchX
                    val dy = e.rawY - touchY
                    if (abs(dx) > slop || abs(dy) > slop) moved = true
                    if (moved) {
                        params.x = startX + dx.toInt()
                        params.y = startY + dy.toInt()
                        windowManager.updateViewLayout(iconView, params)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        BotController.toggle(this@FloatingBotService)
                        v.performClick()
                    }
                }
            }
            return true
        }
    }

    private fun startAsForeground() {
        val channelId = "floating_bot"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(channelId, "Floating Bot", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("TestBot")
            .setContentText("Biểu tượng nổi đang hiển thị")
            .setSmallIcon(android.R.drawable.ic_dialog_info) // TODO: icon của bạn
            .setOngoing(true)
            .build()

        ServiceCompat.startForeground(
            this, 1, notification,
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )
    }

    override fun onDestroy() {
        super.onDestroy()
        BotController.onChange = null
        if (::iconView.isInitialized) windowManager.removeView(iconView)
    }
}