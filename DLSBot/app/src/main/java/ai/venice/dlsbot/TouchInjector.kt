package ai.venice.dlsbot

import android.content.Context
import android.util.Log
import java.io.BufferedReader
import java.io.File
import java.io.OutputStreamWriter
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class TouchInjector(private val ctx: Context) {

    private var proc: Process? = null
    private var out: OutputStreamWriter? = null
    private val lock = Any()
    private var stickHeld = false
    @Volatile var ready = false; private set

	fun start(): String {
		if (ready) return "OK"
		val local = File(ctx.applicationInfo.nativeLibraryDir, "libmtinject.so")
		if (!local.exists()) return "THIẾU libmtinject.so (ABI ${android.os.Build.SUPPORTED_ABIS.firstOrNull()})"
		val remote = "/data/local/tmp/mtinject"

		val setup = RootShell.exec("cp '${local.absolutePath}' $remote && chmod 755 $remote && ls -l $remote", 12000)
			?: return "su KHÔNG phản hồi — chưa cấp quyền root cho app"
		if (!setup.contains("mtinject")) return "copy thất bại: ${setup.take(140).trim()}"

		val p = try {
			ProcessBuilder("su", "-c", "exec $remote ${Config.W} ${Config.H}")
				.redirectErrorStream(true).start()
		} catch (e: Exception) { return "spawn lỗi: ${e.message}" }

		proc = p
		out = OutputStreamWriter(p.outputStream)
		val first = readLine(p.inputStream.bufferedReader(), 9000)
		ready = first?.startsWith("ready") == true
		return if (ready) "OK" else "injector không ready: ${first ?: "timeout"}"
	}

    fun selfTest(): String {
        if (!ready) return "injector chưa chạy"
        val n = RootShell.exec("grep -c venice-touch /proc/bus/input/devices", 4000)?.trim()?.toIntOrNull() ?: 0
        tap(480f, 270f)
        return if (n > 0) "OK: uinput venice-touch" else "uinput KHÔNG tạo được"
    }

    private fun readLine(br: BufferedReader, ms: Long): String? {
        val ex = Executors.newSingleThreadExecutor()
        val f = ex.submit<String?> { br.readLine() }
        return try { f.get(ms, TimeUnit.MILLISECONDS) } catch (e: Exception) { null } finally { ex.shutdownNow() }
    }

    private fun send(s: String) {
        val o = out ?: return
        synchronized(lock) { runCatching { o.write(s); o.write("\n"); o.flush() }.onFailure { ready = false } }
    }

    fun down(x: Float, y: Float) = send("d ${x.toInt()} ${y.toInt()}")
    fun move(x: Float, y: Float) = send("m ${x.toInt()} ${y.toInt()}")
    fun up() { if (stickHeld) { send("u"); stickHeld = false } else send("u") }
    fun releaseStick() = up()
    fun tap(x: Float, y: Float) = send("t ${x.toInt()} ${y.toInt()}")
    fun tapA() = tap(Config.BTN_A_X.toFloat(), Config.BTN_A_Y.toFloat())
    fun tapB() = tap(Config.BTN_B_X.toFloat(), Config.BTN_B_Y.toFloat())
    fun tapC() = tap(Config.BTN_C_X.toFloat(), Config.BTN_C_Y.toFloat())

    fun stick(dir: Vec) {
        val n = dir.norm()
        if (n.len < 0.01f) { up(); return }
        val x = Config.STICK_X + n.x * Config.STICK_R
        val y = Config.STICK_Y + n.y * Config.STICK_R
        if (stickHeld) move(x, y)
        else { down(Config.STICK_X.toFloat(), Config.STICK_Y.toFloat()); move(x, y); stickHeld = true }
    }

    fun stop() { runCatching { send("q"); out?.close(); proc?.destroy() }; out = null; proc = null; ready = false; stickHeld = false }

    companion object { private const val TAG = "TouchInjector" }
}