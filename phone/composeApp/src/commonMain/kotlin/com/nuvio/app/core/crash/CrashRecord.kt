package com.nuvio.app.core.crash

/** What went wrong lately. It stays on the device until the user shares it. */
internal interface CrashRecord {
    val isEmpty: Boolean
    fun share()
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

/** The message without what is quoted in it, addresses, file paths and anything as long as a key. */
internal fun safeMessage(message: String?): String = message.orEmpty().lineSequence().firstOrNull().orEmpty()
    .replace(Quoted, "\"…\"")
    .replace(AddressOrPath, "…")
    .replace(LongWord, "…")
    .take(200)

private val Quoted = Regex("\"[^\"]*\"?|'[^']*'")
private val AddressOrPath = Regex("\\S*[/@]\\S*")
private val LongWord = Regex("[A-Za-z0-9_\\-=+.]*(?=[A-Za-z0-9_\\-=+.]*[0-9])[A-Za-z0-9_\\-=+.]{16,}")
