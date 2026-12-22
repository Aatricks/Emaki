package io.aatricks.easyreader.data.repository.source

import io.aatricks.easyreader.util.inferBaseNovelUrlFromUrl
import io.aatricks.easyreader.util.inferSourceNameFromUrl
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner

// Robolectric only for a working org.json; the android.jar stub returns defaults.
@RunWith(RobolectricTestRunner::class)
class WuxiaWorldSourceTest {

    private val client: OkHttpClient = mock()
    private val source = WuxiaWorldSource(mock(), client)

    private fun respondWith(body: String) {
        val call: Call = mock()
        whenever(client.newCall(any())).thenReturn(call)
        whenever(call.execute()).thenReturn(
            Response.Builder().request(Request.Builder().url(NOVEL).build()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(body.toResponseBody(null)).build()
        )
    }

    private fun novelPage(firstSlug: String, free: Int) = """
        <html><body><script>window.__REACT_QUERY_STATE__ = {"queries":[
          {"queryKey":["announcement-banners"],"state":{"data":{"items":[]}}},
          {"queryKey":["novel","sample",null],"state":{"data":{"item":{
            "name":"Sample","slug":"sample","coverUrl":{"value":"https://cdn/c.webp"},
            "synopsis":{"value":"<p>A story.</p>"},"authorName":{"value":"Someone"},
            "chapterInfo":{"chapterCount":{"value":900},
              "firstChapter":{"slug":"$firstSlug","name":"The Start"}},
            "series":{"pricingModel":{"pricing":{"oneofKind":"waitToUnlock",
              "waitToUnlock":{"freeChapters":{"units":$free,"nanos":0}}}}}
          }}}}
        ]};window.__APP_CONTEXT__ = {}</script></body></html>
    """.trimIndent()

    @Test
    fun `details list only the free chapters`() = runBlocking {
        respondWith(novelPage("smp-chapter-1", free = 50))
        val item = source.getNovelDetails(NOVEL)
        assertEquals("Sample", item.title)
        assertEquals("Someone", item.author)
        assertEquals("https://cdn/c.webp", item.coverUrl)
        assertEquals(50, item.chapters.size)
        assertEquals("$NOVEL/smp-chapter-50", item.chapters.last().url)
        assertTrue(item.summary!!.endsWith("50 of 900 chapters."))
    }

    @Test
    fun `volumes and locked novels do not get guessed chapter links`() = runBlocking {
        respondWith(novelPage("smp-volume-1-chapter-1", free = 50))
        assertEquals(listOf("$NOVEL/smp-volume-1-chapter-1"), source.getNovelDetails(NOVEL).chapters.map { it.url })
        respondWith(novelPage("smp-chapter-1", free = 0))
        assertTrue(source.getNovelDetails(NOVEL).chapters.isEmpty())
    }

    @Test
    fun `search reads the plain api shape`() = runBlocking {
        respondWith("""{"items":[{"name":"Sample","slug":"sample","coverUrl":"https://cdn/c.webp","genres":["Action"]}]}""")
        val item = source.searchNovels("sample").single()
        assertEquals(NOVEL, item.url)
        assertEquals("https://cdn/c.webp", item.coverUrl)
        assertEquals(listOf("Action"), item.genres)
    }

    @Test
    fun `chapter links map back to the source and the novel`() {
        assertEquals("WuxiaWorld", inferSourceNameFromUrl("$NOVEL/smp-chapter-3"))
        assertEquals(NOVEL, inferBaseNovelUrlFromUrl("$NOVEL/smp-chapter-3"))
    }

    private companion object {
        const val NOVEL = "https://www.wuxiaworld.com/novel/sample"
    }
}
