package com.arvinsyt.loomfeed.core.data

import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class RequestConcurrencyLimiter(
    maxConcurrentRequests: Int = DEFAULT_MAX_CONCURRENT_REQUESTS,
    private val maxConcurrentPerHost: Int = DEFAULT_MAX_CONCURRENT_PER_HOST,
) {
    private val globalSemaphore = Semaphore(maxConcurrentRequests)
    private val hostSemaphores = ConcurrentHashMap<String, Semaphore>()

    suspend fun <T> withPermit(url: String, block: suspend () -> T): T {
        val hostKey = runCatching { URI(url).host?.lowercase(Locale.ROOT) }.getOrNull().orEmpty()
        val hostSemaphore = hostSemaphores.computeIfAbsent(hostKey) { Semaphore(maxConcurrentPerHost) }
        // Acquire per-host permit BEFORE global permit so queued requests for one host
        // never occupy global slots and starve requests targeting other hosts.
        return hostSemaphore.withPermit {
            globalSemaphore.withPermit {
                block()
            }
        }
    }

    companion object {
        const val DEFAULT_MAX_CONCURRENT_REQUESTS = 6
        const val DEFAULT_MAX_CONCURRENT_PER_HOST = 2
    }
}
