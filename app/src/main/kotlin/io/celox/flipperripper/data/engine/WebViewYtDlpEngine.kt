package io.celox.flipperripper.data.engine

import android.webkit.CookieManager
import io.celox.flipperripper.di.IoDispatcher
import io.celox.flipperripper.domain.model.DownloadError
import io.celox.flipperripper.domain.model.DownloadMode
import io.celox.flipperripper.domain.model.DownloadProgress
import io.celox.flipperripper.domain.model.EngineResult
import io.celox.flipperripper.domain.model.Platform
import io.celox.flipperripper.domain.model.VideoInfo
import io.celox.flipperripper.domain.util.MediaFiles
import io.celox.flipperripper.domain.util.MediaKind
import io.celox.flipperripper.domain.util.UrlParser
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * On-device engine for the platforms that only serve a real browser: it drives [WebViewExtractor] to
 * obtain a direct video URL through Android's own Chromium, then streams that (signed, CDN-hosted) URL
 * to disk with an ordinary HTTP client. This is what lets Instagram — which the yt-dlp bundle cannot
 * reach without curl_cffi — download on the device with no server involved.
 */
@Singleton
class WebViewYtDlpEngine
@Inject
constructor(
    private val extractor: WebViewExtractor,
    private val instagramSession: InstagramSession,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : YtDlpEngine {
    private val fetcher = HttpMediaFetcher()

    private val _isReady = MutableStateFlow(true)
    override val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    /** processId -> flag, so cancel() can abort an in-flight stream. */
    private val cancelled = ConcurrentHashMap<String, Boolean>()

    override suspend fun ensureInitialized(): EngineResult<Unit> = EngineResult.Success(Unit)

    override suspend fun fetchInfo(url: String, mode: DownloadMode): EngineResult<VideoInfo> {
        val platform =
            UrlParser.detectPlatform(url) ?: return EngineResult.Failure(DownloadError.InvalidUrl())
        val media =
            extractor.extract(url, platform)
                ?: return EngineResult.Failure(browserExtractionFailed(platform))
        return EngineResult.Success(
            VideoInfo(
                sourceUrl = url,
                platform = platform,
                title = media.title?.takeIf { it.isNotBlank() } ?: "Untitled",
                uploader = null,
                thumbnailUrl = media.thumbnailUrl,
                durationSeconds = null,
                id = null,
            ),
        )
    }

    override suspend fun download(
        spec: DownloadSpec,
        onProgress: (DownloadProgress) -> Unit,
    ): EngineResult<DownloadedFile> {
        val media =
            extractor.extract(spec.url, spec.platform)
                ?: return EngineResult.Failure(browserExtractionFailed(spec.platform))

        return withContext(ioDispatcher) {
            prepareDir(spec.workingDir, keepExisting = spec.resume)
            val files =
                try {
                    MultiFetch.fetchAll(
                        fetcher = fetcher,
                        urls = media.items,
                        headersFor = { url -> mediaHeaders(spec.platform, url) },
                        spec = spec,
                        baseName = FilenameSanitizer.sanitizeBase(media.title ?: spec.processId),
                        isCancelled = { cancelled[spec.processId] == true },
                        onProgress = onProgress,
                    )
                } catch (e: IOException) {
                    cancelled.remove(spec.processId)
                    return@withContext EngineResult.Failure(
                        DownloadError.Network("Could not download the media file: ${e.message}"),
                    )
                }
            when {
                cancelled.remove(spec.processId) == true -> EngineResult.Failure(DownloadError.Cancelled())
                // Below a plausible size the extractor grabbed the wrong asset (a cover image or a
                // pixel). Fail rather than save junk, so the routing can fall through to the server.
                files.isEmpty() || files.any { !plausible(it) } ->
                    EngineResult.Failure(browserExtractionFailed(spec.platform))
                else -> EngineResult.Success(DownloadedFile(files.first(), files.first().extension, files.drop(1)))
            }
        }
    }

    /**
     * Replicate what the page's own `<video>`/`<img>` element sends. A platform CDN returns 403 to a
     * bare GET for gated media: a real cross-site request carries the *site's* Referer (the wrong one
     * is a 403), the Sec-Fetch metadata a browser attaches, and the cookies the site holds (incl. the
     * Instagram account session for logged-in reels). Range is added by [HttpMediaFetcher] on resume.
     */
    private fun mediaHeaders(platform: Platform, mediaUrl: String): Map<String, String> =
        mapOf(
            "User-Agent" to MOBILE_CHROME_UA,
            "Accept" to "*/*",
            "Accept-Language" to "en-US,en;q=0.9",
            "Accept-Encoding" to "identity",
            "Referer" to PlatformWeb.referer(platform),
            "Sec-Fetch-Dest" to "video",
            "Sec-Fetch-Mode" to "no-cors",
            "Sec-Fetch-Site" to "cross-site",
            "Cookie" to
                if (PlatformWeb.isMediaHost(platform, mediaUrl.toHttpUrlOrNull()?.host.orEmpty())) {
                    cookieHeaderFor(platform, mediaUrl)
                } else {
                    ""
                },
        )

    private fun plausible(file: java.io.File): Boolean =
        when (MediaFiles.kindOf(file.extension)) {
            MediaKind.IMAGE -> file.length() >= MIN_IMAGE_BYTES
            null -> false
            else -> file.length() >= MIN_VIDEO_BYTES
        }

    /**
     * The cookies to send with the CDN media request. Always the CDN host's own cookies (TikTok's
     * `tt_chain_token`, Facebook's fbcdn cookies …); for Instagram they are merged with the account
     * session lifted from the instagram.com jar, which gates logged-in reels (see [InstagramCookies]).
     */
    private fun cookieHeaderFor(platform: Platform, mediaUrl: String): String {
        val cm = CookieManager.getInstance()
        val cdn = cm.getCookie(mediaUrl)
        val accountJar =
            if (platform == Platform.INSTAGRAM) cm.getCookie("https://www.instagram.com") else null
        return InstagramCookies.merge(cdn, accountJar)
    }

    override suspend fun cancel(processId: String) {
        cancelled[processId] = true
    }

    override suspend fun update(): EngineResult<String> = EngineResult.Success("WEBVIEW")

    /** A fresh run starts empty; a resumed one keeps the bytes it is about to continue from. */
    private fun prepareDir(dir: File, keepExisting: Boolean) {
        if (dir.exists() && !keepExisting) dir.deleteRecursively()
        dir.mkdirs()
    }

    private fun browserExtractionFailed(platform: Platform): DownloadError =
        if (platform == Platform.INSTAGRAM && !instagramSession.isLoggedIn()) {
            // Only Instagram has an in-app sign-in that can unlock more content.
            DownloadError.LoginRequired(
                "This reel isn't available without signing in. Sign in to Instagram under " +
                    "Settings → Instagram, then try again.",
            )
        } else {
            DownloadError.LoginRequired(
                "Could not read this video. It may be private or unavailable, " +
                    "or the platform changed its page.",
            )
        }

    private companion object {
        /** A real short clip is comfortably above this; anything smaller is a cover image or an error. */
        const val MIN_VIDEO_BYTES = 50_000L

        /**
         * A posted photo at full size is far above this; a TikTok cover thumbnail (~13 KB) is the
         * wrong asset the old size guard was there to catch, and it must stay caught.
         */
        const val MIN_IMAGE_BYTES = 20_000L
    }
}
