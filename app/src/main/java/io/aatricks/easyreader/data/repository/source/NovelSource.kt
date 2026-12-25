package io.aatricks.easyreader.data.repository.source

import androidx.annotation.StringRes
import io.aatricks.easyreader.R
import io.aatricks.easyreader.data.model.ExploreItem

enum class BrowseMode(@StringRes val labelRes: Int) {
    POPULAR(R.string.browse_popular),
    LATEST(R.string.browse_latest),
    NEW(R.string.browse_new)
}

interface NovelSource {
    val name: String
    val baseUrl: String

    /**
     * Parser version. Bump whenever the source's HTML structure changes in a way that
     * required code changes here. Surfaced in logs so a deployed app can be cross-checked
     * against the version reporters expect, and reserved as the hook for a future remote
     * kill-switch ("only enable v >= X").
     */
    val version: String

    /**
     * True when search results carry an up-to-date chapter count. The update check then reads that
     * instead of the series page.
     */
    val listsChapterCounts: Boolean get() = false

    suspend fun getPopularNovels(page: Int = 1, tags: List<String> = emptyList()): List<ExploreItem>

    /**
     * Browse mode aware fetch. Default falls back to popular for sources that don't differentiate.
     */
    suspend fun getNovels(
        mode: BrowseMode,
        page: Int = 1,
        tags: List<String> = emptyList()
    ): List<ExploreItem> = getPopularNovels(page, tags)

    suspend fun searchNovels(query: String, page: Int = 1): List<ExploreItem>
    suspend fun getNovelDetails(url: String): ExploreItem
    suspend fun getTags(): List<String> = emptyList()
}
