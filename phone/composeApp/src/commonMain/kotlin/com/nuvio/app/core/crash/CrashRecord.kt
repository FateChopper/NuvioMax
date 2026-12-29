package com.nuvio.app.core.crash

/** What went wrong lately. It stays on the device until the user shares it. */
internal interface CrashRecord {
    val isEmpty: Boolean
    fun share()

    /** Only the last error. */
    fun latest(): String
}

/** Null where the app keeps none. */
internal var crashRecord: CrashRecord? = null

/** An error and what led to it, as far as it says nothing about the user: where in the app it was, and a [safeMessage]. */
internal fun describeCrash(error: Throwable, framesPerCause: Int = 40): String =
    generateSequence(error) { it.cause }.take(6).joinToString("\ncaused by ") { cause ->
        val frames = cause.stackTraceToString().lineSequence().map(String::trim).filter { it.startsWith("at ") }.take(framesPerCause)
        // A kind of error is named by its class; the message comes after it.
        val name = cause.toString().substringBefore(':')
        listOf("$name: ${safeMessage(cause.message)}").plus(frames.map { "  $it" }).joinToString("\n")
    }

/** The message without what is quoted in it, addresses, names of servers, file paths and anything as long as a key. */
internal fun safeMessage(message: String?): String = message.orEmpty().lineSequence().firstOrNull().orEmpty()
    .replace(Quoted, "\"…\"")
    .replace(AddressOrPath, "…")
    .replace(HostSaid, "$1 …")
    .replace(HostWithPort, "…")
    .replace(DottedWord) { if (it.value.isNumber() || it.value.isClassName()) it.value else "…" }
    .replace(LongWord, "…")
    .take(200)

private val Quoted = Regex("\"[^\"]*\"?|'[^']*'")
private val AddressOrPath = Regex("\\S*[/@]\\S*")
private val HostSaid = Regex("(?i)\\b(hostname|host|communication to|connect to|connection to|connected to) [^\\s:,;]+")
private val HostWithPort = Regex("[^\\s:,;()\\[\\]]+:[0-9]{2,5}\\b|\\[?[0-9A-Fa-f]*(:[0-9A-Fa-f]*){2,}]?")

/** A server's name or number looks like this, and so do the names of classes. */
private val DottedWord = Regex("[^\\s.:,;()\\[\\]]+(\\.[^\\s.:,;()\\[\\]]+)+")
private val ClassHomes = listOf("java.", "javax.", "kotlin.", "kotlinx.", "android.", "androidx.", "com.nuvio.", "okhttp3.", "io.ktor.")

/** A decimal or a version, which has at most two dots; an address has three. */
private fun String.isNumber() = count { it == '.' } < 3 && all { it.isDigit() || it == '.' }

private fun String.isClassName() = ClassHomes.any(::startsWith) && substringAfterLast('.').let { it.first().isUpperCase() && it.any(Char::isLowerCase) }

private val LongWord = Regex("[A-Za-z0-9_\\-=+.]*(?=[A-Za-z0-9_\\-=+.]*[0-9])[A-Za-z0-9_\\-=+.]{16,}")
