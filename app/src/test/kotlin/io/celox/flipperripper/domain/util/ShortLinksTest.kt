package io.celox.flipperripper.domain.util

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ShortLinksTest {
    /** Where `share.google/9rdrEzC9sjiHm0AXV` landed on 2026-12-15 (shortened, parameters as served). */
    private val imagesResult =
        "https://www.google.com/imgres?imgurl=http://i.imgur.com/48ACD.png&tbnid=IWnm7wwejnRE7M&vet=1" +
            "&imgrefurl=https://www.reddit.com/r/humor/comments/nug8c/i_was_trying/&docid=xPZ&w=500&h=409"

    @Test
    fun `a google images result unwraps to the picture itself`() {
        assertThat(ShortLinks.unwrapGoogle(imagesResult)).isEqualTo("http://i.imgur.com/48ACD.png")
    }

    @Test
    fun `percent-encoded targets are decoded`() {
        val encoded = "https://www.google.de/imgres?imgurl=https%3A%2F%2Fexample.com%2Fa%20b.jpg&w=1"
        assertThat(ShortLinks.unwrapGoogle(encoded)).isEqualTo("https://example.com/a b.jpg")
        assertThat(ShortLinks.unwrapGoogle("https://www.google.com/url?q=https://youtu.be/x&sa=D"))
            .isEqualTo("https://youtu.be/x")
    }

    @Test
    fun `anything else is left alone`() {
        listOf(
            "https://www.google.com/search?q=dogs",
            "https://www.youtube.com/watch?v=x",
            // Not Google — a lookalike must not be unwrapped.
            "https://google.com.evil.example/imgres?imgurl=https://evil/x.jpg",
            // A target that is not an http link is not followed.
            "https://www.google.com/url?q=javascript:alert(1)",
        ).forEach { assertThat(ShortLinks.unwrapGoogle(it)).isEqualTo(it) }
    }

    @Test
    fun `known shorteners are redirectors, ordinary sites are not`() {
        assertThat(ShortLinks.isRedirector("https://share.google/9rdrEzC9sjiHm0AXV")).isTrue()
        assertThat(ShortLinks.isRedirector("https://search.app/abc")).isTrue()
        assertThat(ShortLinks.isRedirector("https://bit.ly/x")).isTrue()
        assertThat(ShortLinks.isRedirector("https://www.youtube.com/watch?v=x")).isFalse()
        assertThat(ShortLinks.isRedirector("https://notbit.ly.example/x")).isFalse()
    }
}
