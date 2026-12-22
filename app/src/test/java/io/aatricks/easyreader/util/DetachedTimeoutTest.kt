package io.aatricks.easyreader.util

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DetachedTimeoutTest {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    @Test
    fun `a blocking call does not hold the caller past the timeout`() = runBlocking {
        val startedAt = System.nanoTime()
        assertNull(scope.awaitAtMost(50) { Thread.sleep(BLOCKED_MS) })
        assertTrue((System.nanoTime() - startedAt) / 1_000_000 < BLOCKED_MS)
    }

    @Test
    fun `an answer in time is returned`() = runBlocking {
        assertEquals("ok", scope.awaitAtMost(BLOCKED_MS) { "ok" })
    }

    private companion object {
        const val BLOCKED_MS = 3_000L
    }
}
