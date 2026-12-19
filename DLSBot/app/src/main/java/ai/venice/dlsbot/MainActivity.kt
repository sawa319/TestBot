package ai.venice.dlsbot

import android.Manifest
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat

class MainActivity : AppCompatActivity() {

    private val REQ_CAP = 1001
    private lateinit var status: TextView
    private val injector by lazy { TouchInjector(this) }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 30, 48, 30) }
        status = TextView(this).apply { textSize = 14f; text = "sẵn sàng" }
        val title = TextView(this).apply { textSize = 17f; text = "DLS Bot — 960x540 / dpi 160" }

        fun btn(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() } }

        val bOverlay = btn("1. CẤP QUYỀN OVERLAY") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        val bRoot = btn("2. KIỂM TRA ROOT") { checkRoot() }
        val bTest = btn("3. TEST CHẠM") { testTouch() }
        val bStart = btn("4. BẮT ĐẦU BOT") { startBot() }
        val bStop = btn("DỪNG") {
            startService(Intent(this, CaptureService::class.java).setAction(CaptureService.ACTION_STOP))
            BotController.setRunning(false)
            status.text = "đã dừng"
        }
        val bDebug = btn("DEBUG VẼ BLOB") {
            Flags.debugDraw = !Flags.debugDraw
            status.text = if (Flags.debugDraw) "debug: BẬT" else "debug: TẮT"
        }
        val bSnap = btn("CHỤP SNAPSHOT") { Flags.wantSnapshot = true; status.text = "đã yêu cầu snapshot" }
        listOf(title, bOverlay, bRoot, bTest, bStart, bStop, bDebug, bSnap, status).forEach { root.addView(it) }
        setContentView(root)

        if (Build.VERSION.SDK_INT >= 33)
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
        checkRoot()
        handleAutoStart(intent)
    }

    override fun onResume() {
        super.onResume()
        // Có quyền overlay thì hiện biểu tượng nổi (gọi nhiều lần vẫn an toàn)
        if (Settings.canDrawOverlays(this)) {
            startForegroundService(Intent(this, FloatingBotService::class.java))
        }
    }

    // Khi nút nổi mở lại Activity đang có sẵn
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAutoStart(intent)
    }

    private fun handleAutoStart(i: Intent?) {
        if (i?.getBooleanExtra(EXTRA_AUTO_START, false) == true) {
            i.removeExtra(EXTRA_AUTO_START)
            startBot()
        }
    }

    private fun checkRoot() {
        status.text = "đang kiểm tra root…"
        Thread {
            val ok = RootShell.hasRoot()
            runOnUiThread { status.text = if (ok) "root: OK" else "root: CHƯA CẤP — bấm Allow ở hộp thoại superuser" }
        }.start()
    }

    private fun testTouch() {
        status.text = "đang test injector…"
        Thread {
            val r = injector.start()
            val msg = if (r == "OK") injector.selfTest() else r
            runOnUiThread { status.text = msg }
        }.start()
    }

    private fun startBot() {
        if (!Settings.canDrawOverlays(this)) { status.text = "thiếu quyền overlay"; return }
        status.text = "đang mở game…"
        Thread {
            val root = RootShell.hasRoot()
            runOnUiThread {
                if (!root) { status.text = "thiếu root"; return@runOnUiThread }
                val li = packageManager.getLaunchIntentForPackage(GAME)
                if (li != null) { li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(li) }
                else RootShell.exec("monkey -p $GAME -c android.intent.category.LAUNCHER 1")
                status.text = "chờ game lên… chấp nhận hộp thoại quay màn hình"
                status.postDelayed({ requestCapture() }, 2500)
            }
        }.start()
    }

    private fun requestCapture() {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ_CAP)
    }

    @Deprecated("deprecated in API 34")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req != REQ_CAP) return
        if (res == RESULT_OK && data != null) {
            startForegroundService(Intent(this, CaptureService::class.java)
                .putExtra(CaptureService.EXTRA_CODE, res)
                .putExtra(CaptureService.EXTRA_DATA, data))
            BotController.setRunning(true)
            status.text = "đã start service"
        } else status.text = "bạn đã huỷ quyền quay màn hình"
    }

    companion object {
        const val GAME = "com.firsttouchgames.dls7"
        const val EXTRA_AUTO_START = "auto_start"
    }
}