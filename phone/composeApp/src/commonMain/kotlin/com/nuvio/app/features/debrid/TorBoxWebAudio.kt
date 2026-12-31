package com.nuvio.app.features.debrid

import io.ktor.http.decodeURLPart
import io.ktor.util.hex
import io.ktor.util.sha1
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

internal typealias TorboxResponse<T> = DebridApiResponse<TorboxEnvelopeDto<T>>

// WebDL returns a webdownload_id for the job. Download links also require the file id, which can be 0.
@Serializable
internal class WebAudioAdd(
    @SerialName("webdownload_id") val id: Long? = null,
    val details: WebAudioJob? = null,
)

@Serializable
internal class WebAudioJob(
    val id: Long? = null,
    val name: String? = null,
    @SerialName("original_url") val original: String? = null,
    @SerialName("download_state") val state: String? = null,
    @SerialName("download_finished") val finished: Boolean? = null,
    @SerialName("download_present") val present: Boolean? = null,
    val airlocked: Boolean? = null,
    val files: List<WebAudioFile>? = null,
) {
    val failed: Boolean
        get() = airlocked == true || state.orEmpty().let {
            it.startsWith("failed", ignoreCase = true) ||
                it.lowercase() in setOf("error", "missing", "reported missing", "expired", "cancelled")
        }

    val ready: Boolean
        get() = !failed && finished != false && present != false &&
            (finished == true || state.equals("completed", true) || state.equals("cached", true))
}

@Serializable
internal class WebAudioFile(
    val id: Long? = null,
    val name: String? = null,
    @SerialName("short_name") val shortName: String? = null,
    val infected: Boolean? = null,
    val zipped: Boolean? = null,
)

/**
 * The discovery catalog checks the recording's rights. Recheck the transport boundary here:
 * the direct, non-redirecting WebDL link must name the same path on an Archive file server.
 * Never submit credentials, arbitrary add-on links, or playlist URLs.
 */
internal class ArchiveAudioPath private constructor(val path: String) {
    private val filename = path.substringAfterLast('/')

    // TorBox can omit original_url while still downloading. Preserve identity even after a
    // restart or a change of Archive mirror, including albums that both have a "01.flac".
    val label: String by lazy {
        val stem = filename.substringBeforeLast('.').filter { it.isLetterOrDigit() || it in " -_" }
            .trim().take(48).ifBlank { "Track" }
        val suffix = hex(sha1(path.encodeToByteArray())).take(24)
        "$stem - NM$suffix.${filename.substringAfterLast('.')}"
    }

    fun matches(original: String): Boolean = fromAny(original)?.path == path

    fun fileId(job: WebAudioJob): Long? {
        val file = job.files?.singleOrNull() ?: return null
        if (file.infected == true || file.zipped == true) return null
        val name = file.shortName?.takeIf { it.isNotBlank() } ?: file.name?.substringAfterLast('/') ?: return null
        if (name != filename && name != label) return null
        return file.id?.takeIf { it >= 0 }
    }

    companion object {
        private const val Root = "https://archive.org/download/"
        private val Mirror = Regex("""^https://(?:ia|dn)[0-9]+(?:\.[a-z]{2})?\.archive\.org/[0-9]{1,3}/items/""")
        private val Id = Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,99}")
        private val Formats = setOf("flac", "mp3", "ogg", "wav", "oga", "m4a")

        fun of(url: String, direct: String?): ArchiveAudioPath? {
            if (!url.startsWith(Root)) return null
            val file = fromAny(url) ?: return null
            if (direct != null && (!Mirror.containsMatchIn(direct) || !file.matches(direct))) return null
            return file
        }

        fun fromAny(url: String): ArchiveAudioPath? {
            if (url.length > 4096 || url.any { it <= ' ' || it in "?#\\" }) return null
            val path = when {
                url.startsWith(Root) -> url.removePrefix(Root)
                else -> url.substring(Mirror.find(url)?.value?.length ?: return null)
            }
            if (!Id.matches(path.substringBefore('/')) || '/' !in path) return null
            val parts = path.split('/').map { raw ->
                val part = runCatching { raw.decodeURLPart() }.getOrNull() ?: return null
                if (part.isBlank() || part == "." || part == ".." ||
                    part.any { it.isISOControl() || it in "/\\?#%" }
                ) return null
                part
            }
            if (parts.last().substringAfterLast('.', "").lowercase() !in Formats) return null
            return ArchiveAudioPath(parts.joinToString("/"))
        }
    }
}
