package io.celox.flipperripper.data.engine

import io.celox.flipperripper.domain.util.MediaFiles
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit

/** The response was a web page or another non-media type — there is no file to save here. */
/** The host a request was built for, carried along redirects as a request tag. */
internal data class OriginHost(val host: String?)

class NotMediaException(val contentType: String?) : IOException("not a media file ($contentType)")

/**
 * Streams one media URL to disk: resumable, cancellable, with progress.
 *
 * Shared by every engine that ends up holding a direct media URL — the WebView platforms, X photo
 * posts, and links that point straight at a file. Before, the WebView engine carried this alone and
 * wrote everything as `.mp4`, which was only true while every download was a video.
 *
 * The bytes go to `<baseName>.part` and are renamed once complete, with the extension the server's
 * `Content-Type` names (falling back to the URL's). A paused download therefore leaves a `.part` that
 * the next run continues, and [EngineOutput] never mistakes it for a finished file.
 */
class HttpMediaFetcher(
    private val client: OkHttpClient = defaultClient(),
    /** Only a test against a local plain-HTTP server turns this off; see [secure]. */
    private val upgradeCleartext: Boolean = true,
) {
    data class Fetched(val file: File, val extension: String)

    /**
     * @param isCancelled polled between buffers; when it turns true the transfer stops and the partial
     *   file stays, so a pause can continue it.
     * @param onBytes copied bytes so far and the total, or -1 when the server did not say.
     */
    @Suppress("LongParameterList")
    fun fetch(
        url: String,
        headers: Map<String, String>,
        dir: File,
        baseName: String,
        resume: Boolean,
        isCancelled: () -> Boolean,
        onBytes: (copied: Long, total: Long) -> Unit,
    ): Fetched {
        dir.mkdirs()
        val part = File(dir, "$baseName.part")
        val alreadyHave = if (resume && part.isFile) part.length() else 0L
        val request =
            Request.Builder()
                .url(if (upgradeCleartext) secure(url) else url)
                .tag(OriginHost::class.java, OriginHost(secureHost(url)))
                .apply { headers.forEach { (k, v) -> if (v.isNotBlank()) header(k, v) } }
                .apply { if (alreadyHave > 0) header("Range", "bytes=$alreadyHave-") }
                .get()
                .build()
        client.newCall(request).execute().use { resp ->
            val body = checkedBody(resp)
            val extension = extensionOf(resp, url)
            // 206 = the server honoured the range; a 200 is the whole file again and must replace
            // what is there, or the result is two files glued together.
            val continuing = alreadyHave > 0 && resp.code == HTTP_PARTIAL
            val startAt = if (continuing) alreadyHave else 0L
            val length = body.contentLength()
            val total = if (length > 0) length + startAt else -1L
            val complete =
                body.byteStream().use { input ->
                    FileOutputStream(part, continuing).use { out -> copy(input, out, startAt, total, isCancelled, onBytes) }
                }
            if (!complete) return Fetched(part, "part")
            return Fetched(finish(part, File(dir, "$baseName.$extension")), extension)
        }
    }

    private fun checkedBody(resp: Response): ResponseBody {
        val body = resp.body
        if (body == null || !resp.isSuccessful) throw IOException("HTTP ${resp.code} from ${resp.request.url.host}")
        return body
    }

    /** The server's Content-Type first, then the extension of where it ended up, then of the asked URL. */
    private fun extensionOf(resp: Response, url: String): String {
        val contentType = resp.header("Content-Type")
        return MediaFiles.extensionForMime(contentType)
            ?: MediaFiles.extensionOfUrl(resp.request.url.toString())
            ?: MediaFiles.extensionOfUrl(url)
            ?: throw NotMediaException(contentType)
    }

    /** Copies until the end or a cancel; returns false when cancelled. */
    @Suppress("LongParameterList")
    private fun copy(
        input: InputStream,
        out: OutputStream,
        startAt: Long,
        total: Long,
        isCancelled: () -> Boolean,
        onBytes: (copied: Long, total: Long) -> Unit,
    ): Boolean {
        val buffer = ByteArray(BUFFER)
        var copied = startAt
        var read = input.read(buffer)
        while (read >= 0) {
            if (isCancelled()) return false
            out.write(buffer, 0, read)
            copied += read
            onBytes(copied, total)
            read = input.read(buffer)
        }
        return true
    }

    private fun finish(part: File, target: File): File {
        target.delete()
        if (!part.renameTo(target)) throw IOException("could not finish ${target.name}")
        return target
    }

    companion object {
        /**
         * `http://` becomes `https://`. Android refuses cleartext traffic, and links handed out by
         * others still use it — Google Images gave `http://i.imgur.com/48ACD.png`, which failed on the
         * phone with "CLEARTEXT communication … not permitted" (2026-12-15). Practically every host
         * serves the same file over TLS; allowing cleartext app-wide would be the worse trade.
         */
        fun secure(url: String): String = if (url.startsWith("http://", ignoreCase = true)) "https://" + url.substring(7) else url

        private const val BUFFER = 64 * 1024
        private const val HTTP_PARTIAL = 206

        fun defaultClient(): OkHttpClient =
            OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.MINUTES)
                .addNetworkInterceptor(::dropCookieOffOrigin)
                .build()

        /**
         * A redirect copies every header to the next hop, and OkHttp only drops `Authorization` when
         * the host changes — a `Cookie` header set by hand would follow a CDN's redirect to any host.
         * This runs on every hop and removes it once the host is no longer the one it was meant for.
         */
        internal fun dropCookieOffOrigin(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val origin = request.tag(OriginHost::class.java)?.host
            val hop =
                if (origin != null && request.url.host != origin && request.header("Cookie") != null) {
                    request.newBuilder().removeHeader("Cookie").build()
                } else {
                    request
                }
            return chain.proceed(hop)
        }

        private fun secureHost(url: String): String? = url.toHttpUrlOrNull()?.host
    }
}
