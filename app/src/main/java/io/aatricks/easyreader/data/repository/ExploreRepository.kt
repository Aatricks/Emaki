package io.aatricks.easyreader.data.repository

import io.aatricks.easyreader.data.model.ExploreItem
import io.aatricks.easyreader.data.repository.source.BrowseMode
import io.aatricks.easyreader.data.repository.source.NovelSource
import io.aatricks.easyreader.data.repository.source.SmartSource
import io.aatricks.easyreader.data.repository.source.isSourceEnabled
import io.aatricks.easyreader.util.chapterMatchKey
import io.aatricks.easyreader.util.inferBaseNovelUrlFromUrl
import io.aatricks.easyreader.util.inferSourceNameFromUrl
import io.aatricks.easyreader.util.normalizeExploreItemDetails
import io.aatricks.easyreader.util.rethrowCancellation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

private const val STRAGGLER_GRACE_MS = 2_000L

/**
 * Repository for exploring and searching novels from various sources.
 */
@Singleton
class ExploreRepository @Inject constructor(
    @ApplicationContext private val context: android.content.Context,
    private val sources: Set<@JvmSuppressWildcards NovelSource>
) {

    private val enabledSources: List<NovelSource>
        get() = sources.filter(::isSourceEnabled)

    fun getAllSources(): List<NovelSource> = enabledSources

    suspend fun getPopularNovels(
        page: Int = 1,
        sourceName: String? = null,
        tags: List<String> = emptyList()
    ): List<ExploreItem> = getNovels(BrowseMode.POPULAR, page, sourceName, tags)

    suspend fun getNovels(
        mode: BrowseMode = BrowseMode.POPULAR,
        page: Int = 1,
        sourceName: String? = null,
        tags: List<String> = emptyList()
    ): List<ExploreItem> = getNovelsDetailed(mode, page, sourceName, tags).items

    /**
     * Browse variant that returns per-source failure information alongside the
     * merged items, mirroring [searchNovelsDetailed]. Sources fail independently;
     * the multi-tag intersection path swallows failures internally and reports none.
     */
    suspend fun getNovelsDetailed(
        mode: BrowseMode = BrowseMode.POPULAR,
        page: Int = 1,
        sourceName: String? = null,
        tags: List<String> = emptyList()
    ): SearchOutcome = coroutineScope {
        val activeSources = filterSources(sourceName)

        val normalizedTags = tags.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (normalizedTags.size <= 1) {
            val outcomes = askSources(activeSources) { it.getNovels(mode, page, normalizedTags) }

            val items = outcomes.flatMap { (_, result) -> result.getOrDefault(emptyList()) }
            val failures = outcomes.mapNotNull { (source, result) ->
                result.exceptionOrNull()?.let { e ->
                    SourceFailure(
                        sourceName = source.name,
                        reason = e.message?.takeIf { it.isNotBlank() } ?: e::class.simpleName,
                        cause = e
                    )
                }
            }
            SearchOutcome(if (sourceName == null) items.shuffled() else items, failures)
        } else {
            val results = askSources(activeSources) {
                loadNovelsWithTagIntersection(it, mode, page, normalizedTags)
            }.flatMap { (_, result) -> result.getOrDefault(emptyList()) }
            SearchOutcome(if (sourceName == null) results.shuffled() else results, emptyList())
        }
    }
    
    suspend fun getTags(sourceName: String?): List<String> = coroutineScope {
        if (sourceName != null) {
            enabledSources.find { it.name == sourceName }?.getTags() ?: emptyList()
        } else {
            enabledSources.map { async { it.getTags() } }
                .awaitAll()
                .flatten()
                .sorted()
                .distinctBy { it.lowercase() }
        }
    }
    
    suspend fun searchNovels(
        query: String,
        page: Int = 1,
        sourceName: String? = null
    ): List<ExploreItem> = searchNovelsDetailed(query, page, sourceName).items

    /**
     * Search variant that returns per-source failure information alongside the
     * merged items. Use this when the UI should surface "MangaBat unavailable"
     * instead of letting a broken source disappear into an empty result list.
     */
    suspend fun searchNovelsDetailed(
        query: String,
        page: Int = 1,
        sourceName: String? = null
    ): SearchOutcome = coroutineScope {
        val activeSources = filterSources(sourceName)

        val outcomes = askSources(activeSources) { it.searchNovels(query, page) }

        val items = outcomes
            .flatMap { (_, result) -> result.getOrDefault(emptyList()) }
            .let { filterByQueryRelevance(it, query) }
        val failures = outcomes.mapNotNull { (source, result) ->
            result.exceptionOrNull()?.let { e ->
                SourceFailure(
                    sourceName = source.name,
                    reason = e.message?.takeIf { it.isNotBlank() } ?: e::class.simpleName,
                    cause = e
                )
            }
        }
        SearchOutcome(items, failures)
    }

    // Sources sometimes fall back to their popular/browse page when search yields no hits
    // (failed JSON endpoint, ignored `q=` param, etc). Drop anything whose title doesn't
    // share every query token so the UI doesn't surface unrelated bestsellers.
    private fun filterByQueryRelevance(items: List<ExploreItem>, query: String): List<ExploreItem> {
        val tokens = query.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return items
        return items.filter { item ->
            val title = item.title.lowercase()
            tokens.all { it in title }
        }
    }

    suspend fun getNovelDetails(url: String, sourceName: String): ExploreItem? {
        val source = enabledSources.find { it.name == sourceName } ?: return null
        return runCatching { normalizeExploreItemDetails(source.getNovelDetails(url)) }.getOrNull()
    }

    /**
     * The search entry of the series at [url], with its chapter count but no chapter list. Null when
     * the source gives no counts there or the series was not found.
     */
    suspend fun findListedSeries(url: String, title: String, sourceName: String): ExploreItem? {
        val source = enabledSources.find { it.name == sourceName && it.listsChapterCounts } ?: return null
        val key = chapterMatchKey(url)
        return runCatching { source.searchNovels(title) }.rethrowCancellation().getOrNull()
            ?.firstOrNull { it.chapterCount > 0 && chapterMatchKey(it.url) == key }
    }

    /**
     * Resolve a pasted series/book URL to a source and fetch its details. Picks the source whose
     * [NovelSource.baseUrl] host matches the URL's host (e.g. a novelight.net link → Novelight),
     * falling back to [SmartSource] (its `baseUrl` is blank, the universal heuristic scraper).
     * Lets "add by URL" build a proper, paginating series instead of a single orphan page.
     */
    suspend fun getNovelDetailsByUrl(url: String): ExploreItem? {
        val host = hostOf(url) ?: return null
        val match = enabledSources.firstOrNull { source ->
            source.baseUrl.isNotBlank() && hostOf(source.baseUrl) == host
        } ?: enabledSources.firstOrNull { it is SmartSource }
        return match?.let { getNovelDetails(url, it.name) }
    }

    private fun hostOf(url: String): String? =
        runCatching { java.net.URI(url).host?.removePrefix("www.") }.getOrNull()?.takeIf { it.isNotBlank() }

    /**
     * Asks every source at once. As soon as one has something to show, the others get
     * [STRAGGLER_GRACE_MS] more; without that a single dead site holds every result back until its
     * connection times out. The requests run outside the caller's scope because a blocking HTTP
     * call cannot be cancelled, and a scope would wait for it.
     */
    private suspend fun askSources(
        sources: List<NovelSource>,
        ask: suspend (NovelSource) -> List<ExploreItem>
    ): List<Pair<NovelSource, Result<List<ExploreItem>>>> {
        val scope = CoroutineScope(currentCoroutineContext().minusKey(Job) + SupervisorJob())
        val firstItems = CompletableDeferred<Unit>()
        val requests = sources.map { source ->
            scope.async {
                runCatching { ask(source) }.onSuccess { if (it.isNotEmpty()) firstItems.complete(Unit) }
            }
        }
        scope.launch {
            requests.joinAll()
            firstItems.complete(Unit)
        }
        try {
            firstItems.await()
            withTimeoutOrNull(STRAGGLER_GRACE_MS) { requests.joinAll() }
            return sources.zip(requests) { source, request ->
                source to if (request.isCompleted) request.await() else Result.failure(IOException("No answer in time"))
            }
        } finally {
            scope.cancel()
        }
    }

    private fun filterSources(sourceName: String?): List<NovelSource> {
        return if (sourceName == null) enabledSources else enabledSources.filter { it.name == sourceName }
    }

    private suspend fun loadNovelsWithTagIntersection(
        source: NovelSource,
        mode: BrowseMode,
        page: Int,
        tags: List<String>
    ): List<ExploreItem> = coroutineScope {
        val perTagResults = tags.map { tag ->
            async { runCatching { source.getNovels(mode, page, listOf(tag)) }.getOrDefault(emptyList()) }
        }.awaitAll()

        intersectByUrl(perTagResults)
    }

    private fun intersectByUrl(resultSets: List<List<ExploreItem>>): List<ExploreItem> {
        if (resultSets.isEmpty() || resultSets.any { it.isEmpty() }) return emptyList()

        val commonUrls = resultSets
            .map { it.map(ExploreItem::url).toSet() }
            .reduce { acc, urls -> acc.intersect(urls) }

        return resultSets.first().filter { it.url in commonUrls }
    }

    fun inferSourceName(url: String): String = inferSourceNameFromUrl(url)

    fun inferBaseNovelUrl(url: String): String = inferBaseNovelUrlFromUrl(url)

    fun getSourceNames(): List<String> = enabledSources.map { it.name }
}
