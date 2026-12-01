package com.personalaiagent.ui.screens.team

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personalaiagent.R
import com.personalaiagent.ui.util.SecureScreen
import com.personalaiagent.domain.model.ProviderKind
import com.personalaiagent.domain.model.TeamRole
import com.personalaiagent.ui.components.BrandTopBar
import com.personalaiagent.ui.components.ChoiceChip
import com.personalaiagent.ui.components.ConfirmDialog
import com.personalaiagent.ui.components.ErrorBanner
import com.personalaiagent.ui.components.GhostButton
import com.personalaiagent.ui.components.GradientButton
import com.personalaiagent.ui.components.LoadingState
import com.personalaiagent.ui.components.SectionCard
import com.personalaiagent.ui.components.SectionHeader
import com.personalaiagent.ui.theme.BrandSuccess
import com.personalaiagent.ui.util.appErrorText

/**
 * One role's form: its brief, and the endpoint it runs on. Nothing here is
 * shared with the single-model settings — that is the point of a role.
 */
@Composable
fun TeamRoleEditScreen(
    onDone: () -> Unit,
    onBack: () -> Unit,
    viewModel: TeamRoleEditViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showKey by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    // A role has its own key; the same screenshot rule applies.
    SecureScreen()

    LaunchedEffect(state.saved, state.deleted) {
        if (state.saved || state.deleted) onDone()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        BrandTopBar(
            title = if (state.isNew) {
                stringResource(R.string.team_role_new)
            } else {
                state.name.ifBlank { stringResource(R.string.team_role_new) }
            },
            subtitle = state.emoji,
            onBack = onBack,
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
            state.formError?.let { error ->
                ErrorBanner(
                    message = appErrorText(error),
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }

            SectionHeader(stringResource(R.string.team_role_name))
            SectionCard {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = state.emoji,
                        onValueChange = viewModel::onEmoji,
                        label = { Text(stringResource(R.string.team_role_emoji)) },
                        singleLine = true,
                        modifier = Modifier.width(92.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(
                        value = state.name,
                        onValueChange = viewModel::onName,
                        label = { Text(stringResource(R.string.team_role_name)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            SectionHeader(stringResource(R.string.team_role_instructions))
            SectionCard {
                OutlinedTextField(
                    value = state.instructions,
                    onValueChange = viewModel::onInstructions,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.team_role_instructions_hint),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                    minLines = 6,
                    maxLines = 14,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
                Text(
                    text = "${state.instructions.length} / ${TeamRole.MAX_INSTRUCTIONS}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp, bottom = 6.dp),
                )
            }

            SectionHeader(stringResource(R.string.team_role_kind))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 4.dp),
            ) {
                ChoiceChip(
                    label = stringResource(R.string.team_role_kind_openai),
                    selected = state.kind == ProviderKind.OPENAI_COMPATIBLE,
                    onClick = { viewModel.onKind(ProviderKind.OPENAI_COMPATIBLE) },
                )
                ChoiceChip(
                    label = stringResource(R.string.team_role_kind_anthropic),
                    selected = state.kind == ProviderKind.ANTHROPIC,
                    onClick = { viewModel.onKind(ProviderKind.ANTHROPIC) },
                )
            }

            SectionHeader(stringResource(R.string.team_role_base_url))
            SectionCard {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    OutlinedTextField(
                        value = state.baseUrl,
                        onValueChange = viewModel::onBaseUrl,
                        label = { Text(stringResource(R.string.team_role_base_url)) },
                        placeholder = { Text(state.kind.defaultBaseUrl) },
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Next,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = state.modelId,
                        onValueChange = viewModel::onModelId,
                        label = { Text(stringResource(R.string.team_role_model)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = state.apiKey,
                        onValueChange = viewModel::onApiKey,
                        label = { Text(stringResource(R.string.team_role_key)) },
                        singleLine = true,
                        visualTransformation = if (showKey) VisualTransformation.None
                        else PasswordVisualTransformation(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done,
                        ),
                        trailingIcon = {
                            IconButton(onClick = { showKey = !showKey }) {
                                Icon(
                                    if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = null,
                                )
                            }
                        },
                        supportingText = if (state.hasKey) {
                            { Text(stringResource(R.string.team_role_key_saved)) }
                        } else {
                            null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            state.test?.let { result ->
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.team_role_test_ok, result.reply, result.millis),
                    style = MaterialTheme.typography.labelMedium,
                    color = BrandSuccess,
                )
            }
            state.testError?.let { error ->
                Spacer(Modifier.height(10.dp))
                ErrorBanner(message = appErrorText(error))
            }

            Spacer(Modifier.height(16.dp))
            GhostButton(
                text = if (state.isTesting) {
                    stringResource(R.string.state_loading)
                } else {
                    stringResource(R.string.team_role_test)
                },
                onClick = viewModel::testConnection,
                enabled = !state.isTesting && !state.isSaving,
            )
            Spacer(Modifier.height(8.dp))
            GradientButton(
                text = stringResource(R.string.action_save),
                onClick = viewModel::save,
                enabled = !state.isSaving,
                loading = state.isSaving,
            )

            if (!state.isNew) {
                Spacer(Modifier.height(18.dp))
                SectionHeader(stringResource(R.string.team_order))
                SectionCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "#${state.position + 1}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.weight(1f))
                        IconButton(
                            onClick = { viewModel.move(true) },
                            enabled = state.canMoveUp,
                        ) {
                            Icon(
                                Icons.Rounded.ArrowUpward,
                                contentDescription = stringResource(R.string.team_role_move_up),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        IconButton(
                            onClick = { viewModel.move(false) },
                            enabled = state.canMoveDown,
                        ) {
                            Icon(
                                Icons.Rounded.ArrowDownward,
                                contentDescription = stringResource(R.string.team_role_move_down),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(18.dp))
                GhostButton(
                    text = stringResource(R.string.team_role_delete),
                    onClick = { confirmDelete = true },
                    icon = Icons.Rounded.DeleteOutline,
                )
            }
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(R.string.team_delete_title),
            body = stringResource(R.string.team_delete_body),
            confirmLabel = stringResource(R.string.action_delete),
            dismissLabel = stringResource(R.string.action_cancel),
            destructive = true,
            onConfirm = {
                confirmDelete = false
                viewModel.delete()
            },
            onDismiss = { confirmDelete = false },
        )
    }
}
