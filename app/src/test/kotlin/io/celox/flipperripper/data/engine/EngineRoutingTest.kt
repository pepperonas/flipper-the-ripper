package io.celox.flipperripper.data.engine

import com.google.common.truth.Truth.assertThat
import io.celox.flipperripper.domain.model.Platform
import org.junit.Test

/**
 * The routing decides which engine handles which platform, and in what fallback order. It is the whole
 * point of "works reliably without choosing a source by hand", so the order per platform is pinned.
 */
class EngineRoutingTest {
    @Test
    fun `youtube runs on device, never server-first`() {
        // YouTube blocks the server's datacenter IP, so on-device must lead.
        assertThat(EngineRouting.order(Platform.YOUTUBE, serverConfigured = false, preferServer = false))
            .containsExactly(EngineKind.ON_DEVICE)
        assertThat(EngineRouting.order(Platform.YOUTUBE, serverConfigured = true, preferServer = false))
            .containsExactly(EngineKind.ON_DEVICE, EngineKind.SERVER)
            .inOrder()
    }

    @Test
    fun `instagram runs through the webview first`() {
        // The yt-dlp bundle cannot do Instagram at all; the WebView is the only on-device path.
        assertThat(EngineRouting.order(Platform.INSTAGRAM, serverConfigured = false, preferServer = false))
            .containsExactly(EngineKind.WEB_VIEW)
        assertThat(EngineRouting.order(Platform.INSTAGRAM, serverConfigured = true, preferServer = false))
            .containsExactly(EngineKind.WEB_VIEW, EngineKind.SERVER)
            .inOrder()
    }

    @Test
    fun `tiktok runs through the webview first`() {
        assertThat(EngineRouting.order(Platform.TIKTOK, serverConfigured = true, preferServer = false))
            .containsExactly(EngineKind.WEB_VIEW, EngineKind.SERVER)
            .inOrder()
    }

    @Test
    fun `facebook runs through the webview first`() {
        assertThat(EngineRouting.order(Platform.FACEBOOK, serverConfigured = false, preferServer = false))
            .containsExactly(EngineKind.WEB_VIEW)
        assertThat(EngineRouting.order(Platform.FACEBOOK, serverConfigured = true, preferServer = false))
            .containsExactly(EngineKind.WEB_VIEW, EngineKind.SERVER)
            .inOrder()
    }

    @Test
    fun `x and dailymotion run on the device through yt-dlp`() {
        // Both are served by yt-dlp's guest APIs (X: guest token + GraphQL; Dailymotion: public HLS) —
        // no browser fingerprint check, no JS challenge — so the bundled yt-dlp is the primary.
        assertThat(EngineRouting.order(Platform.DAILYMOTION, serverConfigured = false, preferServer = false))
            .containsExactly(EngineKind.ON_DEVICE)
        assertThat(EngineRouting.order(Platform.DAILYMOTION, serverConfigured = true, preferServer = false))
            .containsExactly(EngineKind.ON_DEVICE, EngineKind.SERVER)
            .inOrder()
        // X: the embed endpoint first — photos and the same MP4 yt-dlp picks, without Python; yt-dlp
        // remains for what it does not serve, the server last.
        assertThat(EngineRouting.order(Platform.X, serverConfigured = true, preferServer = false))
            .containsExactly(EngineKind.X_POST, EngineKind.ON_DEVICE, EngineKind.SERVER)
            .inOrder()
    }

    @Test
    fun `any other site goes to yt-dlp, then tries the link as a plain file`() {
        assertThat(EngineRouting.order(Platform.WEB, serverConfigured = false, preferServer = false))
            .containsExactly(EngineKind.ON_DEVICE, EngineKind.DIRECT)
            .inOrder()
        assertThat(EngineRouting.order(Platform.WEB, serverConfigured = true, preferServer = true))
            .containsExactly(EngineKind.SERVER, EngineKind.ON_DEVICE, EngineKind.DIRECT)
            .inOrder()
    }

    @Test
    fun `a link that is a media file is fetched directly, on any site, server or not`() {
        Platform.entries.forEach { platform ->
            assertThat(EngineRouting.order(platform, serverConfigured = true, preferServer = true, directFile = true))
                .containsExactly(EngineKind.DIRECT)
        }
    }

    @Test
    fun `usesYtDlp means yt-dlp is one of the on-device routes`() {
        Platform.entries.forEach { platform ->
            val local = EngineRouting.order(platform, serverConfigured = false, preferServer = false)
            assertThat(EngineRouting.usesYtDlp(platform)).isEqualTo(EngineKind.ON_DEVICE in local)
        }
        assertThat(EngineRouting.usesYtDlp(Platform.X)).isTrue()
        assertThat(EngineRouting.usesYtDlp(Platform.INSTAGRAM)).isFalse()
    }

    @Test
    fun `an explicit server preference puts the server first, primary as fallback`() {
        assertThat(EngineRouting.order(Platform.YOUTUBE, serverConfigured = true, preferServer = true))
            .containsExactly(EngineKind.SERVER, EngineKind.ON_DEVICE)
            .inOrder()
        assertThat(EngineRouting.order(Platform.INSTAGRAM, serverConfigured = true, preferServer = true))
            .containsExactly(EngineKind.SERVER, EngineKind.WEB_VIEW)
            .inOrder()
    }

    @Test
    fun `without a server only on-device engines are tried`() {
        Platform.entries.forEach { platform ->
            val order = EngineRouting.order(platform, serverConfigured = false, preferServer = false)
            assertThat(order).isEqualTo(EngineRouting.onDevice(platform))
            assertThat(order).doesNotContain(EngineKind.SERVER)
        }
        // Only X and Web have a second on-device route; the rest keep exactly one.
        Platform.entries.filter { it != Platform.X && it != Platform.WEB }.forEach {
            assertThat(EngineRouting.onDevice(it)).hasSize(1)
        }
    }
}
