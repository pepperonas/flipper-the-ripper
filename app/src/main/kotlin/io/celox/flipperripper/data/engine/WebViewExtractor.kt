package io.celox.flipperripper.data.engine

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import dagger.hilt.android.qualifiers.ApplicationContext
import io.celox.flipperripper.domain.model.Platform
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/** What the WebView managed to pull off a page. */
data class ExtractedMedia(
    val mediaUrl: String,
    val title: String?,
    val thumbnailUrl: String?,
    /** Every item of the post in order — one for a single video or photo, several for a carousel. */
    val items: List<String> = listOf(mediaUrl),
)

/**
 * Extracts a direct video URL from platforms that only serve one to a real browser.
 *
 * Instagram fingerprints the TLS handshake and hydrates the media URL with JavaScript, so no plain HTTP
 * client — including the yt-dlp bundle (no curl_cffi) — can reach the video; they all get the login
 * wall. An Android [WebView] is real Chromium on the device's residential connection: it presents the
 * genuine Chrome fingerprint, runs the page JS and plays the embedded video, so the signed CDN URL can
 * be captured. (The residential IP matters: Instagram serves the *server's* datacenter IP a degraded
 * response, so the server fails on some reels the device gets.)
 *
 * Some reels are only visible to a signed-in account. Because every WebView shares one cookie store,
 * once the user signs in (see [InstagramSession]) this hidden WebView carries that session and the same
 * embed then renders the video — no separate code path needed.
 *
 * Two capture paths race: the video's own `.mp4` fetch seen via request interception when the embed
 * plays, and the URL scraped out of the embed's hydrated JSON. The signed URL is downloadable
 * afterwards with an ordinary client (the signature is the authorisation).
 */
