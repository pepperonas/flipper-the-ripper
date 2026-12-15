package io.celox.flipperripper.data.engine

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class XSyndicationTest {
    /** The real answer for a photo post (2026-12-15), cut down to the fields that matter. */
    private val photoPost =
        """{"__typename":"Tweet","text":"If only Bradley's arm was longer. Best photo ever. #oscars http://t.co/C9U5NOtGap",""" +
            """"user":{"screen_name":"TheEllenShow"},"mediaDetails":[{"type":"photo",""" +
            """"media_url_https":"https://pbs.twimg.com/media/BhxWutnCEAAtEQ6.jpg",""" +
            """"expanded_url":"https://x.com/TheEllenShow/status/440322224407314432/photo/1"}]}"""

    @Test
    fun `the status id comes from any post url form`() {
        assertThat(XSyndication.statusId("https://x.com/TheEllenShow/status/440322224407314432")).isEqualTo("440322224407314432")
        assertThat(XSyndication.statusId("https://twitter.com/i/status/440322224407314432?s=20")).isEqualTo("440322224407314432")
        assertThat(XSyndication.statusId("https://x.com/a/status/440322224407314432/photo/1")).isEqualTo("440322224407314432")
        assertThat(XSyndication.statusId("https://x.com/TheEllenShow")).isNull()
    }

    @Test
    fun `a photo post yields the original-size picture and a title without the t_co link`() {
        val post = XSyndication.parse(photoPost)!!
        assertThat(post.mediaUrls).containsExactly("https://pbs.twimg.com/media/BhxWutnCEAAtEQ6.jpg?name=orig")
        assertThat(post.title).isEqualTo("If only Bradley's arm was longer. Best photo ever. #oscars")
        assertThat(post.thumbnailUrl).isEqualTo("https://pbs.twimg.com/media/BhxWutnCEAAtEQ6.jpg")
    }

    @Test
    fun `a video takes the highest-bitrate mp4, never the hls playlist`() {
        val body =
            """{"text":"","user":{"screen_name":"a"},"mediaDetails":[
              {"type":"photo","media_url_https":"https://pbs.twimg.com/media/A.jpg"},
              {"type":"video","media_url_https":"https://pbs.twimg.com/thumb/B.jpg","video_info":{"variants":[
                {"content_type":"application/x-mpegURL","url":"https://video.twimg.com/x.m3u8"},
                {"content_type":"video/mp4","bitrate":256000,"url":"https://video.twimg.com/low.mp4"},
                {"content_type":"video/mp4","bitrate":2176000,"url":"https://video.twimg.com/high.mp4"}]}}]}"""
        val post = XSyndication.parse(body)!!
        assertThat(post.mediaUrls)
            .containsExactly("https://pbs.twimg.com/media/A.jpg?name=orig", "https://video.twimg.com/high.mp4")
            .inOrder()
        // No text: the author names it.
        assertThat(post.title).isEqualTo("Post by @a")
    }

    @Test
    fun `no media, a deleted post or garbage is nothing to save`() {
        assertThat(XSyndication.parse("""{"text":"just words","mediaDetails":[]}""")).isNull()
        assertThat(XSyndication.parse("""{"__typename":"TweetTombstone"}""")).isNull()
        assertThat(XSyndication.parse("<html>")).isNull()
        assertThat(XSyndication.parse("")).isNull()
    }
}
