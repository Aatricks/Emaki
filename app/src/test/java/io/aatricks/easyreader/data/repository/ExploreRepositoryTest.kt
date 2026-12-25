package io.aatricks.easyreader.data.repository

import android.content.Context
import io.aatricks.easyreader.data.local.PreferencesManager
import io.aatricks.easyreader.data.model.ChapterInfo
import io.aatricks.easyreader.data.model.ExploreItem
import io.aatricks.easyreader.data.repository.source.BrowseMode
import io.aatricks.easyreader.data.repository.source.NovelFireSource
import io.aatricks.easyreader.data.repository.source.NovelSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.mock

class ExploreRepositoryTest {

    @Test
    fun `multi-tag popular novels are intersected by url`() = runBlocking {
        val source = FakeNovelSource(
            name = "TestSource",
            popularByTag = mapOf(
                "Action" to listOf(
                    exploreItem("A1", "url-a1"),
                    exploreItem("Shared", "url-shared")
                ),
                "Drama" to listOf(
                    exploreItem("Shared", "url-shared"),
                    exploreItem("D1", "url-d1")
                )
            )
        )
        val repository = ExploreRepository(mock<Context>(), setOf(source))

        val results = repository.getPopularNovels(page = 1, sourceName = "TestSource", tags = listOf("Action", "Drama"))

        assertEquals(listOf("Shared"), results.map { it.title })
        assertEquals(listOf(listOf("Action"), listOf("Drama")), source.popularRequests.map { it.second })
    }

    @Test
    fun `a dead source does not hold back the results of the others`() = runBlocking {
        val alive = FakeNovelSource(name = "Alive", popularByTag = mapOf("" to listOf(exploreItem("A", "url-a"))))
        val dead = object : NovelSource by FakeNovelSource(name = "Dead") {
            override suspend fun getNovels(mode: BrowseMode, page: Int, tags: List<String>): List<ExploreItem> =
                withContext(Dispatchers.IO) {
                    // Blocks like an HTTP call to a host that never answers: cancelling does not stop it.
                    runCatching { Thread.sleep(DEAD_SOURCE_MS) }
                    emptyList()
                }
        }
        val startedAt = System.nanoTime()

        val outcome = ExploreRepository(mock<Context>(), setOf(alive, dead)).getNovelsDetailed()

        assertEquals(listOf("A"), outcome.items.map { it.title })
        assertEquals(listOf("Dead"), outcome.failures.map { it.sourceName })
        assertTrue((System.nanoTime() - startedAt) / 1_000_000 < DEAD_SOURCE_MS)
    }

    @Test
    fun `a listed series is found although the site changed its link token`() = runBlocking {
        val listed = exploreItem("Breakers", "https://asurascans.com/comics/breakers-6e0e08db").copy(chapterCount = 53)
        val other = exploreItem("Breakers 2", "https://asurascans.com/comics/breakers-2-6e0e08db").copy(chapterCount = 9)
        fun repository(counts: Boolean) = ExploreRepository(
            mock<Context>(),
            setOf(object : NovelSource by FakeNovelSource(name = "Asura Scans") {
                override val listsChapterCounts = counts
                override suspend fun searchNovels(query: String, page: Int) = listOf(other, listed)
            })
        )
        val saved = "https://asurascans.com/comics/breakers-030ff47a"

        assertEquals(listed, repository(counts = true).findListedSeries(saved, "Breakers", "Asura Scans"))
        assertEquals(null, repository(counts = false).findListedSeries(saved, "Breakers", "Asura Scans"))
    }

    @Test
    fun `a genre spelled in two cases by two sources is listed once`() = runBlocking {
        fun source(name: String, tag: String) = object : NovelSource by FakeNovelSource(name = name) {
            override suspend fun getTags(): List<String> = listOf(tag)
        }
        val repository = ExploreRepository(
            mock<Context>(),
            setOf(source("One", "Gender Bender"), source("Two", "Gender bender"))
        )

        assertEquals(listOf("Gender Bender"), repository.getTags(null))
    }

    @Test
    fun `source names are filtered and details are delegated to the matching source`() = runBlocking {
        val source = FakeNovelSource(name = "TestSource")
        val repository = ExploreRepository(mock<Context>(), setOf(source))

        assertEquals(listOf("TestSource"), repository.getSourceNames())
        assertEquals(emptyList<String>(), repository.getTags("Missing"))
    }

    @Test
    fun `getNovelDetailsByUrl resolves the source whose host matches the url`() = runBlocking {
        val novelight = FakeNovelSource(name = "Novelight", baseUrl = "https://novelight.net")
        val novelfire = FakeNovelSource(name = "NovelFire", baseUrl = "https://novelfire.net")
        val repository = ExploreRepository(mock<Context>(), setOf(novelight, novelfire))

        val item = repository.getNovelDetailsByUrl("https://novelight.net/book/pick-me-up")

        assertEquals("Novelight", item?.source)
    }

    @Test
    fun `getNovelDetailsByUrl returns null when no host matches and no SmartSource present`() = runBlocking {
        val repository = ExploreRepository(
            mock<Context>(),
            setOf(FakeNovelSource(name = "NovelFire", baseUrl = "https://novelfire.net"))
        )

        assertEquals(null, repository.getNovelDetailsByUrl("https://unknown-site.example/book/x"))
    }

    @Test
    fun `source can still be instantiated`() {
        val source = NovelFireSource(
            mock<PreferencesManager>(),
            mock<OkHttpClient>()
        )
        assertEquals("NovelFire", source.name)
        assertEquals("https://novelfire.net", source.baseUrl)
    }

    private companion object {
        const val DEAD_SOURCE_MS = 8_000L
    }

    private fun exploreItem(title: String, url: String) = io.aatricks.easyreader.data.model.ExploreItem(
        title = title,
        url = url,
        source = "TestSource",
        chapters = listOf(ChapterInfo("Chapter 1", "$url/ch1"))
    )

    private class FakeNovelSource(
        override val name: String,
        private val popularByTag: Map<String, List<io.aatricks.easyreader.data.model.ExploreItem>> = emptyMap(),
        override val baseUrl: String = "https://example.com"
    ) : NovelSource {
        val popularRequests = mutableListOf<Pair<Int, List<String>>>()

        override val version: String = "test"

        override suspend fun getPopularNovels(page: Int, tags: List<String>): List<io.aatricks.easyreader.data.model.ExploreItem> {
            popularRequests += page to tags
            return when {
                tags.isEmpty() -> popularByTag.values.flatten()
                tags.size == 1 -> popularByTag[tags.first()] ?: emptyList()
                else -> emptyList()
            }
        }

        override suspend fun searchNovels(query: String, page: Int): List<io.aatricks.easyreader.data.model.ExploreItem> = emptyList()
        override suspend fun getNovelDetails(url: String): io.aatricks.easyreader.data.model.ExploreItem =
            io.aatricks.easyreader.data.model.ExploreItem(title = url, url = url, source = name)
    }
}
