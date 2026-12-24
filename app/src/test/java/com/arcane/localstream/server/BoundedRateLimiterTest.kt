package com.arcane.localstream.server

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class BoundedRateLimiterTest {
    @Test
    fun enforcesPerClientWindowAndResetsAfterWindow() {
        val limiter = BoundedRateLimiter(maxClients = 2, maxRequestsPerWindow = 2, windowMs = 1_000, staleAfterMs = 2_000)
        assertEquals(BoundedRateLimiter.Decision.ALLOWED, limiter.check("a", 10_000))
        assertEquals(BoundedRateLimiter.Decision.ALLOWED, limiter.check("a", 10_001))
        assertEquals(BoundedRateLimiter.Decision.RATE_LIMITED, limiter.check("a", 10_002))
        assertEquals(BoundedRateLimiter.Decision.ALLOWED, limiter.check("a", 11_000))
    }

    @Test
    fun prunesExpiredClientsBeforeRejectingNewClient() {
        val limiter = BoundedRateLimiter(maxClients = 1, maxRequestsPerWindow = 10, windowMs = 1_000, staleAfterMs = 2_000)
        assertEquals(BoundedRateLimiter.Decision.ALLOWED, limiter.check("old", 1_000))
        assertEquals(BoundedRateLimiter.Decision.ALLOWED, limiter.check("new", 4_000))
        assertEquals(1, limiter.trackedClientCount())
    }

    @Test
    fun refusesNewClientsAtHardCapacity() {
        val limiter = BoundedRateLimiter(maxClients = 2, maxRequestsPerWindow = 10, windowMs = 1_000, staleAfterMs = 2_000)
        assertEquals(BoundedRateLimiter.Decision.ALLOWED, limiter.check("a", 10_000))
        assertEquals(BoundedRateLimiter.Decision.ALLOWED, limiter.check("b", 10_000))
        assertEquals(BoundedRateLimiter.Decision.CAPACITY, limiter.check("c", 10_000))
        assertEquals(2, limiter.trackedClientCount())
    }

    @Test
    fun concurrentNewClientsNeverExceedConfiguredCapacity() {
        val maxClients = 32
        val attempts = 128
        val limiter = BoundedRateLimiter(maxClients = maxClients, maxRequestsPerWindow = 10, windowMs = 1_000, staleAfterMs = 2_000)
        val pool = Executors.newFixedThreadPool(16)
        val ready = CountDownLatch(attempts)
        val start = CountDownLatch(1)
        val allowed = AtomicInteger()
        try {
            repeat(attempts) { index ->
                pool.execute {
                    ready.countDown()
                    start.await()
                    if (limiter.check("client-$index", 10_000) == BoundedRateLimiter.Decision.ALLOWED) {
                        allowed.incrementAndGet()
                    }
                }
            }
            assertEquals(true, ready.await(5, TimeUnit.SECONDS))
            start.countDown()
            pool.shutdown()
            assertEquals(true, pool.awaitTermination(5, TimeUnit.SECONDS))
            assertEquals(maxClients, allowed.get())
            assertEquals(maxClients, limiter.trackedClientCount())
        } finally {
            pool.shutdownNow()
        }
    }
}
