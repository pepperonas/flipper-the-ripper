package io.celox.flipperripper.data.engine

import com.google.common.truth.Truth.assertThat
import io.celox.flipperripper.domain.model.DownloadMode
import io.celox.flipperripper.domain.model.EngineResult
import io.celox.flipperripper.domain.model.Platform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Test

class DirectFileEngineTest {
    private val engine = DirectFileEngine(Dispatchers.Unconfined)

    @Test
    fun `the title is the file's own name`() {
        assertThat(DirectFileEngine.titleFromUrl("http://i.imgur.com/48ACD.png")).isEqualTo("48ACD")
        assertThat(DirectFileEngine.titleFromUrl("https://cdn.example/a/My%20clip.mp4?x=1")).isEqualTo("My%20clip")
        assertThat(DirectFileEngine.titleFromUrl("https://example.com/")).isEqualTo("example.com")
    }

    @Test
    fun `a picture link resolves without a request and is its own thumbnail`() =
        runTest {
            val info = (engine.fetchInfo("http://i.imgur.com/48ACD.png", DownloadMode.VIDEO) as EngineResult.Success).value
            assertThat(info.platform).isEqualTo(Platform.WEB)
            assertThat(info.title).isEqualTo("48ACD")
            assertThat(info.thumbnailUrl).isEqualTo("http://i.imgur.com/48ACD.png")
        }

    @Test
    fun `a video link has no picture to show and a page is not a file`() =
        runTest {
            val video = (engine.fetchInfo("https://example.com/clip.mp4", DownloadMode.VIDEO) as EngineResult.Success).value
            assertThat(video.thumbnailUrl).isNull()
            assertThat(engine.fetchInfo("https://example.com/watch", DownloadMode.VIDEO))
                .isInstanceOf(EngineResult.Failure::class.java)
        }
}
