package com.personalaiagent.ui.screens.team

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personalaiagent.R
import com.personalaiagent.domain.model.TeamRole
import com.personalaiagent.ui.components.BrandTopBar
import com.personalaiagent.ui.components.ConfirmDialog
import com.personalaiagent.ui.components.EmptyState
import com.personalaiagent.ui.components.ErrorBanner
import com.personalaiagent.ui.components.GradientButton
import com.personalaiagent.ui.components.InfoBanner
import com.personalaiagent.ui.components.LoadingState
import com.personalaiagent.ui.components.SectionCard
import com.personalaiagent.ui.components.SectionHeader
import com.personalaiagent.ui.components.Tag
import com.personalaiagent.ui.theme.BrandSuccess
import com.personalaiagent.ui.theme.BrandWarning
import com.personalaiagent.ui.util.appErrorText

/**
 * The team list: order matters, so the up/down buttons are on the row itself and
 * the ready state of every role is visible without opening it.
 */
@Composable
fun TeamScreen(
    onBack: () -> Unit,
    onAddRole: () -> Unit,
    onEditRole: (String) -> Unit,
    viewModel: TeamViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Column(modifier = Modifier.fillMaxSize()) {
        BrandTopBar(
            title = stringResource(R.string.team_title),
            subtitle = stringResource(R.string.team_subtitle),
            onBack = onBack,
            actions = {
                IconButton(onClick = onAddRole, enabled = state.canAdd) {
                    Icon(
                        Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.team_add),
                        tint = if (state.canAdd) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
        )

        if (state.isLoading) {
            LoadingState(stringResource(R.string.state_loading))
            return@Column
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
        ) {
            state.error?.let { error ->
                ErrorBanner(
                    message = appErrorText(error),
                    modifier = Modifier.padding(bottom = 8.dp),
                    onDismiss = viewModel::clearError,
                )
            }

            InfoBanner(
                icon = Icons.Rounded.Info,
                title = stringResource(R.string.team_info_title),
                body = stringResource(R.string.team_info_body),
            )

            SectionHeader(stringResource(R.string.team_order))
            if (state.roles.isEmpty()) {
                EmptyState(
                    icon = Icons.Rounded.Groups,
                    title = stringResource(R.string.team_empty_title),
                    body = stringResource(R.string.team_empty_body),
                    actionLabel = stringResource(R.string.team_add),
                    onAction = onAddRole,
                )
            } else {
                SectionCard {
                    state.roles.forEachIndexed { index, role ->
                        TeamRoleRow(
                            role = role,
                            position = index + 1,
                            canMoveUp = index > 0,
                            canMoveDown = index < state.roles.lastIndex,
                            onOpen = { onEditRole(role.id) },
                            onEnabled = { enabled -> viewModel.setEnabled(role.id, enabled) },
                            onMoveUp = { viewModel.move(role.id, true) },
                            onMoveDown = { viewModel.move(role.id, false) },
                            onDelete = { viewModel.confirmDelete(role.id) },
                        )
                        if (index != state.roles.lastIndex) {
                            com.personalaiagent.ui.components.Divider()
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            GradientButton(
                text = stringResource(R.string.team_add),
                onClick = onAddRole,
                icon = Icons.Rounded.Add,
                enabled = state.canAdd,
            )
            if (!state.canAdd) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.team_max_reached, TeamRole.MAX_ROLES),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.team_role_delivery_note),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    state.deleting?.let { id ->
        ConfirmDialog(
            title = stringResource(R.string.team_delete_title),
            body = stringResource(R.string.team_delete_body),
            confirmLabel = stringResource(R.string.action_delete),
            dismissLabel = stringResource(R.string.action_cancel),
            destructive = true,
            onConfirm = { viewModel.delete(id) },
            onDismiss = viewModel::cancelDelete,
        )
    }
}

@Composable
private fun TeamRoleRow(
    role: TeamRole,
    position: Int,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onOpen: () -> Unit,
    onEnabled: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(38.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(text = role.emoji, fontSize = 18.sp)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = role.name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 150.dp),
                )
                Spacer(Modifier.width(6.dp))
                Tag(
                    text = "$position",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = if (role.baseUrl.isBlank() && role.remoteModelId.isBlank()) {
                    stringResource(R.string.team_incomplete)
                } else {
                    stringResource(
                        R.string.team_role_subtitle,
                        role.remoteModelId.ifBlank { "—" },
                        hostOf(role.baseUrl),
                    )
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Tag(
                text = when {
                    !role.enabled -> stringResource(R.string.team_disabled)
                    role.isReady -> stringResource(R.string.team_ready)
                    else -> stringResource(R.string.team_incomplete)
                },
                color = when {
                    !role.enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                    role.isReady -> BrandSuccess
                    else -> BrandWarning
                },
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Switch(checked = role.enabled, onCheckedChange = onEnabled)
            Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                IconButton(onClick = onMoveUp, enabled = canMoveUp, modifier = Modifier.size(28.dp)) {
                    Icon(
                        Icons.Rounded.ArrowUpward,
                        contentDescription = stringResource(R.string.team_role_move_up),
                        tint = if (canMoveUp) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f),
                        modifier = Modifier.size(15.dp),
                    )
                }
                IconButton(onClick = onMoveDown, enabled = canMoveDown, modifier = Modifier.size(28.dp)) {
                    Icon(
                        Icons.Rounded.ArrowDownward,
                        contentDescription = stringResource(R.string.team_role_move_down),
                        tint = if (canMoveDown) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f),
                        modifier = Modifier.size(15.dp),
                    )
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.team_role_delete),
                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.8f),
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
    }
}
