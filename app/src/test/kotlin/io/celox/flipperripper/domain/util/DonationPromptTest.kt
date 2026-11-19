package io.celox.flipperripper.domain.util

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class DonationPromptTest {
    @Test
    fun `stays hidden until the app has proven useful`() {
        assertThat(DonationPrompt.shouldShow(0, done = false)).isFalse()
        assertThat(DonationPrompt.shouldShow(DonationPrompt.THRESHOLD - 1, done = false)).isFalse()
    }

    @Test
    fun `shows once the threshold is reached`() {
        assertThat(DonationPrompt.shouldShow(DonationPrompt.THRESHOLD, done = false)).isTrue()
        assertThat(DonationPrompt.shouldShow(DonationPrompt.THRESHOLD + 50, done = false)).isTrue()
    }

    @Test
    fun `never comes back once answered`() {
        assertThat(DonationPrompt.shouldShow(DonationPrompt.THRESHOLD, done = true)).isFalse()
        assertThat(DonationPrompt.shouldShow(10_000, done = true)).isFalse()
    }
}
