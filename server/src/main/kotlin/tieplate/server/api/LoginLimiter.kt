package tieplate.server.api

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/** Slows password guessing: at most [maxFailures] failed logins per key in [window]. */
class LoginLimiter(
    private val clock: Clock,
    private val maxFailures: Int = 10,
    private val window: Duration = Duration.ofMinutes(15),
) {
    private val failures = ConcurrentHashMap<String, ArrayDeque<Instant>>()

    fun blocked(key: String): Boolean {
        val q = failures[key] ?: return false
        synchronized(q) {
            prune(q)
            return q.size >= maxFailures
        }
    }

    fun failed(key: String) {
        val q = failures.computeIfAbsent(key) { ArrayDeque() }
        synchronized(q) {
            prune(q)
            q.addLast(clock.instant())
        }
    }

    fun succeeded(key: String) {
        failures.remove(key)
    }

    private fun prune(q: ArrayDeque<Instant>) {
        val cutoff = clock.instant().minus(window)
        while (q.isNotEmpty() && q.first().isBefore(cutoff)) q.removeFirst()
    }
}
