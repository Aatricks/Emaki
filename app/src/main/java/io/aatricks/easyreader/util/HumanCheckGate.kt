package io.aatricks.easyreader.util

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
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
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Handles sites that refuse the app's own requests but serve the page to a person in a browser.
 * Nothing here tries to pass as one: a refusal is only reported through [blockedUrl], the user
 * opens the page in a WebView, and [onPageOpened] lets the request that was refused read the page
 * they opened. Pages wait on disk in [pagesDir], so chapters opened in a row can be read later.
 */
@Singleton
class HumanCheckGate(private val pagesDir: File) : Interceptor {

    // Inside the HTML cache, so the cache trim and "clear cache" cover these pages too.
    @Inject
    constructor(@ApplicationContext context: Context) : this(File(context.cacheDir, "html_cache/opened_pages"))

    private class OpenedPage(val url: HttpUrl, val html: String)

    private val snoozedHosts = ConcurrentHashMap<String, Long>()
    private val _blockedUrl = MutableStateFlow<String?>(null)

    /** Series page of the latest refused request; null when nothing is pending. */
    val blockedUrl: StateFlow<String?> = _blockedUrl.asStateFlow()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        takePage(request.url.toString())?.let { page ->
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
     * Writes to disk. Returns false when the page is only the site's check.
     */
    fun onPageOpened(requestedUrl: String, shownUrl: String?, html: String): Boolean {
        val url = (shownUrl ?: requestedUrl).toHttpUrlOrNull()
        _blockedUrl.value = null
        if (url == null || html.isBlank() || CHALLENGE_MARKER in html) return false
        snoozedHosts.remove(url.host)
        return savePage(url, html)
    }

    private fun pageFile(url: String) = File(pagesDir, CacheKeyUtils.keyFor(chapterMatchKey(url)))

    private fun savePage(url: HttpUrl, html: String): Boolean = runCatching {
        pagesDir.mkdirs()
        val temp = File.createTempFile("page", ".tmp", pagesDir)
        temp.writeText("$url\n$html")
        temp.renameTo(pageFile(url.toString())).also { saved -> if (!saved) temp.delete() }
    }.getOrDefault(false)

    // Read once: the caller caches a chapter itself, and a later refresh has to ask the site again.
    private fun takePage(requestUrl: String): OpenedPage? {
        val file = pageFile(requestUrl)
        if (!file.exists()) return null
        // A chapter does not change, but an old series page would hide newer chapters.
        val isChapter = chapterMatchKey(inferBaseNovelUrlFromUrl(requestUrl)) != chapterMatchKey(requestUrl)
        val isUsable = isChapter ||
            System.currentTimeMillis() - file.lastModified() < SERIES_PAGE_MAX_AGE_MS
        val saved = runCatching { file.readText() }.getOrNull()
        val claimed = file.delete()
        val url = saved?.substringBefore('\n')?.toHttpUrlOrNull()
        return if (isUsable && claimed && url != null) OpenedPage(url, saved.substringAfter('\n')) else null
    }

    private companion object {
        const val MITIGATED_HEADER = "cf-mitigated"
        const val MITIGATED_CHALLENGE = "challenge"
        const val CHALLENGE_MARKER = "_cf_chl_opt"
        const val HTTP_OK = 200
        const val SNOOZE_MS = 10L * 60 * 1000
        const val SERIES_PAGE_MAX_AGE_MS = 10L * 60 * 1000
        val IMAGE_PATH = Regex("\\.(webp|jpe?g|png|gif|avif)$", RegexOption.IGNORE_CASE)
        val HTML_MEDIA_TYPE = "text/html; charset=utf-8".toMediaType()
    }
}
