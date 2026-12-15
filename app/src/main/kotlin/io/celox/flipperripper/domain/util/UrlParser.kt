package io.celox.flipperripper.domain.util

import io.celox.flipperripper.domain.model.Platform

/** A URL extracted from free text together with the platform it belongs to. */
data class ParsedUrl(val url: String, val platform: Platform)

/**
 * Pure URL extraction/normalisation, shared by share-intent handling and clipboard detection.
 *
 * Share sheets frequently deliver a blob like "Check this out! https://youtu.be/x?si=y", so we
 * scan the text for the first http(s) URL that resolves to a supported platform. Mirrors the
 * intent of inspector-rust's `detect_platform` (host-substring match), but hardened for the messy
 * multi-token strings Android's ACTION_SEND produces.
 */
object UrlParser {
    private val URL_REGEX = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    /** Trailing punctuation that commonly clings to a URL in shared text. */
    private const val TRAILING_JUNK = ").,!?;:”’'\""

    /**
     * Return the URL in [text] to download, or null when there is none. A link to a named platform
     * wins over any other link in the same text (a share often carries a tracking link first); failing
     * that, the first link of any site is taken as [Platform.WEB]. The URL is trimmed of trailing
     * punctuation but query parameters are preserved (yt-dlp needs them).
     */
    fun extractSupported(text: String?): ParsedUrl? {
        val urls = urlsIn(text)
        return urls.firstOrNull { it.platform != Platform.WEB } ?: urls.firstOrNull()
    }

    /**
     * The clipboard's narrower question: is this *likely* something to download? Every copied link
     * would otherwise turn into a suggestion. Named platforms, Google share links and links straight to
     * a media file qualify; an arbitrary web page does not — it can still be pasted by hand.
     */
    fun extractSuggestable(text: String?): ParsedUrl? =
        urlsIn(text).firstOrNull {
            it.platform != Platform.WEB || ShortLinks.isRedirector(it.url) || MediaFiles.isDirectMediaUrl(it.url)
        }

    private fun urlsIn(text: String?): List<ParsedUrl> {
        if (text.isNullOrBlank()) return emptyList()
        return URL_REGEX.findAll(text)
            .map { it.value.trimEnd { ch -> ch in TRAILING_JUNK } }
            .mapNotNull { cleaned -> hostOf(cleaned)?.let { ParsedUrl(cleaned, Platform.forHost(it)) } }
            .toList()
    }

    /**
     * The platform of a single, already-isolated http(s) URL string: a named platform, [Platform.WEB]
     * for any other site, or null when it is not an http(s) link with a host at all.
     */
    fun detectPlatform(url: String?): Platform? {
        if (url.isNullOrBlank()) return null
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }
        if (trimmed.any { it.isWhitespace() }) return null
        val host = hostOf(trimmed) ?: return null
        return Platform.forHost(host)
    }

    /** Extract the host from an http(s) URL without pulling in java.net (keeps domain pure). */
    internal fun hostOf(url: String): String? {
        val schemeEnd = url.indexOf("://")
        if (schemeEnd < 0) return null
        val afterScheme = url.substring(schemeEnd + 3)
        if (afterScheme.isEmpty()) return null
        val end = afterScheme.indexOfFirst { it == '/' || it == '?' || it == '#' }
        val authority = if (end < 0) afterScheme else afterScheme.substring(0, end)
        // Strip optional userinfo@ and :port.
        val hostPart = authority.substringAfterLast('@').substringBefore(':')
        // A host has at least one dot (or is an IP literal); "https://localhost" or "http://foo" is not
        // a link anybody shares, and accepting it would let any word with a scheme pass as a site.
        return hostPart.takeIf { it.contains('.') && it.none { ch -> ch.isWhitespace() } }
    }
}
