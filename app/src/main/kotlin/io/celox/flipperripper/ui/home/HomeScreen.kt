package io.celox.flipperripper.ui.home

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.core.content.getSystemService
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import io.celox.flipperripper.R
import io.celox.flipperripper.data.update.AppUpdateChecker
import io.celox.flipperripper.domain.model.UpdateFailure
import io.celox.flipperripper.domain.model.UpdateInstallState
import io.celox.flipperripper.domain.util.DonationPrompt
import io.celox.flipperripper.ui.components.AppMark
import io.celox.flipperripper.ui.components.ExpressiveLoadingIndicator
import io.celox.flipperripper.ui.components.PlatformBadge
import io.celox.flipperripper.ui.components.springPressed
import io.celox.flipperripper.ui.motion.fadeRiseIn
import io.celox.flipperripper.ui.settings.AboutLinks
import io.celox.flipperripper.ui.theme.FieldShape
import io.celox.flipperripper.ui.theme.Sizes
import io.celox.flipperripper.ui.theme.Spacing
import io.celox.flipperripper.ui.util.ObserveAsEvents
import io.celox.flipperripper.ui.util.openUrl

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onSignInToInstagram: () -> Unit = {}, viewModel: HomeViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Back from Android's "Install unknown apps" screen: the in-app update continues by itself.
    LifecycleResumeEffect(Unit) {
        viewModel.onUpdatePermissionMaybeGranted()
        onPauseOrDispose { }
    }
    val snackbarHostState = remember { SnackbarHostState() }
    var showOptions by rememberSaveable { mutableStateOf(false) }

    if (showOptions) {
        QualitySheet(
            available = state.availableQualities,
            selected = state.quality,
            bestHeight = state.bestHeight,
            onSelect = viewModel::setQuality,
            onDismiss = { showOptions = false },
        )
    }

    ObserveAsEvents(viewModel.events) { event ->
        when (event) {
            is HomeEvent.ShowMessage -> snackbarHostState.showSnackbar(context.getString(event.messageRes))
        }
    }

    LaunchedEffect(state.clipboardDetectionEnabled) {
        viewModel.checkClipboard(state.clipboardDetectionEnabled)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.home_title),
                        style = MaterialTheme.typography.titleLargeEmphasized,
                    )
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier =
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = Spacing.xl)
                .verticalScroll(rememberScrollState()),
        ) {
            Spacer(Modifier.height(Spacing.sm))
            Hero()
            Spacer(Modifier.height(Spacing.xl))

            AnimatedVisibility(
                visible = state.updateNotice != null,
                enter = fadeIn() + scaleIn(initialScale = 0.9f),
                exit = fadeOut(),
            ) {
                state.updateNotice?.let { update ->
                    Column {
                        UpdateNoticeCard(
                            version = update.version.removePrefix("v"),
                            install = state.updateInstall,
                            onInstall = { viewModel.installUpdate() },
                            onAllow = {
                                // Android 8+: the per-app "Install unknown apps" switch, opened on this app.
                                runCatching {
                                    context.startActivity(
                                        android.content.Intent(
                                            android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                            android.net.Uri.parse("package:${context.packageName}"),
                                        ),
                                    )
                                }
                            },
                            onBrowser = {
                                viewModel.dismissUpdateFailure()
                                runCatching {
                                    context.startActivity(
                                        android.content.Intent(
                                            android.content.Intent.ACTION_VIEW,
                                            android.net.Uri.parse(AppUpdateChecker.DOWNLOAD_URL),
                                        ),
                                    )
                                }
                            },
                            onDismiss = { viewModel.dismissUpdateNotice() },
                        )
                        Spacer(Modifier.height(Spacing.md))
                    }
                }
            }

            // Never beside an update card: one request at a time.
            AnimatedVisibility(
                visible = state.donationPrompt && state.updateNotice == null,
                enter = fadeIn() + scaleIn(initialScale = 0.9f),
                exit = fadeOut(),
            ) {
                Column {
                    DonationCard(
                        onDonate = {
                            viewModel.answerDonationPrompt()
                            context.openUrl(AboutLinks.donateUrl())
                        },
                        onDismiss = { viewModel.answerDonationPrompt() },
                    )
                    Spacer(Modifier.height(Spacing.md))
                }
            }

            AnimatedVisibility(visible = !state.engineReady) {
                Column {
                    EngineBanner()
                    Spacer(Modifier.height(Spacing.md))
                }
            }

            AnimatedVisibility(
                visible = state.clipboardSuggestion != null,
                enter = fadeIn() + scaleIn(initialScale = 0.9f),
                exit = fadeOut(),
            ) {
                state.clipboardSuggestion?.let { suggestion ->
                    Column {
                        ClipboardSuggestionCard(
                            url = suggestion.url,
                            onUse = { viewModel.acceptClipboardSuggestion() },
                            onDismiss = { viewModel.dismissClipboardSuggestion() },
                        )
                        Spacer(Modifier.height(Spacing.md))
                    }
                }
            }

            OutlinedTextField(
                value = state.urlInput,
                onValueChange = viewModel::onUrlChange,
                label = { Text(stringResource(R.string.home_url_label)) },
                placeholder = { Text(stringResource(R.string.home_url_hint)) },
                singleLine = true,
                shape = FieldShape,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                trailingIcon = {
                    Row {
                        IconButton(onClick = { viewModel.onPaste(readClipboard(context)) }) {
                            Icon(Icons.Outlined.ContentPaste, contentDescription = stringResource(R.string.home_paste))
                        }
                        AnimatedVisibility(visible = state.urlInput.isNotEmpty()) {
                            IconButton(onClick = { viewModel.onUrlChange("") }) {
                                Icon(Icons.Outlined.Clear, contentDescription = stringResource(R.string.home_clear))
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )

            AnimatedVisibility(visible = state.detectedPlatform != null) {
                state.detectedPlatform?.let {
                    Column {
                        Spacer(Modifier.height(Spacing.md))
                        PlatformBadge(platform = it)
                    }
                }
            }

            Spacer(Modifier.height(Spacing.xl))
            ActionRow(
                canDownload = state.canDownload,
                isResolving = state.isResolving,
                onResolve = viewModel::resolve,
                onDownload = viewModel::download,
                onOpenOptions = { showOptions = true },
            )

            // What will happen, in one line, and tappable — the same sheet the chevron opens.
            // Without it the choice lives only inside a sheet nobody has open.
            Spacer(Modifier.height(Spacing.sm))
            Text(
                text = qualityLabel(state.quality),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier =
                Modifier
                    .clip(MaterialTheme.shapes.small)
                    .clickable { showOptions = true }
                    .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
            )

            AnimatedVisibility(visible = state.isResolving) {
                Column {
                    Spacer(Modifier.height(Spacing.xxl))
                    ResolvingIndicator()
                }
            }

            state.videoInfo?.let { info ->
                Spacer(Modifier.height(Spacing.xxl))
                VideoPreview(
                    title = info.title,
                    uploader = info.uploader,
                    thumbnailUrl = info.thumbnailUrl,
                )
            }

            AnimatedVisibility(visible = state.errorMessage != null) {
                state.errorMessage?.let { message ->
                    Column {
                        Spacer(Modifier.height(Spacing.lg))
                        if (state.offerInstagramSignIn) {
                            // Said in the user's language, with the way out right under it — the
                            // wizard signs in and this screen loads the link again by itself.
                            ErrorCard(stringResource(R.string.ig_signin_needed))
                            Spacer(Modifier.height(Spacing.sm))
                            FilledTonalButton(
                                onClick = onSignInToInstagram,
                                modifier = Modifier.fillMaxWidth().height(Sizes.buttonHeight),
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.Login, contentDescription = null)
                                Spacer(Modifier.width(Spacing.sm))
                                Text(stringResource(R.string.ig_signin_action))
                            }
                        } else {
                            ErrorCard(message)
                        }
                    }
                }
            }
            Spacer(Modifier.height(Spacing.xxxl))
        }
    }
}

@Composable
private fun Hero() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        AppMark(modifier = Modifier.size(Sizes.heroMotif))
        Column {
            Text(
                text = stringResource(R.string.home_tagline),
                style = MaterialTheme.typography.headlineSmallEmphasized,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = stringResource(R.string.home_url_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * `[Load info] [Download ▾]`.
 *
 * The leading half downloads with whatever is already chosen — the one-tap path is untouched. The
 * chevron is the only new thing, and it opens the options rather than asking a question first.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActionRow(
    canDownload: Boolean,
    isResolving: Boolean,
    onResolve: () -> Unit,
    onDownload: () -> Unit,
    onOpenOptions: () -> Unit,
) {
    val resolveInteraction = remember { MutableInteractionSource() }
    val optionsLabel = stringResource(R.string.home_options)
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), modifier = Modifier.fillMaxWidth()) {
        FilledTonalButton(
            onClick = onResolve,
            enabled = canDownload && !isResolving,
            interactionSource = resolveInteraction,
            modifier = Modifier.weight(1f).height(Sizes.primaryButtonHeight).springPressed(resolveInteraction),
        ) { Text(stringResource(R.string.home_fetch)) }
        SplitButtonLayout(
            modifier = Modifier.weight(1f).height(Sizes.primaryButtonHeight),
            leadingButton = {
                SplitButtonDefaults.LeadingButton(
                    onClick = onDownload,
                    enabled = canDownload,
                    modifier = Modifier.fillMaxHeight(),
                ) { Text(stringResource(R.string.home_download)) }
            },
            trailingButton = {
                SplitButtonDefaults.TrailingButton(
                    checked = false,
                    onCheckedChange = { onOpenOptions() },
                    enabled = canDownload,
                    modifier = Modifier.fillMaxHeight().semantics {
                        contentDescription = optionsLabel
                    },
                ) {
                    Icon(
                        Icons.Filled.KeyboardArrowDown,
                        contentDescription = null,
                        modifier = Modifier.size(SplitButtonDefaults.TrailingIconSize),
                    )
                }
            },
        )
    }
}

@Composable
private fun EngineBanner() {
    Card(
        shape = FieldShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(modifier = Modifier.padding(Spacing.lg), verticalAlignment = Alignment.CenterVertically) {
            ExpressiveLoadingIndicator(modifier = Modifier.size(Sizes.inlineIndicator))
            Spacer(Modifier.width(Spacing.lg))
            Text(
                stringResource(R.string.home_engine_initializing),
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun UpdateNoticeCard(
    version: String,
    install: UpdateInstallState,
    onInstall: () -> Unit,
    onAllow: () -> Unit,
    onBrowser: () -> Unit,
    onDismiss: () -> Unit,
) {
    val primaryInteraction = remember { MutableInteractionSource() }
    val onColor = MaterialTheme.colorScheme.onPrimaryContainer
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(Spacing.xl)) {
            Text(
                stringResource(R.string.home_update_available, version),
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = onColor,
            )
            Spacer(Modifier.height(Spacing.xs))
            val body =
                when (install) {
                    UpdateInstallState.Idle -> stringResource(R.string.home_update_body)
                    is UpdateInstallState.Downloading ->
                        install.fraction?.let { stringResource(R.string.home_update_downloading_percent, (it * 100).toInt()) }
                            ?: stringResource(R.string.home_update_downloading)
                    UpdateInstallState.Verifying -> stringResource(R.string.home_update_verifying)
                    UpdateInstallState.NeedsPermission -> stringResource(R.string.home_update_permission)
                    UpdateInstallState.Installing -> stringResource(R.string.home_update_installing)
                    is UpdateInstallState.Failed ->
                        stringResource(
                            when (install.reason) {
                                UpdateFailure.NETWORK -> R.string.home_update_failed_network
                                UpdateFailure.CHECKSUM -> R.string.home_update_failed_checksum
                                UpdateFailure.INSTALL -> R.string.home_update_failed_install
                                UpdateFailure.NO_RELEASE -> R.string.home_update_failed_no_release
                            },
                        )
                }
            Text(body, style = MaterialTheme.typography.bodySmall, color = onColor)
            when (install) {
                is UpdateInstallState.Downloading -> {
                    Spacer(Modifier.height(Spacing.md))
                    val fraction = install.fraction
                    if (fraction != null) {
                        LinearWavyProgressIndicator(progress = { fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
                UpdateInstallState.Verifying, UpdateInstallState.Installing -> {
                    Spacer(Modifier.height(Spacing.md))
                    LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                else -> {
                    Spacer(Modifier.height(Spacing.md))
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        val (label, action) =
                            when (install) {
                                UpdateInstallState.NeedsPermission -> R.string.home_update_allow to onAllow
                                is UpdateInstallState.Failed -> R.string.home_update_retry to onInstall
                                else -> R.string.home_update_install to onInstall
                            }
                        Button(
                            onClick = action,
                            interactionSource = primaryInteraction,
                            modifier = Modifier.springPressed(primaryInteraction),
                        ) { Text(stringResource(label)) }
                        if (install is UpdateInstallState.Failed) {
                            TextButton(onClick = onBrowser) { Text(stringResource(R.string.home_update_browser)) }
                        } else {
                            TextButton(onClick = onDismiss) { Text(stringResource(R.string.home_dismiss)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DonationCard(onDonate: () -> Unit, onDismiss: () -> Unit) {
    val donateInteraction = remember { MutableInteractionSource() }
    val onColor = MaterialTheme.colorScheme.onTertiaryContainer
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(Spacing.xl)) {
            Text(
                stringResource(R.string.home_donate_title, DonationPrompt.THRESHOLD),
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = onColor,
            )
            Spacer(Modifier.height(Spacing.xs))
            Text(stringResource(R.string.home_donate_body), style = MaterialTheme.typography.bodySmall, color = onColor)
            Spacer(Modifier.height(Spacing.md))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Button(
                    onClick = onDonate,
                    interactionSource = donateInteraction,
                    modifier = Modifier.springPressed(donateInteraction),
                ) { Text(stringResource(R.string.about_donate)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.home_donate_dismiss)) }
            }
        }
    }
}

@Composable
private fun ClipboardSuggestionCard(url: String, onUse: () -> Unit, onDismiss: () -> Unit) {
    val useInteraction = remember { MutableInteractionSource() }
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(Spacing.xl)) {
            Text(
                stringResource(R.string.home_clipboard_prompt),
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Spacer(Modifier.height(Spacing.xs))
            Text(
                url,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                maxLines = 2,
            )
            Spacer(Modifier.height(Spacing.md))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Button(
                    onClick = onUse,
                    interactionSource = useInteraction,
                    modifier = Modifier.springPressed(useInteraction),
                ) { Text(stringResource(R.string.home_clipboard_use)) }
                androidx.compose.material3.TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.home_dismiss))
                }
            }
        }
    }
}

@Composable
private fun ResolvingIndicator() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExpressiveLoadingIndicator(modifier = Modifier.size(Sizes.inlineIndicator))
        Spacer(Modifier.width(Spacing.md))
        Text(stringResource(R.string.home_resolving), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun VideoPreview(title: String, uploader: String?, thumbnailUrl: String?) {
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.fillMaxWidth().fadeRiseIn(),
    ) {
        Column {
            if (thumbnailUrl != null) {
                AsyncImage(
                    model = thumbnailUrl,
                    contentDescription = null,
                    modifier = Modifier.fillMaxWidth().height(Sizes.previewImageHeight),
                )
            }
            Column(Modifier.padding(Spacing.xl)) {
                Text(title, style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 3)
                uploader?.let {
                    Spacer(Modifier.height(Spacing.xs))
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ErrorCard(message: String) {
    Card(
        shape = FieldShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth().fadeRiseIn(),
    ) {
        Text(
            text = message,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(Spacing.xl),
        )
    }
}

private fun readClipboard(context: Context): String? {
    val clipboard = context.getSystemService<ClipboardManager>() ?: return null
    val clip = clipboard.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()
}