@Singleton
class WebViewExtractor
@Inject
constructor(@ApplicationContext private val context: Context) {
    @SuppressLint("SetJavaScriptEnabled")
    suspend fun extract(url: String, platform: Platform): ExtractedMedia? =
        withContext(Dispatchers.Main) {
            val scraped = CompletableDeferred<ExtractedMedia?>()
            val interception = CompletableDeferred<String>()
            val shortcode = shortcodeOf(url)
            val mediaId = shortcode?.let { InstagramMediaId.fromShortcode(it) }
            val pageUrl = embedUrlFor(url, platform, shortcode, INSTAGRAM_CODE.find(url)?.groupValues?.get(1))
            CookieManager.getInstance().setAcceptCookie(true)

            val webView =
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.userAgentString = webViewUserAgent(platform)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webChromeClient =
                        object : WebChromeClient() {
                            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                                val msg = m.message()
                                if (msg.startsWith("FLIP-DIAG:")) Log.w(TAG, msg)
                                if (msg.startsWith("FLIP:") && !scraped.isCompleted) {
                                    // Only complete on a real result, so it can race the interception path.
                                    parseScrapeResult(msg.removePrefix("FLIP:"))?.let { scraped.complete(it) }
                                }
                                return true
                            }
                        }
                    webViewClient =
                        object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): WebResourceResponse? {
                                request?.url?.toString()?.let { req ->
                                    if (isVideoCdnUrl(req) && !interception.isCompleted) {
                                        interception.complete(req)
                                    }
                                }
                                return null
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): Boolean = !WebNavigation.isLoadablePage(request?.url?.scheme)

                            override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                                view?.evaluateJavascript(buildExtractJs(platform, mediaId), null)
                            }
                        }
                }

            webView.loadUrl(pageUrl)

            // Prefer an explicitly resolved URL — the API's authorized URL when signed in, else the embed
            // scrape — because that is the one that actually downloads. Only fall back to a raw
            // intercepted CDN request if no resolved URL arrives within the grace window (the embed's
            // <video> can request an unauthorized/preview asset that 403s). The resolved path also
            // carries a title; interception does not.
            val media =
                withTimeoutOrNull(TIMEOUT_MS) {
                    withTimeoutOrNull(SCRAPE_GRACE_MS) { scraped.await() }
                        ?: ExtractedMedia(interception.await(), null, null)
                }

            webView.stopLoading()
            webView.destroy()
            if (media == null) Log.w(TAG, "extraction failed for $pageUrl")
            media
        }

    private fun parseScrapeResult(json: String?): ExtractedMedia? {
        if (json.isNullOrBlank()) return null
        return runCatching {
            val obj = JSONObject(json)
            val media = obj.optString("video_url").ifBlank { null } ?: return null
            val listed = obj.optJSONArray("items")
            val items =
                (0 until (listed?.length() ?: 0))
                    .mapNotNull { listed?.optString(it)?.ifBlank { null } }
                    .map(MediaUrl::decodeEscapes)
                    .distinct()
            // Whichever path produced this — structured JSON or the raw-HTML regex — it may still
            // carry JSON escapes; the regex path certainly does.
            val first = MediaUrl.decodeEscapes(media)
            ExtractedMedia(
                mediaUrl = first,
                title = obj.optString("title").ifBlank { null },
                thumbnailUrl = obj.optString("thumb").ifBlank { null },
                items = items.ifEmpty { listOf(first) },
            )
        }.getOrNull()
    }

    /** A reel renders (and, when visible to this session, plays) on its embed route; that is what we load. */
    private fun embedUrlFor(url: String, platform: Platform, shortcode: String?, kind: String?): String =
        when (platform) {
            // A photo post lives under /p/, a reel under /reel/; each embeds on its own route.
            Platform.INSTAGRAM ->
                shortcode?.let { "https://www.instagram.com/${if (kind == "p") "p" else "reel"}/$it/embed/captioned/" }
                    ?: url
            else -> url
        }

    private fun shortcodeOf(url: String): String? =
        INSTAGRAM_CODE.find(url)?.groupValues?.getOrNull(2)?.takeIf { it.isNotBlank() }

    private fun isVideoCdnUrl(u: String): Boolean {
        val lower = u.lowercase()
        return lower.contains(".mp4") && VIDEO_CDN_HOSTS.any { lower.contains(it) }
    }

    private companion object {
        const val TAG = "WebViewExtractor"
        const val TIMEOUT_MS = 25_000L

        /** How long to wait for an authorized (API/scrape) URL before falling back to interception. */
        const val SCRAPE_GRACE_MS = 6_000L

        val VIDEO_CDN_HOSTS = listOf("cdninstagram.com", "fbcdn.net", "tiktokcdn", "muscdn.com")
        val INSTAGRAM_CODE = Regex("""instagram\.com/(reel|reels|p|tv)/([A-Za-z0-9_-]+)""")
    }
}

/**
 * The page script, tailored to [platform] with the Kotlin-computed [mediaId] baked in. It reports over
 * the console channel as a `FLIP:` line. Each platform hides the direct video URL differently:
 *
 *  - **Instagram** — first its own media API (`/api/v1/media/<id>/info/`, [mediaId] from the shortcode):
 *    same-origin, so it carries the signed-in session, uses Chromium's TLS, isn't CORS-blocked, and
 *    returns the *authorized* URL (the embed's scraped URL 403s for gated reels). Signed out it returns
 *    HTML and we fall back to scraping the embed's hydrated `shortcode_media` JSON.
 *  - **TikTok** — the `__UNIVERSAL_DATA_FOR_REHYDRATION__` blob (`webapp.video-detail…video.playAddr`).
 *  - **Facebook** — the `browser_native_hd_url` / `playable_url` fields embedded in the page HTML.
 *
 * The `<video>` is also nudged to play so its CDN request fires for the interception path, and a generic
 * `.mp4` sweep is the last resort. [mediaId] is always a validated base-10 number ([InstagramMediaId]) or
 * null, so baking it into the script carries no injection risk.
 */
