package io.celox.flipperripper.data.engine

import io.celox.flipperripper.domain.model.Platform

/**
 * The website a platform's media is served *from*. A signed CDN URL (Instagram/TikTok/Facebook) is only
 * handed out to a request that looks like it came from the site's own player, so the download must send
 * the matching `Referer`; using the wrong site's Referer is a 403. The yt-dlp-routed platforms never reach
 * the CDN downloader, but they still map to their *own* site — a foreign Referer would be the same 403.
 */
object PlatformWeb {
    /**
     * The hosts a platform serves its media from. Cookies — for Instagram including the signed-in
     * account's `sessionid` — are only ever sent to these. The media URLs come out of the page, and a
     * post with several items, or the generic `.mp4` sweep, can name a host the platform does not own;
     * sending the account cookie there would hand the session to a stranger.
     */
    private val MEDIA_HOSTS: Map<Platform, List<String>> =
        mapOf(
            Platform.INSTAGRAM to listOf("cdninstagram.com", "fbcdn.net", "instagram.com"),
            Platform.FACEBOOK to listOf("fbcdn.net", "facebook.com"),
            Platform.TIKTOK to
                listOf("tiktok.com", "tiktokcdn.com", "tiktokcdn-us.com", "tiktokv.com", "muscdn.com", "ibyteimg.com"),
        )

    /** True when [host] belongs to [platform]'s own media delivery — a domain or a subdomain of one. */
    fun isMediaHost(platform: Platform, host: String): Boolean {
        val h = host.lowercase().trimEnd('.')
        return MEDIA_HOSTS[platform].orEmpty().any { h == it || h.endsWith(".$it") }
    }

    fun referer(platform: Platform): String =
        when (platform) {
            Platform.INSTAGRAM -> "https://www.instagram.com/"
            Platform.TIKTOK -> "https://www.tiktok.com/"
            Platform.FACEBOOK -> "https://www.facebook.com/"
            Platform.YOUTUBE -> "https://www.youtube.com/"
            Platform.X -> "https://x.com/"
            Platform.DAILYMOTION -> "https://www.dailymotion.com/"
            // Any other site: no Referer at all. Guessing one is worse than sending none.
            Platform.WEB -> ""
        }
}
