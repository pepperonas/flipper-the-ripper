package io.celox.flipperripper.domain.usecase

import com.google.common.truth.Truth.assertThat
import io.celox.flipperripper.domain.model.Platform
import io.celox.flipperripper.domain.util.ParsedUrl
import io.celox.flipperripper.testing.FakeLinkRepository
import kotlinx.coroutines.test.runTest
import org.junit.Test

class ExpandLinkUseCaseTest {
    private val links = FakeLinkRepository()
    private val expand = ExpandLinkUseCase(links)

    @Test
    fun `a short link takes on the platform of where it leads`() =
        runTest {
            links.targets["https://share.google/abc"] = "https://youtu.be/dQw4w9WgXcQ"
            assertThat(expand(ParsedUrl("https://share.google/abc", Platform.WEB)))
                .isEqualTo(ParsedUrl("https://youtu.be/dQw4w9WgXcQ", Platform.YOUTUBE))
        }

    @Test
    fun `an unchanged or unusable target keeps the original`() =
        runTest {
            val parsed = ParsedUrl("https://share.google/abc", Platform.WEB)
            assertThat(expand(parsed)).isSameInstanceAs(parsed)
            links.targets["https://share.google/abc"] = "not a link"
            assertThat(expand(parsed)).isEqualTo(parsed)
        }
}
