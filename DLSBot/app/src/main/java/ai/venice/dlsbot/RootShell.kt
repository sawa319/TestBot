package ai.venice.dlsbot

import java.util.concurrent.TimeUnit

object RootShell {
    fun exec(cmd: String, timeoutMs: Long = 6000): String? = try {
        val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
        val sb = StringBuilder()
        val t = Thread { runCatching { p.inputStream.bufferedReader().forEachLine { sb.appendLine(it) } } }
        t.start()
        if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) { p.destroyForcibly(); null }
        else { t.join(400); sb.toString() }
    } catch (e: Exception) { null }

    fun hasRoot(): Boolean = exec("id", 8000)?.contains("uid=0") == true
}