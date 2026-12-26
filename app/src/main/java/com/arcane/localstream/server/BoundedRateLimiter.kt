package com.arcane.localstream.server

/**
 * Fixed-window per-client limiter with a strict client-state ceiling.
 * All mutations are synchronized so concurrent first-seen clients cannot exceed maxClients.
 */
class BoundedRateLimiter(
    private val maxClients: Int = 4_096,
    private val maxRequestsPerWindow: Int = 240,
    private val windowMs: Long = 60_000L,
    private val staleAfterMs: Long = 120_000L
) {
    enum class Decision { ALLOWED, RATE_LIMITED, CAPACITY }

    private data class Window(val startedAtMs: Long, val count: Int)
    private val windows = HashMap<String, Window>()

    init {
        require(maxClients > 0)
        require(maxRequestsPerWindow > 0)
        require(windowMs > 0L)
        require(staleAfterMs >= windowMs)
    }

    @Synchronized
    fun check(clientId: String, nowMs: Long): Decision {
        require(clientId.isNotBlank())
        val previous = windows[clientId]
        if (previous == null && windows.size >= maxClients) {
            val staleBefore = nowMs - staleAfterMs
            val iterator = windows.entries.iterator()
            while (iterator.hasNext()) {
                if (iterator.next().value.startedAtMs < staleBefore) iterator.remove()
            }
        }

        val current = windows[clientId]
        if (current == null) {
            if (windows.size >= maxClients) return Decision.CAPACITY
            windows[clientId] = Window(nowMs, 1)
            return Decision.ALLOWED
        }
        if (nowMs - current.startedAtMs >= windowMs || nowMs < current.startedAtMs) {
            windows[clientId] = Window(nowMs, 1)
            return Decision.ALLOWED
        }
        if (current.count >= maxRequestsPerWindow) return Decision.RATE_LIMITED
        windows[clientId] = current.copy(count = current.count + 1)
        return Decision.ALLOWED
    }

    @Synchronized
    fun trackedClientCount(): Int = windows.size
}
