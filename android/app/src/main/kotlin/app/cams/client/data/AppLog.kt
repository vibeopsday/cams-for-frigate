package app.cams.client.data

import app.cams.client.domain.LogRedactor
import app.cams.client.domain.RepeatFilter
import app.cams.client.domain.describeCrash
import app.cams.client.domain.describeError
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors

/** The log's two files in [dir]: when the current one is full it becomes the old one, so the size stays bounded. */
class LogFiles(private val dir: File, private val maxBytes: Long) {
    private val current = File(dir, "log.txt")
    private val old = File(dir, "log-old.txt")

    @Synchronized fun append(text: String) {
        try {
            if (current.length() >= maxBytes) {
                old.delete()
                current.renameTo(old)
            }
            current.appendText(text + "\n")
        } catch (_: IOException) {
            // A full disk must not break the app.
        }
    }

    @Synchronized fun read(): String = try {
        listOf(old, current).filter { it.exists() }.joinToString("") { it.readText() }
    } catch (_: IOException) {
        ""
    }

    @Synchronized fun clear() {
        old.delete()
        current.delete()
    }
}

/**
 * What went wrong lately, for a bug report. It stays in the app's private storage; only the user can take it out, from
 * the log screen. What comes from errors goes through [LogRedactor]. Does nothing until [init] (so, nothing in unit tests).
 */
object AppLog {
    private const val MAX_FILE_BYTES = 48L * 1024
    private const val REPEAT_WINDOW_MS = 60_000L
    private val TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    private val redactor = LogRedactor()
    private val repeats = RepeatFilter(REPEAT_WINDOW_MS)
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "log").apply { isDaemon = true } }
    @Volatile private var files: LogFiles? = null

    /** Also records a crash before the system closes the app. */
    fun init(dir: File) {
        files = LogFiles(dir, MAX_FILE_BYTES)
        val system = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                files?.append("${stamp(System.currentTimeMillis())} CRASH in ${thread.name.substringBefore(' ')}: ${describeCrash(error, redactor::clean)}")
            } catch (_: Throwable) {
                // The crash itself matters more than its log.
            }
            system?.uncaughtException(thread, error)
        }
    }

    /** [line] is the app's own text, with nothing of the user's in it; what is not known beforehand goes in [error]. */
    fun add(line: String, error: Throwable? = null) {
        val target = files ?: return
        val now = System.currentTimeMillis()
        writer.execute {
            val text = if (error == null) line else "$line: ${describeError(error, redactor::clean)}"
            repeats.pass(text, now)?.let { target.append("${stamp(now)} $it") }
        }
    }

    fun hide(word: String, tag: String) = redactor.hide(word, tag)
    fun hideCameras(names: List<String>) = redactor.hideCameras(names)

    /** Blocking. The whole log, oldest first. */
    fun read(): String {
        writer.submit(Runnable { }).get()
        return files?.read().orEmpty()
    }

    /** Blocking. */
    fun clear() {
        writer.submit(Runnable { files?.clear() }).get()
    }

    private fun stamp(millis: Long) = TIME.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))
}
