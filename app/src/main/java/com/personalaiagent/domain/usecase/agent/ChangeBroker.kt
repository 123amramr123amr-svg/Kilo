package com.personalaiagent.domain.usecase.agent

import com.personalaiagent.domain.repository.SettingsRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

/** A file change the agent wants to make, waiting for the user. */
data class PendingChange(
    val id: String,
    val toolName: String,
    val path: String,
    val diff: FileDiff,
) {
    val isDelete: Boolean get() = diff.deleted
    val isNew: Boolean get() = diff.created
}

/**
 * The gate between "the model decided" and "the file changed".
 *
 * Every write goes through [request]: the run is suspended, the chat shows the
 * diff, and the write only happens when the user presses apply. "Always allow"
 * turns the gate off from then on (a setting, so it survives a restart), and a
 * request nobody answers is refused after [TIMEOUT_MS] rather than applied.
 */
@Singleton
class ChangeBroker @Inject constructor(
    private val settings: SettingsRepository,
    private val waits: UserWaits,
) {

    /** Convenience for tests and previews: a broker nothing else shares. */
    constructor(settings: SettingsRepository) : this(settings, UserWaits())

    private val _pending = MutableStateFlow<PendingChange?>(null)
    val pending: StateFlow<PendingChange?> = _pending.asStateFlow()

    private val mutex = Mutex()
    private var waiter: CompletableDeferred<Boolean>? = null
    private var counter = 0

    /** True when the change may be written. */
    suspend fun request(toolName: String, path: String, before: String?, after: String?): Boolean {
        if (settings.current().autoApproveEdits) return true
        return mutex.withLock {
            val deferred = CompletableDeferred<Boolean>()
            waiter = deferred
            counter += 1
            _pending.value = PendingChange(
                id = "change-$counter",
                toolName = toolName,
                path = path,
                diff = Diffs.compute(before, after),
            )
            // While this waits, the run watchdog must not treat the silence as a
            // stalled request: the delay is the user reading the diff.
            val approved = try {
                waits.hold {
                    try {
                        withTimeout(TIMEOUT_MS) { deferred.await() }
                    } catch (timeout: TimeoutCancellationException) {
                        false
                    }
                }
            } finally {
                // Also on cancellation (the user stopped the run while deciding).
                _pending.value = null
                waiter = null
            }
            approved
        }
    }

    fun approve() {
        waiter?.complete(true)
    }

    fun reject() {
        waiter?.complete(false)
    }

    /** Applies this change and stops asking for the rest of the session and beyond. */
    suspend fun approveAll() {
        runCatching { settings.setAutoApproveEdits(true) }
        waiter?.complete(true)
    }

    fun isWaiting(): Boolean = waiter != null

    private companion object {
        /** Long enough to read a diff, short enough not to hang a background run. */
        const val TIMEOUT_MS = 5 * 60 * 1000L
    }
}
