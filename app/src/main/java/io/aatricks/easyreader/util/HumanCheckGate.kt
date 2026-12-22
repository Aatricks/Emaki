package io.aatricks.easyreader.util

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Handles sites that refuse the app's own requests but serve the page to a person in a browser.
 * Nothing here tries to pass as one: a refusal is only reported through [blockedUrl], the user
 * opens the page in a WebView, and [onPageOpened] lets the request that was refused read the page
 * they opened.
 */
@Singleton
class HumanCheckGate @Inject constructor() : Interceptor {

    private class OpenedPage(val url: HttpUrl, val html: String)

    private val openedPages = ConcurrentHashMap<String, OpenedPage>()
    private val snoozedHosts = ConcurrentHashMap<String, Long>()
    private val _blockedUrl = MutableStateFlow<String?>(null)

    /** Series page of the latest refused request; null when nothing is pending. */
    val blockedUrl: StateFlow<String?> = _blockedUrl.asStateFlow()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        // Read once, so a later refresh asks the site again instead of an old page.
        openedPages.remove(chapterMatchKey(request.url.toString()))?.let { page ->
            return Response.Builder()
                .request(request.newBuilder().url(page.url).build())
                .protocol(Protocol.HTTP_1_1)
                .code(HTTP_OK)
                .message("Opened by the user")
                .body(page.html.toResponseBody(HTML_MEDIA_TYPE))
                .build()
        }
        val response = chain.proceed(request)
        // Opening a refused image would hand over no page, so only pages are worth the prompt.
        val isChallenge = response.header(MITIGATED_HEADER) == MITIGATED_CHALLENGE
        if (isChallenge && !IMAGE_PATH.containsMatchIn(request.url.encodedPath)) reportBlocked(request.url)
        return response
    }

    // Reports the series page even for a refused chapter: that page is what brings new chapters in,
    // and most chapter requests are background prefetch. Keeps the first URL per host, since a
    // library refresh is refused once per series and each change would restart the prompt.
    private fun reportBlocked(url: HttpUrl) {
        if (!isSnoozed(url.host) && _blockedUrl.value?.toHttpUrlOrNull()?.host != url.host) {
            _blockedUrl.value = inferBaseNovelUrlFromUrl(url.toString())
        }
    }

    private fun isSnoozed(host: String): Boolean =
        System.currentTimeMillis() - (snoozedHosts[host] ?: 0L) < SNOOZE_MS

    fun isBlocked(url: String): Boolean {
        val host = url.toHttpUrlOrNull()?.host ?: return false
        return _blockedUrl.value?.toHttpUrlOrNull()?.host == host || isSnoozed(host)
    }

    /** The user ignored the prompt; stop offering it for this host for a while. */
    fun snooze() {
        _blockedUrl.value?.toHttpUrlOrNull()?.host?.let { snoozedHosts[it] = System.currentTimeMillis() }
        _blockedUrl.value = null
    }

    /**
     * Hands over the page the user has on screen. [shownUrl] can differ from [requestedUrl] after
     * redirects or their own navigation, so the page answers for the address it was shown at.
     */
    fun onPageOpened(requestedUrl: String, shownUrl: String?, html: String) {
        val url = (shownUrl ?: requestedUrl).toHttpUrlOrNull()
        _blockedUrl.value = null
        if (url == null || html.isBlank() || CHALLENGE_MARKER in html) return
        snoozedHosts.remove(url.host)
        openedPages[chapterMatchKey(url.toString())] = OpenedPage(url, html)
    }

    private companion object {
        const val MITIGATED_HEADER = "cf-mitigated"
        const val MITIGATED_CHALLENGE = "challenge"
        const val CHALLENGE_MARKER = "_cf_chl_opt"
        const val HTTP_OK = 200
        const val SNOOZE_MS = 10L * 60 * 1000
        val IMAGE_PATH = Regex("\\.(webp|jpe?g|png|gif|avif)$", RegexOption.IGNORE_CASE)
        val HTML_MEDIA_TYPE = "text/html; charset=utf-8".toMediaType()
    }
}
