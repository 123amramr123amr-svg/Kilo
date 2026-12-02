package com.personalaiagent.domain.usecase.agent

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * "The agent is waiting for a human, not hung."
 *
 * The run watchdog aborts a run that has been silent for
 * [com.personalaiagent.core.AppConstants.RUN_STALL_TIMEOUT_MS]. That is right for
 * a stalled network call and wrong for a diff dialog the user is reading: they may
 * take minutes, and killing the run under their finger would throw away the change
 * they were about to approve.
 *
 * Both brokers ([QuestionBroker], [ChangeBroker]) register here while they wait, and
 * the watchdog leaves the run alone — and restarts its idle clock — for that time.
 */
@Singleton
class UserWaits @Inject constructor() {

    private val active = MutableStateFlow(0)

    /** How many waits are open right now; exposed for diagnostics and tests. */
    val count: StateFlow<Int> = active.asStateFlow()

    val waiting: Boolean get() = active.value > 0

    /** Registers one human wait for the duration of [block], always released. */
    suspend fun <T> hold(block: suspend () -> T): T {
        active.update { it + 1 }
        try {
            return block()
        } finally {
            active.update { it - 1 }
        }
    }

    /** True when nothing is waiting — used by tests and the watchdog's fast path. */
    fun idle(): Boolean = active.value == 0
}
