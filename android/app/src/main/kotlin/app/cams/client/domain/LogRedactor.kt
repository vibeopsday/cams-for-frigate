package app.cams.client.domain

/**
 * Takes out of an error's message whatever tells who or where the user is. Known words (the server's name, the user, the
 * cameras) are replaced by a tag, only in messages: in the log's own fixed text a replaced word would give itself away; addresses and tokens are found by their form.
 */
class LogRedactor {
    private val hidden = LinkedHashMap<String, String>()

    /** From now on [word] is written as [tag]. */
    @Synchronized fun hide(word: String, tag: String) {
        if (word.isNotBlank()) hidden.putIfAbsent(word, "<$tag>")
    }

    /** Cameras get a number, so a log still tells one from another. */
    @Synchronized fun hideCameras(names: List<String>) {
        for (name in names) if (name !in hidden) hide(name, "camera ${hidden.values.count { it.startsWith("<camera ") } + 1}")
    }

    @Synchronized fun clean(text: String): String {
        var out = text
        for ((form, tag) in FORMS) out = form.replace(out, tag)
        // Longest first, so "front door" is not left as "<camera 1> door".
        for ((word, tag) in hidden.entries.sortedByDescending { it.key.length }) {
            out = Regex("(?<![\\p{L}\\p{N}_])${Regex.escape(word)}(?![\\p{L}\\p{N}_])", RegexOption.IGNORE_CASE)
                .replace(out, Regex.escapeReplacement(tag))
        }
        return out
    }

    private companion object {
        val FORMS = listOf(
            Regex("""\b[a-zA-Z][a-zA-Z0-9+.-]*://[^\s"]+""") to "<url>",
            Regex("""(?i)\b(lookup |dial tcp |dial udp )[^\s"]+""") to "$1<server>",
            Regex("""eyJ[\w-]+\.[\w-]+(\.[\w-]+)?""") to "<token>",
            Regex("""(?i)(host ")[^"]*"""") to "$1<server>\"",
            Regex("""(?i)(connect to )[^\s]+""") to "$1<server>",
            Regex("""(?i)(hostname )\S+""") to "$1<server>",
            // Before IPv4: an IPv6 address may end in one. Certificate fingerprints have the same form.
            Regex("""(?<![\w:])(?:[0-9a-fA-F]{0,4}:){2,}[0-9a-fA-F]{0,4}(?:\.\d+){0,3}(?![\w:])""") to "<ip>",
            Regex("""\b\d{1,3}(?:\.\d{1,3}){3}\b(?::\d+)?""") to "<ip>",
        )
    }
}

/** The path of a request with only the words of Frigate's API kept; camera names, ids and times become "*". */
fun logPath(path: String): String =
    path.split('/').filter { it.isNotEmpty() }.joinToString("/", "/") { if (it in API_WORDS) it else "*" }

private val API_WORDS = setOf(
    "api", "login", "config", "version", "stats", "go2rtc", "streams", "review", "reviews", "viewed", "summary", "preview",
    "events", "thumbnail.jpg", "latest.jpg", "recordings", "snapshot.jpg", "vod", "start", "end", "index.m3u8", "live", "mse", "ws",
)

/**
 * Keeps a line that comes again and again (a camera that is off, asked every few seconds) from filling the log: within
 * [windowMs] it is only counted, and the count is written the next time the line is let through.
 */
class RepeatFilter(private val windowMs: Long) {
    private class Seen(var at: Long, var skipped: Int = 0)
    private val seen = HashMap<String, Seen>()

    /** The line to write at [now] (milliseconds), or null for none. */
    fun pass(line: String, now: Long): String? {
        val last = seen[line]
        if (last != null && now - last.at < windowMs) {
            last.skipped++
            return null
        }
        if (seen.size >= MAX_SEEN) seen.values.removeAll { now - it.at >= windowMs }
        val skipped = last?.skipped ?: 0
        seen[line] = Seen(now)
        return if (skipped > 0) "$line (and $skipped more like it)" else line
    }

    private companion object {
        const val MAX_SEEN = 200
    }
}

/** An error whose message is text sent by the server: for the screen, never for the log. */
interface ServerText

/** An error and its causes in one line: classes and messages, without the stack. Messages go through [clean]. */
fun describeError(error: Throwable, clean: (String) -> String): String =
    causes(error).joinToString(" < ") { e -> e.javaClass.simpleName + (loggable(e)?.lineSequence()?.first()?.let { ": " + clean(it).take(200) } ?: "") }

/** A crash with its stack. Messages go through [clean]; the frames hold only names from the code. */
fun describeCrash(error: Throwable, clean: (String) -> String): String =
    causes(error).joinToString("\ncaused by ") { e ->
        val head = e.javaClass.name + (loggable(e)?.let { ": " + clean(it).take(500) } ?: "")
        (listOf(head) + e.stackTrace.take(40).map { "    at $it" }).joinToString("\n")
    }

private fun loggable(e: Throwable): String? = e.message.takeIf { e !is ServerText }

private fun causes(error: Throwable) = generateSequence(error) { it.cause }.take(5)
