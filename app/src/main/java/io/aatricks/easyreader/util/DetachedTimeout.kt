package io.aatricks.easyreader.util

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Null when [block] has not answered in [timeoutMs]. It runs in the receiver scope, not the
 * caller's, because a blocking HTTP call cannot be cancelled: a plain `withTimeoutOrNull` around one
 * still waits for the socket to give up.
 */
internal suspend fun <T> CoroutineScope.awaitAtMost(timeoutMs: Long, block: suspend () -> T): T? {
    val request = async { block() }
    return try {
        withTimeoutOrNull(timeoutMs) { request.await() }
    } finally {
        request.cancel()
    }
}
