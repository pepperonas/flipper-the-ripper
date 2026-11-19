package io.celox.flipperripper.domain.repository

import io.celox.flipperripper.domain.model.AppUpdate
import io.celox.flipperripper.domain.model.QualityChoice
import io.celox.flipperripper.domain.model.ThemeMode
import io.celox.flipperripper.domain.model.UserPreferences
import kotlinx.coroutines.flow.Flow

/**
 * Persists and observes user preferences.
 *
 * One setter per preference by design — bundling them to satisfy a function count would only make
 * every caller pass values it does not change.
 */
@Suppress("TooManyFunctions")
interface SettingsRepository {
    val preferences: Flow<UserPreferences>

    suspend fun setThemeMode(mode: ThemeMode)

    suspend fun setDynamicColor(enabled: Boolean)

    suspend fun setAutoDownloadOnShare(enabled: Boolean)

    suspend fun setDefaultQuality(quality: QualityChoice)

    suspend fun setClipboardDetection(enabled: Boolean)

    suspend fun setUpdateNotifications(enabled: Boolean)

    /** Epoch millis of the last successful yt-dlp engine update (0 if never). */
    val lastEngineUpdateMs: Flow<Long>

    suspend fun setLastEngineUpdateMs(epochMs: Long)

    /** Epoch millis of the last app-release check against GitHub (0 if never). */
    val lastAppUpdateCheckMs: Flow<Long>

    suspend fun setLastAppUpdateCheckMs(epochMs: Long)

    /** The newest published release seen on GitHub, kept so the notice survives restarts. */
    val knownAppUpdate: Flow<AppUpdate?>

    suspend fun setKnownAppUpdate(update: AppUpdate)

    /** Version tag the user dismissed the update notice for (re-shown for anything newer). */
    val dismissedUpdateVersion: Flow<String?>

    suspend fun setDismissedUpdateVersion(version: String)

    /** Version tag a release notification was already posted for — one notification per release. */
    val notifiedUpdateVersion: Flow<String?>

    suspend fun setNotifiedUpdateVersion(version: String)

    /** Downloads that finished and were saved, counted for good — clearing the history keeps it. */
    val completedDownloads: Flow<Int>

    suspend fun incrementCompletedDownloads()

    /** The one-time donation card was answered (donated or dismissed); it never comes back. */
    val donationPromptDone: Flow<Boolean>

    suspend fun setDonationPromptDone()
}
