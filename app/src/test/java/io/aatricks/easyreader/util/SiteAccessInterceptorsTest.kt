package io.aatricks.easyreader.util

import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import java.nio.file.Files

class SiteAccessInterceptorsTest {

    private val sent = mutableListOf<Request>()
    private val pagesDir = Files.createTempDirectory("opened-pages").toFile()
    private val gate = HumanCheckGate(pagesDir)

    private fun Interceptor.run(url: String, respond: Response.Builder.(Request) -> Response.Builder): Response {
        val chain = mock<Interceptor.Chain>()
        whenever(chain.request()).thenReturn(Request.Builder().url(url).header("User-Agent", "app").build())
        whenever(chain.proceed(any())).thenAnswer { call ->
            val request = call.arguments[0] as Request
            sent += request
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("".toResponseBody(null)).respond(request).build()
        }
        return intercept(chain)
    }

    @Test
    fun `a dead asura link is retried without its token`() {
        val response = StaleAsuraLinkInterceptor().run("$SERIES/chapter/5") { request ->
            if ("030ff47a" in request.url.toString()) code(404) else this
        }
        assertEquals(200, response.code)
        assertEquals("https://asurascans.com/comics/breakers/chapter/5", sent.last().url.toString())
    }

    @Test
    fun `a refused or foreign link is not retried`() {
        StaleAsuraLinkInterceptor().run(SERIES) { code(403) }
        StaleAsuraLinkInterceptor().run("https://example.com/comics/breakers-030ff47a") { code(404) }
        assertEquals(2, sent.size)
    }

    private fun refuse(url: String) = gate.run(url) { code(403).header("cf-mitigated", "challenge") }

    @Test
    fun `a refused chapter reports its series page and leaves the request untouched`() {
        refuse("$SERIES/chapter/5")
        assertEquals(SERIES, gate.blockedUrl.value)
        assertEquals("app", sent.last().header("User-Agent"))
        assertNull(sent.last().header("Cookie"))
    }

    @Test
    fun `the page the user opened answers the refused request exactly once`() {
        refuse(SERIES)
        gate.onPageOpened(SERIES, LIVE_SERIES, "<html>live</html>")
        assertNull(gate.blockedUrl.value)

        val response = gate.run(SERIES) { this }
        assertEquals("<html>live</html>", response.body.string())
        assertEquals("/comics/breakers-6e0e08db", response.request.url.encodedPath)

        gate.run(SERIES) { this }
        assertEquals(2, sent.size)
    }

    @Test
    fun `chapters opened in a row are kept for later even after a restart`() {
        listOf(5, 6).forEach { gate.onPageOpened(SERIES, "$LIVE_SERIES/chapter/$it", "<html>$it</html>") }
        pagesDir.listFiles().orEmpty().forEach { it.setLastModified(0L) }

        val restarted = HumanCheckGate(pagesDir)
        listOf(5, 6).forEach {
            assertEquals("<html>$it</html>", restarted.run("$SERIES/chapter/$it") { this }.body.string())
        }
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `an old series page is not used`() {
        gate.onPageOpened(SERIES, LIVE_SERIES, "<html>old</html>")
        pagesDir.listFiles().orEmpty().forEach { it.setLastModified(0L) }
        gate.run(SERIES) { this }
        assertEquals(1, sent.size)
    }

    @Test
    fun `a check page that was not passed is not handed over`() {
        gate.onPageOpened(SERIES, SERIES, "<script>window._cf_chl_opt = {}</script>")
        gate.run(SERIES) { this }
        assertEquals(1, sent.size)
    }

    @Test
    fun `a refused image does not ask the user to open a page`() {
        refuse("https://cdn.asurascans.com/asura-images/covers/a.webp")
        assertNull(gate.blockedUrl.value)
    }

    @Test
    fun `a snoozed host stays quiet but still counts as blocked`() {
        refuse(SERIES)
        gate.snooze()
        refuse(SERIES)
        assertNull(gate.blockedUrl.value)
        assertTrue(gate.isBlocked(SERIES))
        assertFalse(gate.isBlocked("https://example.com/a"))
    }

    private companion object {
        const val SERIES = "https://asurascans.com/comics/breakers-030ff47a"
        const val LIVE_SERIES = "https://asurascans.com/comics/breakers-6e0e08db"
    }
}
