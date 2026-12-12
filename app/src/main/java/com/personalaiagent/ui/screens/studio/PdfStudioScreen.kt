package com.personalaiagent.ui.screens.studio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.TextSnippet
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personalaiagent.R
import com.personalaiagent.ui.components.BrandTopBar
import com.personalaiagent.ui.components.ChoiceChip
import com.personalaiagent.ui.components.EmptyState
import com.personalaiagent.ui.components.ErrorBanner
import com.personalaiagent.ui.components.GhostButton
import com.personalaiagent.ui.components.GradientButton
import com.personalaiagent.ui.components.InfoBanner
import com.personalaiagent.ui.components.LoadingState
import com.personalaiagent.ui.components.SectionCard
import com.personalaiagent.ui.components.Tag
import com.personalaiagent.ui.theme.BrandCyan
import com.personalaiagent.ui.theme.BrandSuccess

/**
 * The PDF page cutter: choose pages, keep the ones you want, save a new file.
 *
 * The pages come out as pages — text stays selectable and searchable, because the
 * cutting happens on the document's objects, not on screenshots of it. The small
 * print is on the screen, not buried in a doc: encrypted files are refused, and
 * annotations or links that pointed at the removed pages are dropped with them.
 */
@Composable
fun PdfStudioScreen(
    onBack: () -> Unit,
    viewModel: PdfStudioViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    var mergePicking by remember { mutableStateOf(false) }

    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.load(uri, asMerge = mergePicking)
        mergePicking = false
    }
    val chooseFile: (Boolean) -> Unit = { merge ->
        mergePicking = merge
        pickPdf.launch(arrayOf("application/pdf"))
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { message ->
            val text = when (message) {
                is PdfStudioMessage.Saved -> context.getString(R.string.pdf_saved, message.path)
                is PdfStudioMessage.ExportedText ->
                    context.getString(R.string.pdf_text_saved, message.characters, message.path)
            }
            snackbar.showSnackbar(text)
        }
    }

    Scaffold(
        topBar = {
            BrandTopBar(
                title = stringResource(R.string.pdf_studio_title),
                subtitle = stringResource(R.string.pdf_studio_subtitle),
                onBack = onBack,
                backContentDescription = stringResource(R.string.cd_back),
                actions = {
                    IconButton(onClick = { chooseFile(false) }) {
                        Icon(
                            Icons.Rounded.PictureAsPdf,
                            contentDescription = stringResource(R.string.pdf_change_file),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            state.failure?.let { reason ->
                ErrorBanner(
                    message = pdfReason(reason),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    onDismiss = viewModel::dismissFailure,
                )
            }

            val file = state.file
            when {
                state.isLoading -> LoadingState(stringResource(R.string.state_loading))
                file == null -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    EmptyState(
                        icon = Icons.Rounded.ContentCut,
                        title = stringResource(R.string.pdf_pick_title),
                        body = stringResource(R.string.pdf_pick_body),
                    )
                    Spacer(Modifier.height(12.dp))
                    GradientButton(
                        text = stringResource(R.string.pdf_choose),
                        onClick = { chooseFile(false) },
                        icon = Icons.Rounded.PictureAsPdf,
                    )
                }
                else -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    SectionCard {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Description, contentDescription = null, tint = BrandCyan)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "${file.name}.pdf",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = stringResource(R.string.pdf_page_count, file.pageCount),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = { chooseFile(false) }) {
                                Text(stringResource(R.string.pdf_change_file))
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = state.rangeText,
                        onValueChange = viewModel::setRange,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.pdf_range_label)) },
                        placeholder = { Text(stringResource(R.string.pdf_range_hint)) },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val count = file.pageCount
                        QuickRange(
                            label = "1-${minOf(3, count)}",
                            onClick = { viewModel.setRange("1-${minOf(3, count)}") },
                        )
                        QuickRange(
                            label = "1-${minOf(5, count)}",
                            onClick = { viewModel.setRange("1-${minOf(5, count)}") },
                        )
                        QuickRange(
                            label = stringResource(R.string.pdf_odd),
                            onClick = { viewModel.selectEveryOther(odd = true) },
                        )
                        QuickRange(
                            label = stringResource(R.string.pdf_even),
                            onClick = { viewModel.selectEveryOther(odd = false) },
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.pdf_pages_pick),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Tag(
                            text = stringResource(R.string.pdf_selected, state.selection.size),
                            color = BrandSuccess,
                        )
                        Spacer(Modifier.width(6.dp))
                        TextButton(onClick = viewModel::selectAll) {
                            Text(stringResource(R.string.pdf_select_all))
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    (1..file.pageCount).chunked(6).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { page ->
                                PageTile(
                                    page = page,
                                    selected = page in state.selection,
                                    onClick = { viewModel.togglePage(page) },
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }

                    Spacer(Modifier.height(6.dp))
                    if (state.mergeFile == null) {
                        GhostButton(
                            text = stringResource(R.string.pdf_add_second),
                            onClick = { chooseFile(true) },
                            icon = Icons.Rounded.LibraryAdd,
                        )
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.LibraryAdd, contentDescription = null, tint = BrandCyan)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(
                                    R.string.pdf_merging,
                                    "${state.mergeFile?.name}.pdf",
                                    state.mergeFile?.pageCount ?: 0,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = viewModel::clearMerge) {
                                Text(stringResource(R.string.pdf_remove_second))
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = state.outputName,
                        onValueChange = viewModel::setOutputName,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.pdf_output_name)) },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                    )
                    Spacer(Modifier.height(12.dp))
                    GradientButton(
                        text = stringResource(R.string.pdf_cut_save),
                        onClick = viewModel::cut,
                        loading = state.busy,
                        icon = Icons.Rounded.ContentCut,
                    )
                    Spacer(Modifier.height(8.dp))
                    GhostButton(
                        text = stringResource(R.string.pdf_extract_text),
                        onClick = viewModel::extractText,
                        enabled = !state.busy,
                        icon = Icons.Rounded.TextSnippet,
                    )
                    Spacer(Modifier.height(12.dp))
                    InfoBanner(
                        icon = Icons.Rounded.ContentCut,
                        title = stringResource(R.string.pdf_limits_title),
                        body = stringResource(R.string.pdf_limits_body),
                        tint = BrandCyan,
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun QuickRange(label: String, onClick: () -> Unit) {
    ChoiceChip(label = label, selected = false, onClick = onClick)
}

@Composable
private fun PageTile(page: Int, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(shape)
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            )
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                shape = shape,
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = page.toString(),
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            color = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Turns a reason code into a sentence the user can act on. */
@Composable
private fun pdfReason(reason: String): String = when (reason) {
    "encrypted" -> stringResource(R.string.pdf_error_encrypted)
    "not_pdf" -> stringResource(R.string.pdf_error_not_pdf)
    "too_large" -> stringResource(R.string.pdf_error_too_large)
    "page_out_of_range" -> stringResource(R.string.pdf_error_range)
    "no_pages", "no_pages_selected" -> stringResource(R.string.pdf_error_no_pages)
    "no_text_layer" -> stringResource(R.string.pdf_error_no_text)
    "storage" -> stringResource(R.string.pdf_error_storage)
    else -> stringResource(R.string.pdf_error_generic)
}
