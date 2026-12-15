package io.celox.flipperripper.domain.util

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MediaFilesTest {
    @Test
    fun `kinds follow the extension, case-insensitively`() {
        assertThat(MediaFiles.kindOf("mp4")).isEqualTo(MediaKind.VIDEO)
        assertThat(MediaFiles.kindOf("WEBM")).isEqualTo(MediaKind.VIDEO)
        assertThat(MediaFiles.kindOf(".m4a")).isEqualTo(MediaKind.AUDIO)
        assertThat(MediaFiles.kindOf("opus")).isEqualTo(MediaKind.AUDIO)
        assertThat(MediaFiles.kindOf("jpeg")).isEqualTo(MediaKind.IMAGE)
        assertThat(MediaFiles.kindOf("png")).isEqualTo(MediaKind.IMAGE)
        assertThat(MediaFiles.kindOf("html")).isNull()
        assertThat(MediaFiles.kindOf("part")).isNull()
        assertThat(MediaFiles.kindOf(null)).isNull()
    }

    @Test
    fun `mime types are the real ones, not one guess for everything`() {
        assertThat(MediaFiles.mimeOf("jpg")).isEqualTo("image/jpeg")
        assertThat(MediaFiles.mimeOf("webm")).isEqualTo("video/webm")
        assertThat(MediaFiles.mimeOf("mp3")).isEqualTo("audio/mpeg")
        assertThat(MediaFiles.mimeOf("txt")).isNull()
    }

    @Test
    fun `a url ending in a media extension is a direct file, query or not`() {
        assertThat(MediaFiles.extensionOfUrl("http://i.imgur.com/48ACD.png")).isEqualTo("png")
        assertThat(MediaFiles.extensionOfUrl("https://cdn.example/v/clip.MP4?sig=1#t=3")).isEqualTo("mp4")
        assertThat(MediaFiles.isDirectMediaUrl("https://example.com/a/b.jpeg")).isTrue()
        // A dot in the host or a page with an extension is not a media file.
        assertThat(MediaFiles.isDirectMediaUrl("https://www.youtube.com/watch?v=x")).isFalse()
        assertThat(MediaFiles.isDirectMediaUrl("https://example.com/index.html")).isFalse()
        assertThat(MediaFiles.isDirectMediaUrl("https://example.com")).isFalse()
        assertThat(MediaFiles.isDirectMediaUrl("https://example.com/?file=a.mp4")).isFalse()
    }

    @Test
    fun `content types map to an extension, parameters ignored`() {
        assertThat(MediaFiles.extensionForMime("image/jpeg")).isEqualTo("jpg")
        assertThat(MediaFiles.extensionForMime("video/mp4; codecs=avc1")).isEqualTo("mp4")
        assertThat(MediaFiles.extensionForMime("audio/mp4")).isEqualTo("m4a")
        assertThat(MediaFiles.extensionForMime("IMAGE/PNG")).isEqualTo("png")
        assertThat(MediaFiles.extensionForMime("text/html; charset=utf-8")).isNull()
        assertThat(MediaFiles.extensionForMime(null)).isNull()
    }

    @Test
    fun `a file name's extension`() {
        assertThat(MediaFiles.extensionOfName("Me at the zoo.mp4")).isEqualTo("mp4")
        assertThat(MediaFiles.extensionOfName("a.b.JPG")).isEqualTo("jpg")
        assertThat(MediaFiles.extensionOfName("noext")).isNull()
        assertThat(MediaFiles.extensionOfName(null)).isNull()
    }
}
