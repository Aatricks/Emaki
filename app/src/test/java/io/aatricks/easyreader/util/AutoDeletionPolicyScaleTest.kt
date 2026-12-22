package io.aatricks.easyreader.util

import io.aatricks.easyreader.data.model.ChapterInfo
import io.aatricks.easyreader.data.model.ContentType
import io.aatricks.easyreader.data.model.LibraryItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoDeletionPolicyScaleTest {

    @Test
    fun `cleanup plan stays cheap for a long series and a big library`() {
        val chapters = List(SIZE) { ChapterInfo("Chapter $it", "https://example.com/a/chapter/$it", it.toDouble()) }
        val library = List(SIZE) {
            LibraryItem(
                id = "$it",
                title = "Other - Chapter $it",
                url = "https://example.com/b/chapter/$it",
                contentType = ContentType.WEB
            )
        }

        val startedAt = System.nanoTime()
        val plan = computeDownloadCleanup(library, chapters, "A", chapters.last().url, (SIZE - 1).toDouble())
        val elapsedMs = (System.nanoTime() - startedAt) / NANOS_PER_MS
        println("cleanup plan elapsedMs=$elapsedMs")

        assertEquals(SIZE - 2, plan.speculativeCacheUrls.size)
        // The pairwise scan this guards against took seconds even on a desktop JVM.
        assertTrue("took ${elapsedMs}ms", elapsedMs < MAX_ELAPSED_MS)
    }

    private companion object {
        const val SIZE = 1_000
        const val NANOS_PER_MS = 1_000_000L
        const val MAX_ELAPSED_MS = 500L
    }
}
