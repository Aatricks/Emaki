package io.aatricks.easyreader.ui.components

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalResources
import io.aatricks.easyreader.R
import io.aatricks.easyreader.ui.UiText
import io.aatricks.easyreader.ui.screens.CloudflareDialog
import io.aatricks.easyreader.ui.viewmodel.ExploreViewModel
import io.aatricks.easyreader.ui.viewmodel.LibraryViewModel
import io.aatricks.easyreader.ui.viewmodel.ReaderViewModel
import io.aatricks.easyreader.util.HumanCheckGate
import io.aatricks.easyreader.util.TextUtils
import io.aatricks.easyreader.util.chapterMatchKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Shows the page [checkUrl] that a site refused to the app. Downloads the site refused can be
 * opened one after the other in the same dialog; each starts again once its page has loaded.
 */
@Composable
internal fun HumanCheckHost(
    gate: HumanCheckGate,
    refused: RefusedDownloads,
    checkUrl: String?,
    onCheckUrlChange: (String?) -> Unit,
    onPageOpened: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    // Pages opened for a download; closing the dialog on one has no other request to resume.
    val resumedDownloads = remember { mutableSetOf<String>() }

    checkUrl?.let { url ->
        CloudflareDialog(
            url = url,
            remaining = refused.urls,
            onDismiss = {
                gate.snooze()
                refused.dismiss()
                onCheckUrlChange(null)
            },
            onPageRead = { shownUrl, html, isDone ->
                scope.launch {
                    val saved = withContext(Dispatchers.IO) { gate.onPageOpened(url, shownUrl, html) }
                    val key = chapterMatchKey(shownUrl ?: url)
                    refused.urls.firstOrNull { saved && chapterMatchKey(it) == key }?.let {
                        resumedDownloads += key
                        refused.retry(it)
                    }
                    if (isDone) {
                        refused.dismiss()
                        onCheckUrlChange(null)
                        if (chapterMatchKey(url) !in resumedDownloads) onPageOpened(url)
                    }
                }
            }
        )
    }
}

/** Failed downloads from a site that refuses the app, in reading order. */
internal class RefusedDownloads(
    val urls: List<String>,
    private val dismissed: MutableState<Set<String>>,
    val retry: (String) -> Unit
) {
    val hasNew: Boolean get() = urls.any { it !in dismissed.value }

    fun dismiss() {
        dismissed.value = urls.toSet()
    }
}

@Composable
internal fun rememberRefusedDownloads(
    gate: HumanCheckGate,
    libraryViewModelProvider: () -> LibraryViewModel
): RefusedDownloads {
    val blockedUrl by gate.blockedUrl.collectAsState()
    // Kept after the prompt is gone: a download can be tried again while the host is snoozed.
    var refusingHost by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(blockedUrl) {
        blockedUrl?.toHttpUrlOrNull()?.host?.let { refusingHost = it }
    }
    val dismissed = remember { mutableStateOf(emptySet<String>()) }
    // The library view model is costly to create, so it is only touched once a site has refused.
    val failures = if (refusingHost == null) {
        emptySet()
    } else {
        libraryViewModelProvider().downloadFailures.collectAsState().value
    }
    val urls = remember(failures, refusingHost) {
        failures.filter { it.toHttpUrlOrNull()?.host == refusingHost }
            .sortedBy { TextUtils.extractChapterNumber(it) }
    }
    // A download that was tried again and refused again is worth a new prompt.
    LaunchedEffect(urls) { dismissed.value = dismissed.value intersect urls.toSet() }
    return RefusedDownloads(urls, dismissed) { libraryViewModelProvider().retryDownload(it) }
}

/**
 * Offers to open the page when a site refuses the app, from any screen. While [checkUrl] is null a
 * refusal only raises a snackbar, so a background refresh never interrupts reading.
 */
@Composable
internal fun HumanCheckPrompt(
    gate: HumanCheckGate,
    refused: RefusedDownloads,
    checkUrl: String?,
    snackbarHostState: SnackbarHostState,
    onCheckUrlChange: (String?) -> Unit
) {
    val resources = LocalResources.current
    val blockedUrl by gate.blockedUrl.collectAsState()
    val latestRefused by rememberUpdatedState(refused)

    LaunchedEffect(blockedUrl, refused.hasNew, checkUrl) {
        val url = refused.urls.firstOrNull().takeIf { refused.hasNew } ?: blockedUrl
        if (url == null || checkUrl != null) return@LaunchedEffect
        val message = if (refused.hasNew) R.string.human_check_downloads else R.string.human_check_needed
        val result = snackbarHostState.showSnackbar(
            message = resources.getString(message, url.toHttpUrlOrNull()?.host ?: url),
            actionLabel = resources.getString(R.string.human_check_open),
            withDismissAction = refused.hasNew,
            // Downloads are started from sheets that cover the snackbar, so that offer has to wait.
            duration = if (refused.hasNew) SnackbarDuration.Indefinite else SnackbarDuration.Long
        )
        if (result == SnackbarResult.ActionPerformed) {
            onCheckUrlChange(latestRefused.urls.firstOrNull() ?: url)
        } else {
            gate.snooze()
            latestRefused.dismiss()
        }
    }
}

/** Runs the request that [openedUrl] was refused for again, now that the user opened the page. */
internal fun resumeAfterPageOpened(
    openedUrl: String,
    readerViewModel: ReaderViewModel,
    libraryViewModel: LibraryViewModel?
) {
    if (readerViewModel.uiState.value.lastAttemptedUrl == openedUrl) {
        readerViewModel.retryLoad()
    } else {
        readerViewModel.refreshChapterList()
        libraryViewModel?.refreshUpdates()
    }
}

/** Opens the page when a chapter the user asked for was refused (403) or gated (503). */
@Composable
internal fun ReaderAccessCheck(uiState: ReaderViewModel.ReaderUiState, onBlocked: (String) -> Unit) {
    // With a chapter already on screen the refusal arrives as a toast instead of an error.
    LaunchedEffect(uiState.error, uiState.toastMessage) {
        val error = uiState.error ?: (uiState.toastMessage as? UiText.Raw)?.text.orEmpty()
        if ("403" in error || "503" in error) {
            (uiState.lastAttemptedUrl ?: uiState.content?.url)
                ?.takeIf { it.startsWith("http") }
                ?.let(onBlocked)
        }
    }
}

/** Opens the check directly for a refused detail page, whose sheet would hide the snackbar. */
@Composable
internal fun ExploreAccessCheck(
    viewModel: ExploreViewModel,
    gate: HumanCheckGate,
    checksDone: Int,
    onBlocked: (String) -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    LaunchedEffect(uiState.detailsFailed) {
        uiState.selectedItem?.url
            ?.takeIf { uiState.detailsFailed && gate.isBlocked(it) }
            ?.let(onBlocked)
    }
    LaunchedEffect(checksDone) {
        if (checksDone > 0) viewModel.retryFailed()
    }
}
