package io.celox.flipperripper.domain.util

/**
 * Links that only say where to go next.
 *
 * `share.google/…` is what the Google app hands out from its share button, and it can lead anywhere: a
 * YouTube video, a web page, or a picture in Google Images. Without following it the app cannot even
 * tell which site the link belongs to. The same is true for the usual URL shorteners.
 *
 * A Google Images result is a page *about* a picture, not the picture: `google.com/imgres?imgurl=…`
 * carries the image's own address in a parameter, and that address is what gets downloaded.
 */
object ShortLinks {
    private val REDIRECTORS = listOf(
        "share.google", "search.app", "goo.gl", "g.co", "bit.ly", "tinyurl.com", "ow.ly", "buff.ly",
        "is.gd", "lnkd.in", "rebrand.ly", "t.ly", "cutt.ly", "shorturl.at",
    )

    /** True when [url]'s host is a link shortener whose target cannot be known without following it. */
    fun isRedirector(url: String): Boolean {
        val host = UrlParser.hostOf(url)?.lowercase()?.trimEnd('.') ?: return false
        return REDIRECTORS.any { host == it || host.endsWith(".$it") }
    }

    /**
     * Unwraps a Google page that only points at something else: an Images result (`imgres?imgurl=`),
     * a redirect (`url?q=` / `url?url=`). Anything else comes back unchanged.
     */
    fun unwrapGoogle(url: String): String {
        val host = UrlParser.hostOf(url)?.lowercase() ?: return url
        if (!(host == "google.com" || host.endsWith(".google.com") || host.matches(GOOGLE_CC))) return url
        val path = url.substringAfter(host).substringBefore('?').trimEnd('/')
        val target =
            when (path) {
                "/imgres" -> queryParam(url, "imgurl")
                "/url" -> queryParam(url, "q") ?: queryParam(url, "url")
                else -> null
            }
        return target?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) } ?: url
    }

    /** A Google country domain such as `www.google.de` or `google.co.uk`. */
    private val GOOGLE_CC = Regex("""^(www\.)?google\.(co\.)?[a-z]{2,3}$""")

    private fun queryParam(url: String, name: String): String? =
        url.substringAfter('?', "").substringBefore('#').split('&')
            .firstOrNull { it.substringBefore('=') == name }
            ?.substringAfter('=', "")
            ?.let { decode(it) }
            ?.takeIf { it.isNotBlank() }

    /** Percent-decoding without java.net, so the domain layer stays plain Kotlin. */
    private fun decode(value: String): String {
        val bytes = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < value.length) {
            val c = value[i]
            when {
                c == '%' && i + 2 < value.length -> {
                    val hex = value.substring(i + 1, i + 3).toIntOrNull(16)
                    if (hex != null) {
                        bytes.write(hex)
                        i += 3
                        continue
                    }
                    bytes.write(c.code)
                }
                c == '+' -> bytes.write(' '.code)
                else -> bytes.write(c.toString().toByteArray(Charsets.UTF_8))
            }
            i++
        }
        return bytes.toString(Charsets.UTF_8.name())
    }
}
