package io.celox.flipperripper.data.engine

import io.celox.flipperripper.di.IoDispatcher
import io.celox.flipperripper.domain.model.DownloadError
import io.celox.flipperripper.domain.model.DownloadMode
import io.celox.flipperripper.domain.model.DownloadProgress
import io.celox.flipperripper.domain.model.EngineResult
import io.celox.flipperripper.domain.model.Platform
import io.celox.flipperripper.domain.model.VideoInfo
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** Saves every photo and video of an X post via [XSyndication]; see there for why it exists. */
@Singleton
class XPhotoEngine
@Inject
constructor(@IoDispatcher private val ioDispatcher: CoroutineDispatcher) : YtDlpEngine {
    private val client: OkHttpClient = HttpMediaFetcher.defaultClient()
    private val fetcher = HttpMediaFetcher(client)
    private val cancelled = ConcurrentHashMap<String, Boolean>()

    override val isReady: StateFlow<Boolean> = MutableStateFlow(true).asStateFlow()

    override suspend fun ensureInitialized(): EngineResult<Unit> = EngineResult.Success(Unit)

    override suspend fun fetchInfo(url: String, mode: DownloadMode): EngineResult<VideoInfo> =
        withContext(ioDispatcher) {
            when (val post = load(url)) {
                is EngineResult.Failure -> post
                is EngineResult.Success ->
                    EngineResult.Success(
                        VideoInfo(
                            sourceUrl = url,
                            platform = Platform.X,
                            title = post.value.title,
                            uploader = null,
                            thumbnailUrl = post.value.thumbnailUrl,
                            durationSeconds = null,
                            id = XSyndication.statusId(url),
                        ),
                    )
            }
        }

    override suspend fun download(
        spec: DownloadSpec,
        onProgress: (DownloadProgress) -> Unit,
    ): EngineResult<DownloadedFile> =
        withContext(ioDispatcher) {
            val post =
                when (val loaded = load(spec.url)) {
                    is EngineResult.Failure -> return@withContext loaded
                    is EngineResult.Success -> loaded.value
                }
            if (spec.workingDir.exists() && !spec.resume) spec.workingDir.deleteRecursively()
            try {
                val files =
                    MultiFetch.fetchAll(
                        fetcher = fetcher,
                        urls = post.mediaUrls,
                        headersFor = { mapOf("User-Agent" to MOBILE_CHROME_UA, "Referer" to "https://x.com/") },
                        spec = spec,
                        baseName = FilenameSanitizer.sanitizeBase(post.title),
                        isCancelled = { cancelled[spec.processId] == true },
                        onProgress = onProgress,
                    )
                if (cancelled.remove(spec.processId) == true) {
                    EngineResult.Failure(DownloadError.Cancelled())
                } else {
                    EngineResult.Success(DownloadedFile(files.first(), files.first().extension, files.drop(1)))
                }
            } catch (e: IOException) {
                EngineResult.Failure(DownloadError.Network("Could not download the post's media: ${e.message}"))
            } finally {
                cancelled.remove(spec.processId)
            }
        }

    private fun load(url: String): EngineResult<XPost> {
        val id = XSyndication.statusId(url) ?: return EngineResult.Failure(DownloadError.InvalidUrl())
        return try {
            val request =
                Request.Builder().url(XSyndication.endpoint(id)).header("User-Agent", MOBILE_CHROME_UA).get().build()
            client.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                XSyndication.parse(body)?.let { EngineResult.Success(it) }
                    ?: EngineResult.Failure(DownloadError.Unknown("This post has no photo or video to save."))
            }
        } catch (e: IOException) {
            EngineResult.Failure(DownloadError.Network("Could not read the post: ${e.message}"))
        }
    }

    override suspend fun cancel(processId: String) {
        cancelled[processId] = true
    }

    override suspend fun update(): EngineResult<String> = EngineResult.Success("X")
}
