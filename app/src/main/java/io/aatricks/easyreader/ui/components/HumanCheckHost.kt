package io.aatricks.easyreader.ui.components

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import io.aatricks.easyreader.R
import io.aatricks.easyreader.ui.UiText
import io.aatricks.easyreader.ui.screens.CloudflareDialog
import io.aatricks.easyreader.ui.viewmodel.ExploreViewModel
import io.aatricks.easyreader.ui.viewmodel.LibraryViewModel
import io.aatricks.easyreader.ui.viewmodel.ReaderViewModel
import io.aatricks.easyreader.util.HumanCheckGate
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Offers to open the page when a site refuses the app, from any screen. [checkUrl] is the page
 * the dialog is open on; while it is null a refusal only raises a snackbar, so a background
 * refresh never interrupts reading.
 */
@Composable
internal fun HumanCheckHost(
    gate: HumanCheckGate,
    checkUrl: String?,
    snackbarHostState: SnackbarHostState,
    onCheckUrlChange: (String?) -> Unit,
    onPageOpened: (String) -> Unit
) {
    val context = LocalContext.current
    val blockedUrl by gate.blockedUrl.collectAsState()

    LaunchedEffect(blockedUrl, checkUrl) {
        val url = blockedUrl
        if (url == null || checkUrl != null) return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = context.getString(R.string.human_check_needed, url.toHttpUrlOrNull()?.host ?: url),
            actionLabel = context.getString(R.string.human_check_open),
            duration = SnackbarDuration.Long
        )
        if (result == SnackbarResult.ActionPerformed) onCheckUrlChange(url) else gate.snooze()
    }

    checkUrl?.let { url ->
        CloudflareDialog(
            url = url,
            onDismiss = {
                gate.snooze()
                onCheckUrlChange(null)
            },
            onPageOpened = { shownUrl, html ->
                gate.onPageOpened(url, shownUrl, html)
                onCheckUrlChange(null)
                onPageOpened(url)
            }
        )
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
