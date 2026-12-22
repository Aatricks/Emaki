package io.aatricks.easyreader.data.repository.source

import io.aatricks.easyreader.data.local.PreferencesManager
import io.aatricks.easyreader.data.model.ChapterInfo
import io.aatricks.easyreader.data.model.ExploreItem
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URLEncoder
import javax.inject.Inject

/**
 * Official translations. Only the opening chapters of a novel are free; the rest need an account
 * on the site, so they are left out of the chapter list instead of opening as teasers.
 */
class WuxiaWorldSource @Inject constructor(
    override val preferencesManager: PreferencesManager,
    override val okHttpClient: okhttp3.OkHttpClient
) : BaseJsoupSource(preferencesManager, okHttpClient) {
    override val name = "WuxiaWorld"
    override val baseUrl = "https://www.wuxiaworld.com"
    override val version = "1.0.0"
    override val userAgent = "Mozilla/5.0"

    override suspend fun getPopularNovels(page: Int, tags: List<String>): List<ExploreItem> =
        getNovels(BrowseMode.POPULAR, page, tags)

    // The site has no popularity order to ask for, so POPULAR is its catalogue in site order. Its
    // front list is the newest novels, and has a single page.
    override suspend fun getNovels(mode: BrowseMode, page: Int, tags: List<String>): List<ExploreItem> = io {
        when {
            tags.isNotEmpty() -> emptyList()
            mode == BrowseMode.POPULAR -> parseNovels(JSONObject(fetchBody("$baseUrl/api/novels?page=$page")))
            page > 1 -> emptyList()
            else -> parseNewest(getDocument("$baseUrl/novels"))
        }
    }

    override suspend fun searchNovels(query: String, page: Int): List<ExploreItem> = io {
        if (page > 1) {
            emptyList()
        } else {
            parseNovels(JSONObject(fetchBody("$baseUrl/api/novels/search?query=${URLEncoder.encode(query, "UTF-8")}")))
        }
    }

    override suspend fun getNovelDetails(url: String): ExploreItem = io {
        val novel = pageState(getDocument(url), "novel")?.optJSONObject("item")
            ?: throw java.io.IOException("Novel data missing on page")
        val total = novel.optJSONObject("chapterInfo")?.optJSONObject("chapterCount")?.optInt("value") ?: 0
        val chapters = freeChapters(novel, url.trimEnd('/'), total)
        toItem(novel).copy(
            url = url,
            author = novel.wrapped("authorName"),
            summary = listOfNotNull(
                novel.wrapped("synopsis")?.let { Jsoup.parse(it).text() },
                "Free on $name: ${chapters.size} of $total chapters."
            ).joinToString("\n\n"),
            chapterCount = chapters.size,
            readingUrl = chapters.firstOrNull()?.url,
            chapters = chapters
        )
    }

    /**
     * The page names only the first and last chapter. Free ones can still be listed when the first
     * is number 1 of an unbroken "x-chapter-N" series; for novels split into volumes the numbering
     * restarts, so only the first chapter is certain.
     */
    private fun freeChapters(novel: JSONObject, novelUrl: String, total: Int): List<ChapterInfo> {
        val pricing = novel.optJSONObject("series")?.optJSONObject("pricingModel")?.optJSONObject("pricing")
        val free = pricing?.optJSONObject(pricing.optString("oneofKind"))
            ?.optJSONObject("freeChapters")?.optInt("units") ?: 0
        val first = novel.optJSONObject("chapterInfo")?.optJSONObject("firstChapter")
        val firstSlug = first?.optString("slug").orEmpty()
        return when {
            free <= 0 || firstSlug.isBlank() -> emptyList()
            UNBROKEN_SERIES_REGEX.matches(firstSlug) -> (1..minOf(free, total)).map { number ->
                ChapterInfo("Chapter $number", "$novelUrl/${firstSlug.dropLast(1)}$number", number.toDouble())
            }
            else -> listOf(ChapterInfo(first?.optString("name").orEmpty(), "$novelUrl/$firstSlug"))
        }
    }

    private fun parseNewest(document: Document): List<ExploreItem> {
        val pages = pageState(document, "novels")?.optJSONArray("pages")
        return pages?.optJSONObject(0)?.let(::parseNovels).orEmpty()
    }

    private fun parseNovels(page: JSONObject): List<ExploreItem> =
        page.optJSONArray("items").objects()
            .filter { it.optBoolean("visible", true) && it.optString("slug").isNotBlank() }
            .map(::toItem)

    private fun toItem(novel: JSONObject) = ExploreItem(
        title = novel.optString("name"),
        url = "$baseUrl/novel/${novel.optString("slug")}",
        coverUrl = novel.wrapped("coverUrl"),
        source = name,
        genres = novel.optJSONArray("genres")?.let { genres ->
            (0 until genres.length()).mapNotNull { genres.opt(it) as? String }
        }.orEmpty()
    )

    /** The query result named [key] in the state the site renders into its own pages. */
    private fun pageState(document: Document, key: String): JSONObject? {
        val script = document.select("script").firstOrNull { STATE_VARIABLE in it.data() }?.data() ?: return null
        val state = JSONTokener(script.substringAfter(STATE_VARIABLE).substringAfter('=')).nextValue() as? JSONObject
        return state?.optJSONArray("queries").objects()
            .firstOrNull { it.optJSONArray("queryKey")?.optString(0) == key }
            ?.optJSONObject("state")?.optJSONObject("data")
    }

    private companion object {
        const val STATE_VARIABLE = "__REACT_QUERY_STATE__"
        val UNBROKEN_SERIES_REGEX = Regex("[a-z]+-chapter-1")
    }
}

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

// The JSON API gives plain strings; the page state wraps the same fields in {"value": ...}.
private fun JSONObject.wrapped(key: String): String? =
    (optJSONObject(key)?.optString("value") ?: opt(key) as? String)?.takeIf { it.isNotBlank() }
