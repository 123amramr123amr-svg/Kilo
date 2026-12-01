package com.personalaiagent.domain.usecase.agent

import com.personalaiagent.domain.usecase.FakeSettingsRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The gate between the model's decision and the file on disk. */
class ChangeBrokerTest {

    @Test
    fun `the diff dialog counts as a human wait, not a stalled run`() = runTest {
        val waits = UserWaits()
        val broker = ChangeBroker(FakeSettingsRepository(), waits)
        val request = async { broker.request("write_file", "a.txt", null, "x") }

        broker.pending.first { it != null }
        assertTrue("the watchdog must not time out while the user reads", waits.waiting)

        broker.approve()
        assertTrue(request.await())
        assertFalse("the flag must drop the moment the run resumes", waits.waiting)
    }

    @Test
    fun `nothing is written until the user approves`() = runTest {
        val broker = ChangeBroker(FakeSettingsRepository())
        val request = async { broker.request("write_file", "a.txt", "old", "new") }

        val shown = broker.pending.first { it != null }!!
        assertEquals("a.txt", shown.path)
        assertTrue(shown.diff.hasChanges)

        broker.approve()
        assertTrue(request.await())
        assertNull(broker.pending.value)
    }

    @Test
    fun `rejecting refuses the change`() = runTest {
        val broker = ChangeBroker(FakeSettingsRepository())
        val request = async { broker.request("delete_path", "a.txt", "old", null) }
        assertTrue(broker.pending.first { it != null }!!.isDelete)

        broker.reject()
        assertFalse(request.await())
        assertNull(broker.pending.value)
    }

    @Test
    fun `always allow turns itself off for every later request`() = runTest {
        val settings = FakeSettingsRepository()
        val broker = ChangeBroker(settings)
        val first = async { broker.request("write_file", "a.txt", null, "x") }
        broker.pending.first { it != null }

        broker.approveAll()
        assertTrue(first.await())
        assertTrue(settings.current().autoApproveEdits)

        // The next call must not even show a diff.
        assertTrue(broker.request("write_file", "b.txt", null, "y"))
        assertNull(broker.pending.value)
    }

    @Test
    fun `a change nobody answers is refused, not applied`() = runTest {
        val waits = UserWaits()
        val broker = ChangeBroker(FakeSettingsRepository(), waits)
        val request = async { broker.request("write_file", "a.txt", null, "x") }
        broker.pending.first { it != null }

        // Five minutes of thinking time, then the gate closes.
        testScheduler.advanceTimeBy(5 * 60 * 1000L + 1)
        assertFalse(request.await())
        assertNull(broker.pending.value)
        assertFalse(waits.waiting)
    }

    @Test
    fun `an idle broker is not waiting`() {
        val broker = ChangeBroker(FakeSettingsRepository())
        assertFalse(broker.isWaiting())
    }
}
