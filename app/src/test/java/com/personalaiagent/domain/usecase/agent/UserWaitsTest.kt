package com.personalaiagent.domain.usecase.agent

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The flag the run watchdog reads to tell "thinking" from "waiting for a human". */
class UserWaitsTest {

    @Test
    fun `holding marks a human wait and releases it`() = runTest {
        val waits = UserWaits()
        val gate = CompletableDeferred<Unit>()
        val job = async { waits.hold { gate.await() } }

        assertEquals(1, waits.count.first { it > 0 })
        assertTrue(waits.waiting)

        gate.complete(Unit)
        job.await()
        assertFalse(waits.waiting)
        assertTrue(waits.idle())
    }

    @Test
    fun `two waits at once keep the flag up until both finish`() = runTest {
        val waits = UserWaits()
        val first = CompletableDeferred<Unit>()
        val second = CompletableDeferred<Unit>()
        val a = async { waits.hold { first.await() } }
        val b = async { waits.hold { second.await() } }

        assertEquals(2, waits.count.first { it == 2 })
        first.complete(Unit)
        a.await()
        assertTrue(waits.waiting)
        second.complete(Unit)
        b.await()
        assertEquals(0, waits.count.value)
    }

    @Test
    fun `cancelling the wait does not leave the flag stuck`() = runTest {
        val waits = UserWaits()
        val job = async { waits.hold { awaitCancellation() } }
        waits.count.first { it > 0 }
        assertTrue(waits.waiting)

        job.cancel()
        job.join()
        assertFalse(waits.waiting)
    }

    @Test
    fun `a throwing block still releases the flag`() = runTest {
        val waits = UserWaits()
        runCatching { waits.hold<Unit> { throw IllegalStateException("boom") } }
        assertFalse(waits.waiting)
    }
}
