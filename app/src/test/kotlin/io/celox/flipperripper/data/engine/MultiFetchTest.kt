package io.celox.flipperripper.data.engine

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MultiFetchTest {
    @Test
    fun `items of one post share one progress bar`() {
        assertThat(MultiFetch.overallPercent(0, 4, 0f)).isEqualTo(0f)
        assertThat(MultiFetch.overallPercent(0, 4, 1f)).isEqualTo(25f)
        assertThat(MultiFetch.overallPercent(2, 4, 0.5f)).isEqualTo(62.5f)
        assertThat(MultiFetch.overallPercent(3, 4, 1f)).isEqualTo(100f)
        // A single item is just its own progress; nonsense input stays in range.
        assertThat(MultiFetch.overallPercent(0, 1, 0.3f)).isWithin(0.001f).of(30f)
        assertThat(MultiFetch.overallPercent(5, 0, 2f)).isEqualTo(100f)
    }

    @Test
    fun `item names stay apart and stable`() {
        assertThat(MultiFetch.itemName("Post", 0)).isEqualTo("Post")
        assertThat(MultiFetch.itemName("Post", 1)).isEqualTo("Post 2")
        assertThat(MultiFetch.itemName("Post", 9)).isEqualTo("Post 10")
    }
}
