package io.aatricks.easyreader.data.repository

import io.aatricks.easyreader.data.model.ChapterInfo
import io.aatricks.easyreader.data.model.LIBRARY_FINISHED_CHAPTER_TOLERANCE
import io.aatricks.easyreader.data.model.LibraryItem
import io.aatricks.easyreader.data.model.hasFinishedProgress
import io.aatricks.easyreader.data.model.resolvedChapterNumber
import io.aatricks.easyreader.util.TextUtils

/**
 * True when [marker] had finished the newest of the [previousTotal] chapters known before this
 * check. Extras such as 10.5 make the total larger than the last chapter's number, so the place in
 * [chapters] decides; a source that only gives a count gets the tolerance the reading status uses.
 */
internal fun wasCaughtUp(marker: LibraryItem, previousTotal: Int, chapters: List<ChapterInfo>): Boolean {
    val markerNumber = marker.resolvedChapterNumber()
    if (previousTotal <= 0 || markerNumber == null || !marker.hasFinishedProgress()) return false
    val reached = if (chapters.isEmpty()) {
        markerNumber + LIBRARY_FINISHED_CHAPTER_TOLERANCE
    } else {
        maxOf(markerNumber, chapters.count { it.isAtOrBefore(markerNumber) }.toDouble())
    }
    return reached >= previousTotal
}

private fun ChapterInfo.isAtOrBefore(chapterNumber: Double): Boolean {
    val ownNumber = number ?: TextUtils.extractChapterNumber(title) ?: TextUtils.extractChapterNumber(url)
    return ownNumber != null && ownNumber <= chapterNumber
}
