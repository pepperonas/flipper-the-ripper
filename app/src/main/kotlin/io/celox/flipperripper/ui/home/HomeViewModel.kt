package io.celox.flipperripper.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.celox.flipperripper.BuildConfig
import io.celox.flipperripper.data.engine.InstagramSession
import io.celox.flipperripper.data.update.AppUpdateInstaller
import io.celox.flipperripper.domain.model.DownloadRequest
import io.celox.flipperripper.domain.model.EngineResult
import io.celox.flipperripper.domain.model.FormatSelection
import io.celox.flipperripper.domain.model.Platform
import io.celox.flipperripper.domain.model.QualityChoice
import io.celox.flipperripper.domain.model.UpdateInstallState
import io.celox.flipperripper.domain.repository.SettingsRepository
import io.celox.flipperripper.domain.usecase.ExpandLinkUseCase
import io.celox.flipperripper.domain.usecase.ObserveEngineReadyUseCase
import io.celox.flipperripper.domain.usecase.PeekClipboardUrlUseCase
import io.celox.flipperripper.domain.usecase.ResolveUrlUseCase
import io.celox.flipperripper.domain.usecase.ResolveVideoInfoUseCase
import io.celox.flipperripper.domain.usecase.StartDownloadUseCase
import io.celox.flipperripper.domain.util.AppVersions
import io.celox.flipperripper.domain.util.DonationPrompt
import io.celox.flipperripper.domain.util.ParsedUrl
import io.celox.flipperripper.domain.util.UrlParser
import io.celox.flipperripper.ui.AppNavTarget
import io.celox.flipperripper.ui.AppNavigator
import io.celox.flipperripper.ui.ShareLinkHandler
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HomeViewModel
@Inject
constructor(
    private val resolveUrl: ResolveUrlUseCase,
    private val expandLink: ExpandLinkUseCase,
    private val resolveVideoInfo: ResolveVideoInfoUseCase,
    private val startDownload: StartDownloadUseCase,
    private val peekClipboardUrl: PeekClipboardUrlUseCase,
    observeEngineReady: ObserveEngineReadyUseCase,
    private val settingsRepository: SettingsRepository,
    private val shareLinkHandler: ShareLinkHandler,
    private val appNavigator: AppNavigator,
    private val instagramSession: InstagramSession,
    private val updateInstaller: AppUpdateInstaller,
) : ViewModel() {
    private val _state = MutableStateFlow(HomeUiState())
    val state = _state.asStateFlow()

    private val _events = Channel<HomeEvent>(Channel.BUFFERED)
    val events: Flow<HomeEvent> = _events.receiveAsFlow()

    init {
        instagramSession.refresh()
        viewModelScope.launch {
            instagramSession.loggedIn.collect { signedIn ->
                val offered = _state.value.offerInstagramSignIn
                _state.update { it.copy(instagramSignedIn = signedIn) }
                // Back from the sign-in wizard with a session: try the link again, so the user does
                // not have to press Load info a second time for what they came for.
                if (signedIn && offered) resolve()
            }
        }
        viewModelScope.launch {
            observeEngineReady().collect { ready -> _state.update { it.copy(engineReady = ready) } }
        }
        viewModelScope.launch {
            settingsRepository.preferences.collect { prefs ->
                _state.update {
                    it.copy(
                        defaultQuality = prefs.defaultQuality,
                        // Only when the user has not picked for this download yet: overwriting a
                        // deliberate choice because the stored default arrived a moment later is
                        // exactly the kind of surprise the picker exists to avoid.
                        quality = if (it.quality == it.defaultQuality) prefs.defaultQuality else it.quality,
                        clipboardDetectionEnabled = prefs.clipboardDetection,
                    )
                }
            }
        }
        viewModelScope.launch {
            // Only the *prefill* case reaches Home: a share that auto-downloads is handled by
            // ShareLinkHandler on the application scope, because this ViewModel does not exist
            // unless Home happens to be composed (see ShareLinkHandler for what that cost).
            shareLinkHandler.prefilledLink.collect { link ->
                if (link != null) {
                    shareLinkHandler.consumePrefilledLink()
                    onUrlChange(link)
                    resolve()
                }
            }
        }
        viewModelScope.launch {
            combine(
                settingsRepository.knownAppUpdate,
                settingsRepository.dismissedUpdateVersion,
                updateInstaller.state,
            ) { known, dismissed, install ->
                // A running install (e.g. started from the notification) shows even if the card was
                // dismissed earlier — otherwise its progress and questions would be invisible.
                val notice =
                    if (install is UpdateInstallState.Idle) {
                        AppVersions.visibleUpdate(BuildConfig.VERSION_NAME, known, dismissed)
                    } else {
                        AppVersions.visibleUpdate(BuildConfig.VERSION_NAME, known, null)
                    }
                notice to install
            }.collect { (notice, install) -> _state.update { it.copy(updateNotice = notice, updateInstall = install) } }
        }
        viewModelScope.launch {
            combine(settingsRepository.completedDownloads, settingsRepository.donationPromptDone) { count, done ->
                DonationPrompt.shouldShow(count, done)
            }.collect { show -> _state.update { it.copy(donationPrompt = show) } }
        }
    }

    /** Answers the donation card — donated or dismissed, it does not come back. */
    fun answerDonationPrompt() {
        _state.update { it.copy(donationPrompt = false) }
        viewModelScope.launch { settingsRepository.setDonationPromptDone() }
    }

    /** Downloads, verifies and installs the newest release inside the app. */
    fun installUpdate() = updateInstaller.start(BuildConfig.VERSION_NAME)

    /** Back from Android's "Install unknown apps" screen: continue if it was switched on. */
    fun onUpdatePermissionMaybeGranted() = updateInstaller.onPermissionMaybeGranted()

    fun dismissUpdateFailure() = updateInstaller.dismissFailure()

    fun dismissUpdateNotice() {
        val version = _state.value.updateNotice?.version ?: return
        viewModelScope.launch { settingsRepository.setDismissedUpdateVersion(version) }
    }

    fun onUrlChange(text: String) {
        _state.update {
            it.copy(
                urlInput = text,
                detectedPlatform = UrlParser.detectPlatform(text),
                videoInfo = null,
                errorMessage = null,
                errorKind = null,
            )
        }
    }

    fun onPaste(pasted: String?) {
        val parsed = resolveUrl(pasted)
        if (parsed != null) {
            onUrlChange(parsed.url)
        } else if (!pasted.isNullOrBlank()) {
            onUrlChange(pasted.trim())
        }
    }

    /**
     * Called from a `LaunchedEffect` on first composition. That coroutine runs on the main dispatcher,
     * so the clipboard read has to be dispatched away from it — reading the clipboard is a binder call
     * into the system service and used to freeze the UI right after opening.
     */
    fun checkClipboard(prefEnabled: Boolean) {
        if (!prefEnabled) return
        viewModelScope.launch {
            val suggestion = peekClipboardUrl() ?: return@launch
            if (suggestion.url != _state.value.urlInput) {
                _state.update { it.copy(clipboardSuggestion = suggestion) }
            }
        }
    }

    fun acceptClipboardSuggestion() {
        val suggestion = _state.value.clipboardSuggestion ?: return
        _state.update { it.copy(clipboardSuggestion = null) }
        onUrlChange(suggestion.url)
        resolve()
    }

    fun dismissClipboardSuggestion() {
        _state.update { it.copy(clipboardSuggestion = null) }
    }

    fun resolve() {
        val input = _state.value.urlInput.trim()
        val platform = UrlParser.detectPlatform(input)
        if (platform == null) {
            _state.update { it.copy(errorMessage = NOT_A_LINK, errorKind = null) }
            return
        }
        _state.update { it.copy(isResolving = true, errorMessage = null, errorKind = null, videoInfo = null) }
        viewModelScope.launch {
            val url = expandedInput(input, platform)
            when (val result = resolveVideoInfo(url, FormatSelection.mode(_state.value.quality))) {
                is EngineResult.Success ->
                    _state.update {
                        // Resolving can take a tier away: 720p was a perfectly good choice until the
                        // platform said this video only goes to 240p. Leaving it selected would put a
                        // greyed-out label under the button and download something else — measured on
                        // the device, the summary line said "720p" for a 240p video.
                        val resolved = it.copy(isResolving = false, videoInfo = result.value)
                        if (resolved.quality in resolved.availableQualities) {
                            resolved
                        } else {
                            resolved.copy(quality = QualityChoice.BEST)
                        }
                    }
                is EngineResult.Failure ->
                    _state.update {
                        it.copy(isResolving = false, errorMessage = result.error.message, errorKind = result.error.kind)
                    }
            }
        }
    }

    /**
     * Enqueues the download for [mode] and shows it running.
     *
     * Every started download ends on History, whether the Download button or a shared link
     * started it. 1.8.3 briefly kept a shared link on Home with a snackbar instead — and what the
     * user then saw was an empty form and a message that was gone in four seconds: "I just see the
     * start screen". A download the user cannot see is a download that may or may not be
     * happening. The History card, queued or running with its progress wave at the top of the
     * list, is the only evidence that answers that; so that is where a share lands.
     */
    fun setQuality(choice: QualityChoice) = _state.update { it.copy(quality = choice) }

    /**
     * The input with a short link replaced by where it leads, written back into the form: the field
     * and the badge then show the real site (`share.google/…` → the YouTube video it points at).
     */
    private suspend fun expandedInput(input: String, platform: Platform): String {
        val expanded = expandLink(ParsedUrl(input, platform))
        if (expanded.url != input && _state.value.urlInput.trim() == input) {
            _state.update { it.copy(urlInput = expanded.url, detectedPlatform = expanded.platform) }
        }
        return expanded.url
    }

    fun download() {
        val state = _state.value
        val detected = state.detectedPlatform ?: return
        viewModelScope.launch {
            val url = expandedInput(state.urlInput.trim(), detected)
            val platform = _state.value.detectedPlatform ?: detected
            val request =
                DownloadRequest(
                    url = url,
                    platform = platform,
                    quality = state.quality,
                    title = state.videoInfo?.title,
                    thumbnailUrl = state.videoInfo?.thumbnailUrl,
                )
            when (val result = startDownload(request)) {
                is EngineResult.Success -> {
                    _state.update {
                        HomeUiState(
                            engineReady = it.engineReady,
                            defaultQuality = it.defaultQuality,
                            quality = it.defaultQuality,
                        )
                    }
                    // Through the app-level navigator, not a Home-screen event: a share arrives with
                    // whatever tab was last open, and Home may not be composed at all.
                    appNavigator.navigateTo(AppNavTarget.HISTORY)
                }
                is EngineResult.Failure ->
                    _state.update { it.copy(errorMessage = result.error.message, errorKind = result.error.kind) }
            }
        }
    }

    private companion object {
        const val NOT_A_LINK = "Paste a link that starts with http:// or https://."
    }
}
