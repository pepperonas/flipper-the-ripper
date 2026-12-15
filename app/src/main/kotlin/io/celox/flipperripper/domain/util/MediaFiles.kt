package io.celox.flipperripper.domain.util

/** What a saved file is, which decides the gallery collection it lands in and how it is opened. */
enum class MediaKind { VIDEO, AUDIO, IMAGE }

/**
 * File-type knowledge in one place: which extensions are media, what kind, which MIME type.
 *
 * The kind used to follow from the download mode (video or audio), which was true while the app only
 * saved videos and audio tracks. With images and arbitrary sites the produced file itself is the truth:
 * a "video" request for a photo post yields a `.jpg`, and a generic site may hand back a `.webm`.
 */
object MediaFiles {
    private val VIDEO = mapOf(
        "mp4" to "video/mp4",
        "m4v" to "video/mp4",
        "mov" to "video/quicktime",
        "webm" to "video/webm",
        "mkv" to "video/x-matroska",
        "3gp" to "video/3gpp",
        "ts" to "video/mp2t",
        "avi" to "video/x-msvideo",
    )
    private val AUDIO = mapOf(
        "m4a" to "audio/mp4",
        "mp3" to "audio/mpeg",
        "aac" to "audio/aac",
        "ogg" to "audio/ogg",
        "oga" to "audio/ogg",
        "opus" to "audio/opus",
        "wav" to "audio/wav",
        "flac" to "audio/flac",
    )
    private val IMAGE = mapOf(
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "png" to "image/png",
        "gif" to "image/gif",
        "webp" to "image/webp",
        "heic" to "image/heic",
        "avif" to "image/avif",
        "bmp" to "image/bmp",
    )

    fun kindOf(extension: String?): MediaKind? {
        val ext = extension?.lowercase()?.removePrefix(".") ?: return null
        return when (ext) {
            in VIDEO -> MediaKind.VIDEO
            in AUDIO -> MediaKind.AUDIO
            in IMAGE -> MediaKind.IMAGE
            else -> null
        }
    }

    fun mimeOf(extension: String?): String? {
        val ext = extension?.lowercase()?.removePrefix(".") ?: return null
        return VIDEO[ext] ?: AUDIO[ext] ?: IMAGE[ext]
    }

    /** The extension of a file name such as `clip.final.webm`, or null when it has none. */
    fun extensionOfName(name: String?): String? =
        name?.substringAfterLast('.', "")?.lowercase()?.takeIf { it.isNotBlank() && it.length <= 5 }

    /** The media extension at the end of a URL's path (`…/a.jpg?x=1` → `jpg`), or null. */
    fun extensionOfUrl(url: String): String? {
        val path = url.substringAfter("://", "").substringAfter('/', "").substringBefore('?').substringBefore('#')
        val last = path.substringAfterLast('/')
        return extensionOfName(last)?.takeIf { kindOf(it) != null }
    }

    /** True when the URL points straight at a media file, so no extractor is needed. */
    fun isDirectMediaUrl(url: String): Boolean = extensionOfUrl(url) != null

    /** An extension for a `Content-Type`, e.g. `image/jpeg; charset=…` → `jpg`. Null for non-media types. */
    fun extensionForMime(contentType: String?): String? {
        val mime = contentType?.substringBefore(';')?.trim()?.lowercase() ?: return null
        if (mime == "image/jpeg") return "jpg"
        if (mime == "audio/mp4") return "m4a"
        if (mime == "video/mp4") return "mp4"
        return (VIDEO.entries + AUDIO.entries + IMAGE.entries).firstOrNull { it.value == mime }?.key
    }
}
