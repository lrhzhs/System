package dev.cascade.launcher

import android.content.Context
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Keeps the last few crashes in a private file, so they can be looked into. Nothing is sent
 * anywhere (the app can't): the user shares the text if they want to.
 */
class CrashLog(private val file: File) {
    constructor(context: Context) : this(File(context.noBackupFilesDir, "crashes.txt"))

    fun install(version: String) {
        val next = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { add(error, thread.name, version, System.currentTimeMillis()) }
            next?.uncaughtException(thread, error) // Android still ends the app as usual
        }
    }

    fun add(error: Throwable, thread: String, version: String, at: Long) {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date(at))
        val entry = buildString {
            appendLine("$MARK$time")
            appendLine("Cascade $version · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} · $thread")
            append(error.stackTraceToString().take(MAX_ENTRY))
        }
        file.writeText((listOf(entry) + entries()).take(KEEP).joinToString("\n\n"))
    }

    /** Newest first. */
    fun entries(): List<String> = runCatching {
        if (!file.exists()) emptyList()
        else file.readText().split(Regex("(?m)^(?=${Regex.escape(MARK)})")).map { it.trim() }.filter { it.isNotEmpty() }
    }.getOrDefault(emptyList())

    fun lastTime(): String? = entries().firstOrNull()?.lineSequence()?.first()?.removePrefix(MARK)

    fun clear() { file.delete() }

    private companion object {
        const val MARK = "=== "
        const val KEEP = 3
        const val MAX_ENTRY = 12_000
    }
}
