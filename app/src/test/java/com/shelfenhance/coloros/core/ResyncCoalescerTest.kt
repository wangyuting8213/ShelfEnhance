package com.shelfenhance.coloros.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ResyncCoalescerTest {

    @Test
    fun `rapid schedule calls coalesce into single execution with latest reason`() {
        val executor = Executors.newSingleThreadScheduledExecutor()
        try {
            val count = AtomicInteger(0)
            val reasons = CopyOnWriteArrayList<String>()
            val firstLatch = CountDownLatch(1)
            val coalescer = ResyncCoalescer(executor, delayMs = 120L) { reason ->
                count.incrementAndGet()
                reasons.add(reason)
                firstLatch.countDown()
            }

            repeat(5) { idx ->
                coalescer.schedule("change-$idx")
                Thread.sleep(15L)
            }

            assertTrue("expected coalesced execution", firstLatch.await(2, TimeUnit.SECONDS))
            Thread.sleep(220L)
            assertEquals(1, count.get())
            assertEquals(listOf("change-4"), reasons.toList())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `schedule after window fires again`() {
        val executor = Executors.newSingleThreadScheduledExecutor()
        try {
            val firstLatch = CountDownLatch(1)
            val secondLatch = CountDownLatch(2)
            val reasons = CopyOnWriteArrayList<String>()
            val coalescer = ResyncCoalescer(executor, delayMs = 60L) { reason ->
                reasons.add(reason)
                firstLatch.countDown()
                secondLatch.countDown()
            }

            coalescer.schedule("first")
            assertTrue("first execution timed out", firstLatch.await(2, TimeUnit.SECONDS))

            coalescer.schedule("second")
            assertTrue("second execution timed out", secondLatch.await(2, TimeUnit.SECONDS))
            assertEquals(listOf("first", "second"), reasons.toList())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `cancelPending prevents scheduled execution`() {
        val executor = Executors.newSingleThreadScheduledExecutor()
        try {
            val latch = CountDownLatch(1)
            val coalescer = ResyncCoalescer(executor, delayMs = 120L) {
                latch.countDown()
            }

            coalescer.schedule("will-cancel")
            coalescer.cancelPending()

            assertFalse("canceled task should not run", latch.await(300L, TimeUnit.MILLISECONDS))
        } finally {
            executor.shutdownNow()
        }
    }
}