// One string template — the page script; its length is the script's, not tangled Kotlin.
@Suppress("LongMethod")
internal fun buildExtractJs(platform: Platform, mediaId: String?): String {
    val idLiteral = mediaId?.let { "'$it'" } ?: "null"
    val platformLiteral = "'${platform.name.lowercase()}'"
    return """
        (function() {
          var MEDIA_ID = $idLiteral;
          var PLATFORM = $platformLiteral;
          var done = false;
          function report(url, title, thumb, items) {
            if (done || !url) return;
            done = true;
            console.log('FLIP:' + JSON.stringify({video_url:url, title:title||'', thumb:thumb||'', items:items||[url]}));
          }
          function igBest(it) {
            // One Instagram item: its video if it has one, else the largest rendition of the picture.
            if (!it) return null;
            var v = it.video_versions && it.video_versions[0] && it.video_versions[0].url;
            if (v) return v;
            var c = it.image_versions2 && it.image_versions2.candidates && it.image_versions2.candidates[0];
            return c ? c.url : null;
          }
          function meta(p){ var e=document.querySelector('meta[property="'+p+'"]'); return e?e.content:''; }
          function apiGrab() {
            if (!MEDIA_ID) return;
            try {
              fetch('/api/v1/media/'+MEDIA_ID+'/info/', {
                headers: {'X-IG-App-ID':'936619743392459'}, credentials: 'include'
              }).then(function(r){
                var ct = r.headers.get('content-type')||'';
                if (ct.indexOf('json') < 0) return null;   // signed out -> HTML, ignore
                return r.json();
              }).then(function(j){
                if (!j) return;
                var it = j.items && j.items[0]; if (!it) return;
                // A carousel lists its items under carousel_media; a single post is its own item.
                var parts = it.carousel_media && it.carousel_media.length ? it.carousel_media : [it];
                var items = parts.map(igBest).filter(function(u){ return !!u; });
                if (!items.length) return;
                var hasVideo = !!(it.video_versions && it.video_versions.length);
                var who = (it.user && it.user.username) ? it.user.username : '';
                var title = who ? (hasVideo ? 'Video by ' : 'Post by ') + who : '';
                var thumb = it.image_versions2 && it.image_versions2.candidates
                            && it.image_versions2.candidates[0] && it.image_versions2.candidates[0].url;
                report(items[0], title, thumb, items);
              }).catch(function(){});
            } catch (e) {}
          }
          function tiktokBlob() {
            // TikTok hydrates the video into a JSON <script>; parse it rather than regex the URL.
            try {
              var el = document.getElementById('__UNIVERSAL_DATA_FOR_REHYDRATION__');
              if (!el) return null;
              var scope = JSON.parse(el.textContent).__DEFAULT_SCOPE__ || {};
              var d = scope['webapp.video-detail'];
              var it = d && d.itemInfo && d.itemInfo.itemStruct;
              if (!it) return null;
              var who = it.author && it.author.uniqueId ? '@' + it.author.uniqueId : '';
              // A photo series ("/photo/" links) carries its pictures in imagePost instead of a video.
              var imgs = it.imagePost && it.imagePost.images;
              if (imgs && imgs.length) {
                var pics = imgs.map(function(im){
                  var l = im.imageURL && im.imageURL.urlList; return l && l[0];
                }).filter(function(u){ return !!u; });
                if (pics.length) {
                  return { url: pics[0], items: pics, title: it.desc || (who ? 'Photos by ' + who : ''),
                           thumb: pics[0] };
                }
              }
              if (!it.video) return null;
              var vid = it.video;
              var url = vid.playAddr
                     || (vid.bitrateInfo && vid.bitrateInfo[0] && vid.bitrateInfo[0].PlayAddr
                         && vid.bitrateInfo[0].PlayAddr.UrlList && vid.bitrateInfo[0].PlayAddr.UrlList[0])
                     || vid.downloadAddr;
              if (!url) return null;
              var title = it.desc || (it.author && it.author.uniqueId ? 'Video by @' + it.author.uniqueId : '');
              return { url: url, title: title, thumb: vid.cover || vid.originCover || '' };
            } catch (e) { return null; }
          }
          function scrapeGrab() {
            try {
              var v = document.querySelector('video');
              if (v) { try { v.muted = true; v.play(); } catch (e) {} }
              if (PLATFORM === 'tiktok') {
                var t = tiktokBlob();
                if (t) { report(t.url, t.title, t.thumb, t.items); return; }
              }
              // Decode every \uXXXX, not a hand-picked few: missing \u002F is what once sent a
              // TikTok URL to the downloader with its slashes escaped.
              var raw = document.documentElement.innerHTML
                .replace(/\\u([0-9a-fA-F]{4})/g, function(_, h){ return String.fromCharCode(parseInt(h,16)); })
                .replace(/\\\//g,'/').replace(/\\"/g,'"');
              var m = raw.match(/"browser_native_hd_url":"([^"]+)"/)
                   || raw.match(/"playable_url_quality_hd":"([^"]+)"/)
                   || raw.match(/"browser_native_sd_url":"([^"]+)"/)
                   || raw.match(/"playable_url":"([^"]+)"/)
                   || raw.match(/"playAddr":"([^"]+)"/)
                   || raw.match(/"video_url":"([^"]+)"/)
                   || raw.match(/"video_versions":\[\{[^}]*?"url":"([^"]+)"/)
                   || raw.match(/(https:\/\/[^"'\s]+?\.mp4[^"'\s]*)/);
              // An Instagram photo post (signed out) has no video at all: its embed carries the picture
              // as display_url, a carousel each item's under edge_sidecar_to_children.
              if (!m && PLATFORM === 'instagram') {
                var pics = [], re = /"(?:video_url|display_url)":"([^"]+)"/g, hit;
                while ((hit = re.exec(raw)) !== null) { if (pics.indexOf(hit[1]) < 0) pics.push(hit[1]); }
                // A carousel's cover repeats its first item; the indexOf check above drops the copy.
                if (pics.length) {
                  var owner = raw.match(/"username":"([^"]+)"/);
                  report(pics[0], meta('og:title') || (owner ? 'Post by ' + owner[1] : ''), meta('og:image'), pics);
                  return;
                }
              }
              if (!m && v && v.src && v.src.indexOf('http')===0) m=[null, v.src];
              if (!m) return;
              var u = raw.match(/"owner":\{[^}]*?"username":"([^"]+)"/) || raw.match(/"username":"([^"]+)"/);
              var title = meta('og:title') || (u ? 'Video by ' + u[1] : '');
              report(m[1], title, meta('og:image'));
            } catch (e) {}
          }
          function diag(stage) {
            // Says what the page looked like when extraction came up empty. Without this the only
            // evidence of a failure is a timeout, which names no cause at all.
            if (done) return;
            var d = { stage: stage, url: location.href, title: document.title };
            try {
              var el = document.getElementById('__UNIVERSAL_DATA_FOR_REHYDRATION__');
              d.rehydration = !!el;
              if (el) {
                var scope = JSON.parse(el.textContent).__DEFAULT_SCOPE__ || {};
                var vd = scope['webapp.video-detail'];
                d.statusCode = vd ? vd.statusCode : 'no-detail';
                d.itemStruct = !!(vd && vd.itemInfo && vd.itemInfo.itemStruct);
              }
              d.html = document.documentElement.innerHTML.length;
              d.playAddrInHtml = document.documentElement.innerHTML.indexOf('playAddr') >= 0;
              d.video = !!document.querySelector('video');
            } catch (e) { d.err = String(e); }
            console.log('FLIP-DIAG:' + JSON.stringify(d));
          }
          // Give the authoritative same-origin API a ~1s head start; the `done` guard means the
          // embed scrape only reports if the API didn't (signed out / public reel).
          apiGrab();
          setTimeout(function(){ scrapeGrab(); diag('t1000'); }, 1000);
          setTimeout(function(){ apiGrab(); scrapeGrab(); diag('t3000'); }, 3000);
          setTimeout(function(){ scrapeGrab(); diag('t8000'); }, 8000);
        })();
    """.trimIndent()
}
