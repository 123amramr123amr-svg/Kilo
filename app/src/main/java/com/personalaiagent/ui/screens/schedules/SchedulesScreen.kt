package com.personalaiagent.ui.screens.schedules

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personalaiagent.R
import com.personalaiagent.domain.model.Schedule
import com.personalaiagent.ui.components.BrandTopBar
import com.personalaiagent.ui.components.EmptyState
import com.personalaiagent.ui.components.GradientButton
import com.personalaiagent.ui.components.LoadingState
import com.personalaiagent.ui.components.SectionCard
import com.personalaiagent.ui.theme.BrandCyan
import com.personalaiagent.ui.theme.BrandSuccess
import com.personalaiagent.ui.theme.BrandWarning

/**
 * Daily prompts that run on their own. The list is the whole state: what runs,
 * when, whether it is armed, and how the last run went.
 */
@Composable
fun SchedulesScreen(
    onBack: () -> Unit,
    viewModel: SchedulesViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf<Schedule?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        BrandTopBar(
            title = stringResource(R.string.schedules_title),
            subtitle = stringResource(R.string.schedules_subtitle),
            onBack = onBack,
            backContentDescription = stringResource(R.string.action_back),
            actions = {
                IconButton(onClick = viewModel::startNew) {
                    Icon(
                        Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.schedules_add),
                    )
                }
            },
        )

        if (state.loading) {
            LoadingState(stringResource(R.string.state_loading))
            return@Column
        }

        if (state.schedules.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                EmptyState(
                    icon = Icons.Rounded.Schedule,
                    title = stringResource(R.string.schedules_empty_title),
                    body = stringResource(R.string.schedules_empty_body),
                )
                Spacer(Modifier.height(16.dp))
                GradientButton(
                    text = stringResource(R.string.schedules_add),
                    onClick = viewModel::startNew,
                )
            }
            return@Column
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
        ) {
            NotificationPermissionNotice()
            Text(
                text = stringResource(R.string.schedules_note),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 10.dp),
            )
            SectionCard {
                state.schedules.forEachIndexed { index, schedule ->
                    if (index > 0) com.personalaiagent.ui.components.Divider()
                    ScheduleRow(
                        schedule = schedule,
                        onToggle = { enabled -> viewModel.setEnabled(schedule, enabled) },
                        onEdit = { viewModel.edit(schedule) },
                        onDelete = { deleting = schedule },
                    )
                }
            }
        }
    }

    state.draft?.let { draft ->
        ScheduleDialog(
            draft = draft,
            onTitle = viewModel::onTitle,
            onPrompt = viewModel::onPrompt,
            onShiftHour = viewModel::shiftHour,
            onShiftMinute = viewModel::shiftMinute,
            onDismiss = viewModel::dismissDraft,
            onSave = viewModel::save,
        )
    }

    deleting?.let { schedule ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.schedules_delete_title)) },
            text = { Text(stringResource(R.string.schedules_delete_body, schedule.title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.delete(schedule)
                        deleting = null
                    },
                ) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = MaterialTheme.shapes.large,
        )
    }
}

@Composable
private fun ScheduleRow(
    schedule: Schedule,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = schedule.timeLabel,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (schedule.enabled) BrandCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = schedule.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = schedule.prompt,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            schedule.lastStatus?.let { status ->
                val (label, color) = when (status) {
                    Schedule.STATUS_DONE ->
                        stringResource(R.string.schedules_last_done) to BrandSuccess
                    else -> stringResource(R.string.schedules_last_failed) to BrandWarning
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = color,
                )
            }
        }
        IconButton(onClick = onDelete) {
            Icon(
                Icons.Rounded.DeleteOutline,
                contentDescription = stringResource(R.string.action_delete),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        Switch(checked = schedule.enabled, onCheckedChange = onToggle)
    }
}

@Composable
private fun ScheduleDialog(
    draft: ScheduleDraft,
    onTitle: (String) -> Unit,
    onPrompt: (String) -> Unit,
    onShiftHour: (Int) -> Unit,
    onShiftMinute: (Int) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (draft.isNew) R.string.schedules_new_title else R.string.schedules_edit_title,
                ),
            )
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = draft.title,
                    onValueChange = onTitle,
                    label = { Text(stringResource(R.string.schedules_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = draft.prompt,
                    onValueChange = onPrompt,
                    label = { Text(stringResource(R.string.schedules_prompt)) },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.schedules_time),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Stepper("−", { onShiftHour(-1) })
                    Text(
                        text = String.format(java.util.Locale.US, "%02d", draft.hour),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                    Stepper("+", { onShiftHour(1) })
                    Text(":", style = MaterialTheme.typography.headlineSmall)
                    Stepper("−", { onShiftMinute(-5) })
                    Text(
                        text = String.format(java.util.Locale.US, "%02d", draft.minute),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                    Stepper("+", { onShiftMinute(5) })
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onSave, enabled = draft.canSave) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.large,
    )
}

@Composable
private fun Stepper(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * Android 13+ keeps notifications off until the user says yes, and a scheduled
 * task that finishes silently is not a scheduled task. The request is made here,
 * next to the feature that needs it, with the reason written out — not on first
 * launch, where it would be a cold prompt with no context.
 */
@Composable
private fun NotificationPermissionNotice() {
    val context = LocalContext.current
    var allowed by remember {
        mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled())
    }
    // The system dialog only shows once; after that the settings page is the way.
    var asked by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        asked = true
        allowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    if (allowed) return

    SectionCard(modifier = Modifier.padding(bottom = 10.dp)) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(
                text = stringResource(R.string.notif_off_title),
                style = MaterialTheme.typography.titleSmall,
                color = BrandWarning,
            )
            Text(
                text = stringResource(R.string.notif_off_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(
                onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !asked) {
                        launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    }
                },
            ) {
                Text(stringResource(R.string.notif_off_action))
            }
        }
    }
}
