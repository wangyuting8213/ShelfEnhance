package com.shelfenhance.coloros.core

import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Trailing-edge debouncer that coalesces rapid resync triggers into a single execution
 * carrying the most recent trigger reason.
 */
class ResyncCoalescer(
    private val executor: ScheduledExecutorService,
    private val delayMs: Long = DEFAULT_DELAY_MS,
    private val action: (reason: String) -> Unit
) {
    companion object {
        const val DEFAULT_DELAY_MS = 350L
    }

    private val lock = Any()
    private var pendingTask: ScheduledFuture<*>? = null
    private var latestReason: String = ""
    private var generation: Long = 0L

    fun schedule(reason: String, delayOverrideMs: Long = delayMs) {
        val safeDelayMs = delayOverrideMs.coerceAtLeast(0L)
        synchronized(lock) {
            latestReason = reason
            val myGen = ++generation
            pendingTask?.cancel(false)
            pendingTask = executor.schedule(
                Runnable {
                    val runReason = synchronized(lock) {
                        if (generation != myGen) {
                            null
                        } else {
                            pendingTask = null
                            latestReason
                        }
                    } ?: return@Runnable
                    action(runReason)
                },
                safeDelayMs,
                TimeUnit.MILLISECONDS
            )
        }
    }

    fun cancelPending() {
        synchronized(lock) {
            generation++
            pendingTask?.cancel(false)
            pendingTask = null
        }
    }
}
