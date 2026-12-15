package io.celox.flipperripper.data.engine

import io.celox.flipperripper.domain.model.DownloadProgress
import java.io.File

/**
 * Downloads the items of one post in order, as one progress bar.
 *
 * Each item gets its own base name (`Title`, `Title 2`, `Title 3` …), so a resumed run finds each
 * item's `.part` again and an item that finished before the pause is not fetched twice.
 */
internal object MultiFetch {
    @Suppress("LongParameterList")
    fun fetchAll(
        fetcher: HttpMediaFetcher,
        urls: List<String>,
        /** Headers per item: cookies may only go to some of the hosts a post lists. */
        headersFor: (url: String) -> Map<String, String>,
        spec: DownloadSpec,
        baseName: String,
        isCancelled: () -> Boolean,
        onProgress: (DownloadProgress) -> Unit,
    ): List<File> {
        val files = mutableListOf<File>()
        urls.forEachIndexed { index, url ->
            if (isCancelled()) return files
            val name = itemName(baseName, index)
            val done = spec.workingDir.listFiles()?.firstOrNull { it.nameWithoutExtension == name && it.extension != "part" }
            if (done != null && spec.resume) {
                files += done
                return@forEachIndexed
            }
            val fetched =
                fetcher.fetch(url, headersFor(url), spec.workingDir, name, spec.resume, isCancelled) { copied, total ->
                    val fraction = if (total > 0) copied.toFloat() / total else 0f
                    onProgress(DownloadProgress(overallPercent(index, urls.size, fraction), null, "transfer"))
                }
            files += fetched.file
        }
        return files
    }

    fun itemName(baseName: String, index: Int): String = if (index == 0) baseName else "$baseName ${index + 1}"

    fun overallPercent(index: Int, count: Int, fraction: Float): Float =
        ((index + fraction.coerceIn(0f, 1f)) * 100f / count.coerceAtLeast(1)).coerceIn(0f, 100f)
}
