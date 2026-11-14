package io.aatricks.easyreader.ui.screens.reader

import io.aatricks.easyreader.data.model.ChapterContent
import io.aatricks.easyreader.data.model.ContentElement
import io.aatricks.easyreader.ui.components.readerImageSliceCount
import io.aatricks.easyreader.ui.viewmodel.stableContentElementKey

internal sealed interface RenderPayload {
    data class Element(val element: ContentElement) : RenderPayload
    data class Tile(
        val imageUrl: String,
        val pageUrl: String,
        val sliceAspect: Float,
        val tileIndex: Int,
        val tileCount: Int
    ) : RenderPayload
}

internal data class ReaderRenderItem(
    val key: String,
    val sourceElementIndex: Int,
    val payload: RenderPayload,
    val tileIndex: Int? = null,
    val tileCount: Int? = null
)

// A manhwa strip is rendered edge to edge with no paragraph spacing and pinch-zoom on, which
// ruins a prose chapter that merely happens to carry a few images. The ratio is the real gate:
// a chapter is only image-led when images outnumber text at least two to one, so a novel on a
// "webtoon" domain keeps its margins while a 40-image chapter with 15 credit lines does not.
private const val MANHWA_IMAGE_TO_TEXT_RATIO = 2
private const val MANHWA_MIN_IMAGES = 3

internal fun isManhwaLayout(content: ChapterContent): Boolean {
    val imageCount = content.getImageCount()
    val textCount = content.getTextCount()
    if (imageCount <= textCount * MANHWA_IMAGE_TO_TEXT_RATIO) return false
    val isManhwaByUrl = content.url.contains("manhwa", ignoreCase = true) ||
        content.url.contains("webtoon", ignoreCase = true)
    return isManhwaByUrl || imageCount >= MANHWA_MIN_IMAGES
}

internal fun buildReaderRenderItems(
    content: ChapterContent,
    isManhwa: Boolean,
    screenWidthPx: Int,
    dimensionResolver: (String) -> Pair<Int, Int>? = { null }
): List<ReaderRenderItem> {
    if (content.paragraphs.isEmpty()) return emptyList()
    val result = ArrayList<ReaderRenderItem>()
    content.paragraphs.forEachIndexed { sourceIndex, element ->
        val elementKey = stableContentElementKey(content.url, sourceIndex, element)
        if (element is ContentElement.Image && isManhwa && element.side == ContentElement.Image.Side.FULL) {
            val resolved = dimensionResolver(element.url)
            val imgW = resolved?.first ?: element.width
            val imgH = resolved?.second ?: element.height
            val sliceCount = readerImageSliceCount(screenWidthPx, imgW, imgH)
            if (sliceCount > 1 && imgW > 0 && imgH > 0) {
                val sliceAspect = imgW.toFloat() / (imgH.toFloat() / sliceCount)
                for (t in 0 until sliceCount) {
                    val tileKey = "$elementKey#$t/$sliceCount"
                    result.add(
                        ReaderRenderItem(
                            key = tileKey,
                            sourceElementIndex = sourceIndex,
                            payload = RenderPayload.Tile(
                                imageUrl = element.url,
                                pageUrl = content.url,
                                sliceAspect = sliceAspect,
                                tileIndex = t,
                                tileCount = sliceCount
                            ),
                            tileIndex = t,
                            tileCount = sliceCount
                        )
                    )
                }
                return@forEachIndexed
            }
        }
        result.add(
            ReaderRenderItem(
                key = elementKey,
                sourceElementIndex = sourceIndex,
                payload = RenderPayload.Element(element),
                tileIndex = null,
                tileCount = null
            )
        )
    }
    return result
}

internal fun findRenderIndexForSource(
    renderItems: List<ReaderRenderItem>,
    sourceIndex: Int,
    sourceOffsetFraction: Float
): Pair<Int, Float> {
    val matchingItems = renderItems.filter { it.sourceElementIndex == sourceIndex }
    return when {
        renderItems.isEmpty() -> 0 to 0f
        matchingItems.isEmpty() -> fallbackRenderPosition(renderItems, sourceIndex)
        matchingItems.first().tileCount?.let { it > 1 } == true -> {
            val firstRenderIndex = renderItems.indexOf(matchingItems.first())
            tiledRenderPosition(firstRenderIndex, matchingItems.first().tileCount!!, sourceOffsetFraction)
        }
        else -> renderItems.indexOf(matchingItems.first()) to sourceOffsetFraction.coerceIn(0f, 1f)
    }
}

private fun fallbackRenderPosition(renderItems: List<ReaderRenderItem>, sourceIndex: Int): Pair<Int, Float> {
    val maxSourceIndex = renderItems.last().sourceElementIndex
    val clampedSource = sourceIndex.coerceIn(0, maxSourceIndex)
    val fallback = renderItems.indexOfFirst { it.sourceElementIndex >= clampedSource }
    return (if (fallback >= 0) fallback else renderItems.lastIndex) to 0f
}

private fun tiledRenderPosition(firstRenderIndex: Int, tileCount: Int, sourceOffsetFraction: Float): Pair<Int, Float> {
    val clampedFraction = sourceOffsetFraction.coerceIn(0f, 1f)
    val targetTileIndex = (clampedFraction * tileCount).toInt().coerceIn(0, tileCount - 1)
    return (firstRenderIndex + targetTileIndex) to (clampedFraction * tileCount - targetTileIndex)
}

// The list tracks its position by item key, so a rebuild that leaves the same key at the same
// index needs no scroll. A programmatic scroll there only cancels a fling in progress.
internal fun renderPositionSurvives(
    previous: List<ReaderRenderItem>,
    current: List<ReaderRenderItem>,
    renderIndex: Int
): Boolean {
    val previousKey = previous.getOrNull(renderIndex)?.key
    return previousKey != null && previousKey == current.getOrNull(renderIndex)?.key
}

internal fun findSourcePositionForRender(
    renderItems: List<ReaderRenderItem>,
    renderIndex: Int,
    localOffsetFraction: Float
): Pair<Int, Float> {
    return if (renderItems.isEmpty()) {
        0 to 0f
    } else {
        val item = renderItems[renderIndex.coerceIn(0, renderItems.lastIndex)]
        val localFraction = localOffsetFraction.coerceIn(0f, 1f)
        val sourceFraction = if (item.tileIndex != null && item.tileCount != null && item.tileCount > 1) {
            (item.tileIndex + localFraction) / item.tileCount.toFloat()
        } else {
            localFraction
        }
        item.sourceElementIndex to sourceFraction
    }
}
