package io.celox.flipperripper.data.repository

import io.celox.flipperripper.data.engine.MOBILE_CHROME_UA
import io.celox.flipperripper.di.IoDispatcher
import io.celox.flipperripper.domain.repository.LinkRepository
import io.celox.flipperripper.domain.util.ShortLinks
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Follows a short link with a real request and reads where it ended.
 *
 * `share.google/x` answers 302 to `google.com/share.google?q=x`, which redirects again to the target —
 * for a picture, a Google Images page whose `imgurl` parameter is the picture itself (verified
 * 2026-12-15). Only the response headers matter, so the body is never read.
 */
@Singleton
class LinkRepositoryImpl
@Inject
constructor(@IoDispatcher private val ioDispatcher: CoroutineDispatcher) : LinkRepository {
    private val client =
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

    override suspend fun expand(url: String): String {
        if (!ShortLinks.isRedirector(url)) return ShortLinks.unwrapGoogle(url)
        return withContext(ioDispatcher) {
            try {
                val request = Request.Builder().url(url).header("User-Agent", MOBILE_CHROME_UA).get().build()
                val landed = client.newCall(request).execute().use { it.request.url.toString() }
                ShortLinks.unwrapGoogle(landed)
            } catch (
                @Suppress("SwallowedException") e: IOException,
            ) {
                // Offline or the shortener is down: keep the short link; it is followed again when
                // the download runs.
                url
            } catch (
                @Suppress("SwallowedException") e: IllegalArgumentException,
            ) {
                url
            }
        }
    }
}
