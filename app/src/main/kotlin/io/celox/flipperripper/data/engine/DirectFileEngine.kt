package io.celox.flipperripper.data.engine

import io.celox.flipperripper.di.IoDispatcher
import io.celox.flipperripper.domain.model.DownloadError
import io.celox.flipperripper.domain.model.DownloadMode
import io.celox.flipperripper.domain.model.DownloadProgress
import io.celox.flipperripper.domain.model.EngineResult
import io.celox.flipperripper.domain.model.VideoInfo
import io.celox.flipperripper.domain.util.MediaFiles
import io.celox.flipperripper.domain.util.MediaKind
import io.celox.flipperripper.domain.util.UrlParser
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Saves a link that already *is* the file: `…/clip.mp4`, `…/photo.jpg`, the picture behind a Google
 * Images result. No extractor is involved — yt-dlp's generic extractor does take direct video, but it
 * turns pictures away — so this is plain HTTP with resume.
 *
 * It is also the last resort for any other site: when yt-dlp has nothing for a link, the link may
 * still serve a media file. A web page answers with `text/html`, which is refused here, so a real
 * page never gets saved as a "download".
 */
@Singleton
class DirectFileEngine
@Inject
constructor(@IoDispatcher private val ioDispatcher: CoroutineDispatcher) : YtDlpEngine {
    private val fetcher = HttpMediaFetcher()
    private val cancelled = ConcurrentHashMap<String, Boolean>()

    override val isReady: StateFlow<Boolean> = MutableStateFlow(true).asStateFlow()

    override suspend fun ensureInitialized(): EngineResult<Unit> = EngineResult.Success(Unit)

    override suspend fun fetchInfo(url: String, mode: DownloadMode): EngineResult<VideoInfo> {
        val platform = UrlParser.detectPlatform(url) ?: return EngineResult.Failure(DownloadError.InvalidUrl())
        // Deliberately no network round-trip: the name is in the URL, and a request here would only
        // be repeated by the download itself.
        val ext = MediaFiles.extensionOfUrl(url)
            ?: return EngineResult.Failure(DownloadError.Unknown("This link is not a media file."))
        return EngineResult.Success(
            VideoInfo(
                sourceUrl = url,
                platform = platform,
                title = titleFromUrl(url),
                uploader = null,
                thumbnailUrl = url.takeIf { MediaFiles.kindOf(ext) == MediaKind.IMAGE },
                durationSeconds = null,
                id = null,
            ),
        )
    }

    override suspend fun download(
        spec: DownloadSpec,
        onProgress: (DownloadProgress) -> Unit,
    ): EngineResult<DownloadedFile> =
        withContext(ioDispatcher) {
            if (spec.workingDir.exists() && !spec.resume) spec.workingDir.deleteRecursively()
            try {
                val fetched =
                    fetcher.fetch(
                        url = spec.url,
                        headers = mapOf("User-Agent" to MOBILE_CHROME_UA, "Accept" to "*/*"),
                        dir = spec.workingDir,
                        baseName = FilenameSanitizer.sanitizeBase(titleFromUrl(spec.url)),
                        resume = spec.resume,
                        isCancelled = { cancelled[spec.processId] == true },
                    ) { copied, total ->
                        if (total > 0) onProgress(DownloadProgress(copied * 100f / total, null, "transfer"))
                    }
                if (cancelled.remove(spec.processId) == true) {
                    EngineResult.Failure(DownloadError.Cancelled())
                } else {
                    EngineResult.Success(DownloadedFile(fetched.file, fetched.extension))
                }
            } catch (
                // The message would only say "text/html"; the sentence below is what the user needs.
                @Suppress("SwallowedException") e: NotMediaException,
            ) {
                EngineResult.Failure(DownloadError.Unknown("This link opens a web page, not a file to save."))
            } catch (e: IOException) {
                EngineResult.Failure(DownloadError.Network("Could not download the file: ${e.message}"))
            } finally {
                cancelled.remove(spec.processId)
            }
        }

    override suspend fun cancel(processId: String) {
        cancelled[processId] = true
    }

    override suspend fun update(): EngineResult<String> = EngineResult.Success("DIRECT")

    companion object {
        /** `https://i.imgur.com/48ACD.png` → `48ACD`; a bare host becomes the host. */
        fun titleFromUrl(url: String): String {
            val path = url.substringAfter("://").substringBefore('?').substringBefore('#')
            val last = path.substringAfterLast('/').substringBeforeLast('.')
            return last.ifBlank { path.substringBefore('/') }
        }
    }
}
