package io.celox.flipperripper.data.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** What an X post carries, as far as saving it goes. */
data class XPost(val title: String, val mediaUrls: List<String>, val thumbnailUrl: String?)

/**
 * Reads a post through X's embed endpoint (`cdn.syndication.twimg.com/tweet-result`), the one its own
 * embedded-post widget uses. It answers without an account and lists every photo and video of a post.
 *
 * yt-dlp's X extractor only knows videos: a post with pictures ends in "No video could be found in
 * this tweet". This is what saves those — and, because it lists the video renditions too, a second
 * route for video posts when yt-dlp has a bad day.
 */
object XSyndication {
    private val STATUS_ID = Regex("""/status(?:es)?/(\d{5,25})""")

    fun statusId(url: String): String? = STATUS_ID.find(url)?.groupValues?.get(1)

    /**
     * The endpoint also takes a `token` derived from the id. It is not checked today (any value works,
     * verified 2026-12-15); if that changes, this route fails and the chain moves on to the next engine.
     */
    fun endpoint(id: String): String = "https://cdn.syndication.twimg.com/tweet-result?id=$id&token=a&lang=en"

    private val json = Json { ignoreUnknownKeys = true }

    /** Null when the answer is not a post (deleted, age-gated, or not JSON at all). */
    fun parse(body: String): XPost? {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val media = (root["mediaDetails"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val urls = media.mapNotNull(::bestUrl)
        if (urls.isEmpty()) return null
        val user = (root["user"] as? JsonObject)?.get("screen_name")?.jsonPrimitive?.contentOrNull
        val text = root["text"]?.jsonPrimitive?.contentOrNull?.let(::stripLinks)?.trim().orEmpty()
        val title =
            text.take(TITLE_MAX).ifBlank { null }
                ?: user?.let { "Post by @$it" }
                ?: "X post"
        val thumb = media.firstNotNullOfOrNull { it["media_url_https"]?.jsonPrimitive?.contentOrNull }
        return XPost(title, urls, thumb)
    }

    private fun bestUrl(item: JsonObject): String? {
        val type = item["type"]?.jsonPrimitive?.contentOrNull
        val image = item["media_url_https"]?.jsonPrimitive?.contentOrNull
        return when (type) {
            // `name=orig` is the upload as it was, not the 1200 px preview the page shows.
            "photo" -> image?.let { withQuery(it, "name=orig") }
            "video", "animated_gif" ->
                (item["video_info"] as? JsonObject)?.get("variants")?.jsonArray
                    ?.mapNotNull { it as? JsonObject }
                    ?.filter { it["content_type"]?.jsonPrimitive?.contentOrNull == "video/mp4" }
                    ?.maxByOrNull { it["bitrate"]?.jsonPrimitive?.intOrNull ?: 0 }
                    ?.get("url")?.jsonPrimitive?.contentOrNull
            else -> null
        }
    }

    private fun withQuery(url: String, query: String): String = if ('?' in url) "$url&$query" else "$url?$query"

    /** Post text ends in a `https://t.co/…` link to the post's own media; it is noise in a title. */
    private fun stripLinks(text: String): String = text.replace(Regex("""https?://t\.co/\S+"""), "")

    private const val TITLE_MAX = 80
}
