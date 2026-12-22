package io.aatricks.easyreader.util

import io.aatricks.easyreader.data.model.ChapterInfo
import io.aatricks.easyreader.data.model.ExploreItem

internal fun normalizeChapterList(chapters: List<ChapterInfo>): List<ChapterInfo> {
    return chapters.asSequence()
        .mapNotNull { chapter ->
            val normalizedUrl = chapter.url.trim()
            if (normalizedUrl.isBlank()) {
                null
            } else {
                chapter.copy(
                    title = chapter.title.trim(),
                    url = normalizedUrl
                )
            }
        }
        .distinctBy { it.url }
        .toList()
}

internal fun normalizeChapterUrl(url: String): String {
    val trimmed = url.trim()
    if (trimmed.isBlank() || trimmed.startsWith("file://") || trimmed.startsWith("content://")) {
        return trimmed
    }
    return runCatching {
        val uri = java.net.URI(trimmed)
        val scheme = uri.scheme?.lowercase() ?: "https"
        val host = uri.host?.lowercase()?.removePrefix("www.") ?: ""
        val rawPath = uri.path?.trimEnd('/') ?: ""
        val path = if (isAsuraHost(host)) stripAsuraToken(rawPath) else rawPath
        if (host.isNotBlank()) "$scheme://$host$path" else trimmed.trimEnd('/')
    }.getOrDefault(trimmed.trimEnd('/'))
}

internal fun areChapterUrlsMatching(url1: String?, url2: String?): Boolean {
    if (url1.isNullOrBlank() || url2.isNullOrBlank()) return false
    // The list scans below call this once per chapter and normalizeChapterUrl costs two URI
    // parses, so an identical pair short-circuits before any normalization happens.
    return url1 == url2 || chapterMatchKey(url1) == chapterMatchKey(url2)
}

/**
 * Key two chapter URLs match on. Equality here is exactly [areChapterUrlsMatching]: scheme, `www.`
 * and trailing-slash insensitive. Index on it wherever two lists meet; matching them pairwise costs
 * two URI parses per pair.
 */
internal fun chapterMatchKey(url: String): String = normalizeChapterUrl(url).substringAfter("://")

private fun indexOfChapterUrl(chapters: List<ChapterInfo>, url: String): Int {
    if (url.isBlank()) return -1
    return chapters.indexOfFirst { it.url == url }.takeIf { it >= 0 }
        ?: chapterMatchKey(url).let { key ->
            chapters.indexOfFirst { it.url.isNotBlank() && chapterMatchKey(it.url) == key }
        }
}

internal fun matchChapterIndex(chapters: List<ChapterInfo>, targetUrl: String?, targetTitle: String? = null): Int {
    if (chapters.isEmpty() || (targetUrl.isNullOrBlank() && targetTitle.isNullOrBlank())) return -1
    val exactIndex = targetUrl?.let { indexOfChapterUrl(chapters, it) } ?: -1

    val targetNumber = (targetTitle ?: targetUrl)?.let { TextUtils.extractChapterNumber(it) }
    return when {
        exactIndex >= 0 -> exactIndex
        targetNumber != null -> chapters.indexOfFirst {
            it.number == targetNumber ||
                TextUtils.extractChapterNumber(it.title) == targetNumber ||
                TextUtils.extractChapterNumber(it.url) == targetNumber
        }
        else -> -1
    }
}

/**
 * The authoritative chapter label is the one parsed from the source's chapter list
 * (e.g. "Chapter 102 - ..."), not one guessed from the reading URL: Novelight's
 * `/book/chapter/{id}` URLs carry an opaque id, so URL-derived numbering shows the id instead of
 * the chapter number. Returns the matching chapter's list title only when that list entry has a
 * definite number that differs from [currentLabel]'s — a no-op for sources whose URL already yields
 * the right number, and null when the url isn't in the (possibly not-yet-loaded) list so the caller
 * keeps its own label.
 */
internal fun resolveChapterLabelFromList(
    url: String,
    currentLabel: String,
    chapters: List<ChapterInfo>
): String? {
    val match = chapters.getOrNull(indexOfChapterUrl(chapters, url.trim()))
    val listNumber = match?.let { it.number ?: TextUtils.extractChapterNumber(it.title) }
    val differs = listNumber != null && TextUtils.extractChapterNumber(currentLabel) != listNumber
    return match?.title?.let(TextUtils::stripSiteBoilerplate)?.takeIf { it.isNotBlank() && differs }
}

private fun formatChapterNum(n: Double): String =
    if (n % 1.0 == 0.0) n.toInt().toString() else n.toString()

/**
 * Heal a stored `currentChapter` label whose number came from a Novelight `/book/chapter/{id}` URL
 * (the id, not the chapter number). Given the current reading [currentUrl] and the authoritative
 * [chapters] list, swap the label's number for the list's real one, preserving whatever prefix the
 * label uses ("Chapter 141313" -> "Chapter 102", "141313" -> "102"). Returns null when the url isn't
 * in the list or the number is already correct, so the caller leaves the stored value untouched.
 */
internal fun healCurrentChapterLabel(
    currentChapter: String,
    currentUrl: String?,
    chapters: List<ChapterInfo>
): String? {
    val listNumber = currentUrl
        ?.let { url -> chapters.getOrNull(indexOfChapterUrl(chapters, url)) }
        ?.number
    val currentNumber = TextUtils.extractChapterNumber(currentChapter)
    if (listNumber == null || currentNumber == listNumber) return null
    val listStr = formatChapterNum(listNumber)
    return currentNumber
        ?.let { currentChapter.replaceFirst(formatChapterNum(it), listStr) }
        ?: "Chapter $listStr"
}

internal fun normalizeExploreItemDetails(item: ExploreItem): ExploreItem {
    val normalizedChapters = normalizeChapterList(item.chapters)
    val normalizedReadingUrl = item.readingUrl?.trim().takeUnless { it.isNullOrBlank() }

    return item.copy(
        chapterCount = if (normalizedChapters.isNotEmpty()) normalizedChapters.size else item.chapterCount,
        readingUrl = normalizedReadingUrl ?: normalizedChapters.firstOrNull()?.url,
        chapters = normalizedChapters
    )
}
