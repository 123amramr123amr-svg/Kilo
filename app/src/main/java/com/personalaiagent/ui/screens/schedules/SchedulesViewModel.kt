package com.personalaiagent.ui.screens.schedules

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personalaiagent.core.IdGenerator
import com.personalaiagent.core.TimeProvider
import com.personalaiagent.domain.model.Schedule
import com.personalaiagent.domain.repository.ScheduleRepository
import com.personalaiagent.platform.ScheduleArmer
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The dialog's working copy: everything is a string or a number the steppers own. */
data class ScheduleDraft(
    val id: String? = null,
    val title: String = "",
    val prompt: String = "",
    val hour: Int = 8,
    val minute: Int = 0,
    val enabled: Boolean = true,
) {
    val isNew: Boolean get() = id == null
    val canSave: Boolean get() = title.isNotBlank() && prompt.isNotBlank()
}

data class SchedulesUiState(
    val loading: Boolean = true,
    val schedules: List<Schedule> = emptyList(),
    val draft: ScheduleDraft? = null,
)

/**
 * Backs the daily schedules screen. Everything that touches WorkManager goes
 * through [ScheduleArmer] so "saved" and "armed" can never disagree.
 */
@HiltViewModel
class SchedulesViewModel @Inject constructor(
    private val schedules: ScheduleRepository,
    private val coordinator: ScheduleArmer,
    private val ids: IdGenerator,
    private val time: TimeProvider,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SchedulesUiState())
    val uiState: StateFlow<SchedulesUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            schedules.observeAll().collect { list ->
                _uiState.update { it.copy(schedules = list, loading = false) }
            }
        }
        // A restored backup, or a phone that just rebooted: make sure every enabled
        // row actually has a pending run.
        viewModelScope.launch { coordinator.rearmAll() }
    }

    fun startNew() = _uiState.update { it.copy(draft = ScheduleDraft()) }

    fun edit(schedule: Schedule) = _uiState.update {
        it.copy(
            draft = ScheduleDraft(
                id = schedule.id,
                title = schedule.title,
                prompt = schedule.prompt,
                hour = schedule.hour,
                minute = schedule.minute,
                enabled = schedule.enabled,
            ),
        )
    }

    fun dismissDraft() = _uiState.update { it.copy(draft = null) }

    fun onTitle(value: String) = updateDraft { it.copy(title = value.take(Schedule.MAX_TITLE)) }

    fun onPrompt(value: String) = updateDraft { it.copy(prompt = value.take(Schedule.MAX_PROMPT)) }

    fun shiftHour(delta: Int) = updateDraft { it.copy(hour = (it.hour + delta).mod(24)) }

    fun shiftMinute(delta: Int) = updateDraft {
        val next = (it.minute + delta).mod(60)
        it.copy(minute = next - next.mod(5))
    }

    fun save() {
        val draft = _uiState.value.draft ?: return
        if (!draft.canSave) return
        val schedule = Schedule(
            id = draft.id ?: ids.newId(),
            title = draft.title.trim(),
            prompt = draft.prompt.trim(),
            hour = draft.hour,
            minute = draft.minute,
            enabled = draft.enabled,
            lastRunAt = _uiState.value.schedules.firstOrNull { it.id == draft.id }?.lastRunAt,
            lastStatus = _uiState.value.schedules.firstOrNull { it.id == draft.id }?.lastStatus,
        )
        viewModelScope.launch {
            schedules.save(schedule)
            coordinator.arm(schedule)
            _uiState.update { it.copy(draft = null) }
        }
    }

    fun setEnabled(schedule: Schedule, enabled: Boolean) {
        viewModelScope.launch {
            schedules.setEnabled(schedule.id, enabled)
            if (enabled) coordinator.arm(schedule.copy(enabled = true)) else coordinator.cancel(schedule.id)
        }
    }

    fun delete(schedule: Schedule) {
        viewModelScope.launch {
            coordinator.cancel(schedule.id)
            schedules.delete(schedule.id)
        }
    }

    private fun updateDraft(transform: (ScheduleDraft) -> ScheduleDraft) {
        _uiState.update { state -> state.draft?.let { state.copy(draft = transform(it)) } ?: state }
    }
}
