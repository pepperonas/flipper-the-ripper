package io.celox.flipperripper.domain.util

/**
 * When the app asks for a donation: once, after it has proven useful.
 *
 * A settings entry alone is barely ever found, and a card on every launch would be nagging. So the
 * card shows a single time, after [THRESHOLD] saved downloads, and whichever button is pressed
 * closes it for good.
 */
object DonationPrompt {
    const val THRESHOLD = 20

    fun shouldShow(completedDownloads: Int, done: Boolean): Boolean = !done && completedDownloads >= THRESHOLD
}
