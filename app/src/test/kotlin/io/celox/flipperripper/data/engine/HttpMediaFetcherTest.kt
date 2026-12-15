package io.celox.flipperripper.data.engine

import com.google.common.truth.Truth.assertThat
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HttpMediaFetcherTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = MockWebServer()
    private val fetcher = HttpMediaFetcher(upgradeCleartext = false)

    @Before fun start() = server.start()

    @After fun stop() = server.shutdown()

    private fun fetch(path: String, resume: Boolean = false, cancelAt: Long = Long.MAX_VALUE) =
        fetcher.fetch(
            url = server.url(path).toString(),
            headers = mapOf("Referer" to "", "User-Agent" to "test"),
            dir = tmp.root,
            baseName = "item",
            resume = resume,
            isCancelled = { java.io.File(tmp.root, "item.part").length() >= cancelAt },
        ) { _, _ -> }

    @Test
    fun `the content type names the extension, not the url`() {
        server.enqueue(MockResponse().setHeader("Content-Type", "image/png").setBody("PNGDATA"))
        val fetched = fetch("/photo")
        assertThat(fetched.extension).isEqualTo("png")
        assertThat(fetched.file.name).isEqualTo("item.png")
        assertThat(fetched.file.readText()).isEqualTo("PNGDATA")
        assertThat(java.io.File(tmp.root, "item.part").exists()).isFalse()
        // A blank header is not sent at all — an empty Referer is not "no Referer".
        assertThat(server.takeRequest().getHeader("Referer")).isNull()
    }

    @Test
    fun `without a media content type the url's extension decides`() {
        server.enqueue(MockResponse().setHeader("Content-Type", "application/octet-stream").setBody("x"))
        assertThat(fetch("/a/clip.webm?sig=1").extension).isEqualTo("webm")
    }

    @Test
    fun `a web page is refused, not saved`() {
        server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setBody("<html>"))
        assertThrows(NotMediaException::class.java) { fetch("/page") }
    }

    @Test
    fun `an http error says which status and host`() {
        server.enqueue(MockResponse().setResponseCode(403))
        val e = assertThrows(java.io.IOException::class.java) { fetch("/x.jpg") }
        assertThat(e.message).contains("HTTP 403")
    }

    @Test
    fun `resume asks for the rest and appends it when the server agrees`() {
        java.io.File(tmp.root, "item.part").writeText("0123")
        server.enqueue(
            MockResponse().setResponseCode(206).setHeader("Content-Type", "video/mp4").setBody(Buffer().writeUtf8("4567")),
        )
        val fetched = fetch("/v", resume = true)
        assertThat(server.takeRequest().getHeader("Range")).isEqualTo("bytes=4-")
        assertThat(fetched.file.readText()).isEqualTo("01234567")
    }

    @Test
    fun `a server that ignores the range sends the whole file, which replaces the partial one`() {
        java.io.File(tmp.root, "item.part").writeText("0123")
        server.enqueue(MockResponse().setHeader("Content-Type", "video/mp4").setBody("01234567"))
        assertThat(fetch("/v", resume = true).file.readText()).isEqualTo("01234567")
    }

    @Test
    fun `a fresh run ignores a leftover partial file`() {
        java.io.File(tmp.root, "item.part").writeText("stale")
        server.enqueue(MockResponse().setHeader("Content-Type", "video/mp4").setBody("new"))
        assertThat(fetch("/v").file.readText()).isEqualTo("new")
        assertThat(server.takeRequest().getHeader("Range")).isNull()
    }

    @Test
    fun `a cancelled transfer keeps its partial file for a resume`() {
        server.enqueue(MockResponse().setHeader("Content-Type", "video/mp4").setBody("x".repeat(300_000)))
        val fetched = fetch("/v", cancelAt = 1)
        assertThat(fetched.extension).isEqualTo("part")
        assertThat(fetched.file.exists()).isTrue()
    }

    @Test
    fun `cleartext links are fetched over tls, android refuses http`() {
        assertThat(HttpMediaFetcher.secure("http://i.imgur.com/48ACD.png")).isEqualTo("https://i.imgur.com/48ACD.png")
        assertThat(HttpMediaFetcher.secure("HTTP://a.example/x.jpg")).isEqualTo("https://a.example/x.jpg")
        assertThat(HttpMediaFetcher.secure("https://a.example/x.jpg")).isEqualTo("https://a.example/x.jpg")
    }

    @Test
    fun `a cookie follows a redirect on the same host, never to another one`() {
        val other = MockWebServer().apply { start() }
        try {
            // localhost -> 127.0.0.1: the same machine, but a different host name, as a CDN handing
            // off to a foreign host would be.
            val elsewhere = other.url("/final.jpg").toString().replace("localhost", "127.0.0.1")
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/hop"))
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", elsewhere))
            other.enqueue(MockResponse().setHeader("Content-Type", "image/jpeg").setBody("JPG"))
            val url = server.url("/start").toString().replace("127.0.0.1", "localhost")
            fetcher.fetch(url, mapOf("Cookie" to "sessionid=secret"), tmp.root, "item", false, { false }) { _, _ -> }
            assertThat(server.takeRequest().getHeader("Cookie")).isEqualTo("sessionid=secret")
            assertThat(server.takeRequest().getHeader("Cookie")).isEqualTo("sessionid=secret")
            assertThat(other.takeRequest().getHeader("Cookie")).isNull()
        } finally {
            other.shutdown()
        }
    }
}
