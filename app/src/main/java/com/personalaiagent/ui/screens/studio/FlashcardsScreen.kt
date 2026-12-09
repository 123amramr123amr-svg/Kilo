package com.personalaiagent.ui.screens.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personalaiagent.R
import com.personalaiagent.core.Flashcard
import com.personalaiagent.core.FlashcardDeck
import com.personalaiagent.ui.components.BrandTopBar
import com.personalaiagent.ui.components.EmptyState
import com.personalaiagent.ui.components.GhostButton
import com.personalaiagent.ui.components.GradientButton
import com.personalaiagent.ui.components.LoadingState
import com.personalaiagent.ui.components.SectionCard
import com.personalaiagent.ui.components.Tag
import com.personalaiagent.ui.theme.BrandCyan
import com.personalaiagent.ui.theme.BrandSuccess
import com.personalaiagent.ui.util.appErrorText

/**
 * The study studio: decks read from `flashcards/NAME.json`, one card at a time.
 *
 * The card shows its question, an optional hint, and the answer only after a tap —
 * because the point of a card is the moment before you turn it over. Ratings
 * (again / good / easy) move the queue for this session: again puts the card back,
 * good and easy count it as known.
 */
@Composable
fun FlashcardsScreen(
    onBack: () -> Unit,
    viewModel: FlashcardsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    var studying by rememberSaveable { mutableStateOf<String?>(null) }
    var sandbox by rememberSaveable { mutableStateOf(false) }
    // An error is rendered inside the composition (where strings live), not turned
    // into text inside the collector.
    var failedError by remember { mutableStateOf<com.personalaiagent.core.AppError?>(null) }

    LaunchedEffect(Unit) {
        viewModel.events.collect { message ->
            when (message) {
                is FlashcardsMessage.Exported ->
                    snackbar.showSnackbar(context.getString(R.string.flashcards_exported, message.path))
                is FlashcardsMessage.Saved ->
                    snackbar.showSnackbar(context.getString(R.string.flashcards_saved, message.path))
                is FlashcardsMessage.Failed -> failedError = message.error
            }
        }
    }

    Scaffold(
        topBar = {
            BrandTopBar(
                title = stringResource(R.string.flashcards_title),
                subtitle = stringResource(R.string.flashcards_subtitle),
                onBack = if (studying != null) ({ studying = null }) else onBack,
                backContentDescription = stringResource(R.string.cd_back),
                actions = {
                    IconButton(onClick = viewModel::refresh) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.action_refresh),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { sandbox = true }) {
                        Icon(
                            Icons.Rounded.Code,
                            contentDescription = stringResource(R.string.sandbox_title),
                            tint = BrandCyan,
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            failedError?.let { error ->
                com.personalaiagent.ui.components.ErrorBanner(
                    message = appErrorText(error),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    onDismiss = { failedError = null },
                )
            }
            val deck = state.decks.firstOrNull { it.path == studying }
            when {
                state.isLoading -> LoadingState(stringResource(R.string.state_loading))
                deck != null -> StudySession(
                    entry = deck,
                    onExport = { viewModel.exportCsv(deck) },
                )
                state.decks.isEmpty() -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    EmptyState(
                        icon = Icons.Rounded.Style,
                        title = stringResource(R.string.flashcards_empty_title),
                        body = stringResource(R.string.flashcards_empty_body),
                    )
                    Spacer(Modifier.height(8.dp))
                    GhostButton(
                        text = stringResource(R.string.flashcards_refresh),
                        onClick = viewModel::refresh,
                        icon = Icons.Rounded.Refresh,
                    )
                }
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(state.decks, key = { it.path }) { entry ->
                        DeckRow(
                            entry = entry,
                            onStudy = { studying = entry.path },
                            onExport = { viewModel.exportCsv(entry) },
                        )
                    }
                }
            }
        }
    }

    if (sandbox) {
        GameSandboxDialog(
            onDismiss = { sandbox = false },
            onSave = { html, name -> viewModel.saveSandbox(html, name) },
        )
    }
}

@Composable
private fun DeckRow(
    entry: DeckEntry,
    onStudy: () -> Unit,
    onExport: () -> Unit,
) {
    SectionCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onStudy)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Style, contentDescription = null, tint = BrandCyan, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = entry.deck.title.ifBlank { entry.name },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.flashcards_card_count, entry.deck.cards.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onExport) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.flashcards_export))
            }
        }
    }
}

@Composable
private fun StudySession(
    entry: DeckEntry,
    onExport: () -> Unit,
) {
    // The queue is per session: "again" re-appends, "good"/"easy" retire the card.
    var queue by remember(entry.path) { mutableStateOf(entry.deck.cards) }
    var known by remember(entry.path) { mutableIntStateOf(0) }
    var revealed by remember(entry.path) { mutableStateOf(false) }
    var hintShown by remember(entry.path) { mutableStateOf(false) }
    val total = entry.deck.cards.size
    val current: Flashcard? = queue.firstOrNull()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = entry.deck.title.ifBlank { entry.name },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Tag(
                text = stringResource(R.string.flashcards_progress, known, total),
                color = BrandCyan,
            )
        }
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { if (total == 0) 0f else known.toFloat() / total },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
            color = BrandSuccess,
        )
        Spacer(Modifier.height(16.dp))

        if (current == null) {
            SectionCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = BrandSuccess)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.flashcards_done_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.flashcards_done_body, known, total),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostButton(
                            text = stringResource(R.string.flashcards_again),
                            onClick = {
                                queue = entry.deck.cards
                                known = 0
                                revealed = false
                                hintShown = false
                            },
                        )
                        GhostButton(
                            text = stringResource(R.string.flashcards_export),
                            onClick = onExport,
                            icon = Icons.Rounded.Download,
                        )
                    }
                }
            }
            return@Column
        }

        SectionCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                Text(
                    text = stringResource(R.string.flashcards_question_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = current.question,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                if (current.hint.isNotBlank() && !revealed) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.clickable { hintShown = !hintShown },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.Lightbulb,
                            contentDescription = null,
                            tint = BrandCyan,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (hintShown) current.hint else stringResource(R.string.flashcards_show_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (revealed) {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.flashcards_answer_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = current.answer,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                } else {
                    Spacer(Modifier.height(18.dp))
                    GradientButton(
                        text = stringResource(R.string.flashcards_reveal),
                        onClick = { revealed = true },
                    )
                }
            }
        }

        if (revealed) {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton(
                    text = stringResource(R.string.flashcards_rate_again),
                    onClick = {
                        queue = queue.drop(1) + current
                        revealed = false
                        hintShown = false
                    },
                    modifier = Modifier.weight(1f),
                )
                GhostButton(
                    text = stringResource(R.string.flashcards_rate_good),
                    onClick = {
                        queue = queue.drop(1)
                        known += 1
                        revealed = false
                        hintShown = false
                    },
                    modifier = Modifier.weight(1f),
                )
                GhostButton(
                    text = stringResource(R.string.flashcards_rate_easy),
                    onClick = {
                        queue = queue.drop(1)
                        known += 1
                        revealed = false
                        hintShown = false
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/**
 * A place to try a small HTML/JS page before keeping it.
 *
 * The web view is created with network access off and file access off, so the page
 * can draw and compute but cannot load a remote script or read the device.
 */
@Composable
private fun GameSandboxDialog(
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    var code by rememberSaveable {
        mutableStateOf(
            """
            <!doctype html>
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <style>
              body { font-family: system-ui; background:#0b1020; color:#e8eeff; text-align:center; padding-top:40px }
              button { font-size:20px; padding:10px 18px; border-radius:12px; border:0 }
            </style>
            <h2>Tap the dot</h2>
            <p id="score">Score: 0</p>
            <button onclick="hit()">Tap</button>
            <script>
              let score = 0;
              function hit() { score++; document.getElementById('score').textContent = 'Score: ' + score; }
            </script>
            """.trimIndent(),
        )
    }
    var running by remember { mutableStateOf("") }
    var showCode by rememberSaveable { mutableStateOf(true) }
    var name by rememberSaveable { mutableStateOf("game") }
    val revision = remember { mutableIntStateOf(0) }

    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        SectionCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.sandbox_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { showCode = !showCode }) {
                        Text(
                            stringResource(
                                if (showCode) R.string.sandbox_view_result else R.string.sandbox_view_code,
                            ),
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                if (showCode) {
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it },
                        modifier = Modifier.fillMaxWidth().height(200.dp),
                        label = null,
                        textStyle = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    androidx.compose.foundation.layout.Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(280.dp)
                            .clip(MaterialTheme.shapes.medium)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                    ) {
                        if (running.isBlank()) {
                            Text(
                                text = stringResource(R.string.sandbox_not_run),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.align(Alignment.Center),
                            )
                        } else {
                            androidx.compose.ui.viewinterop.AndroidView(
                                factory = { context ->
                                    android.webkit.WebView(context).apply {
                                        settings.javaScriptEnabled = true
                                        settings.allowFileAccess = false
                                        settings.allowContentAccess = false
                                        settings.blockNetworkLoads = true
                                        settings.domStorageEnabled = true
                                    }
                                },
                                update = { view -> view.loadDataWithBaseURL(null, running, "text/html", "utf-8", null) },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.sandbox_file_name)) },
                    singleLine = true,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GradientButton(
                        text = stringResource(R.string.sandbox_run),
                        onClick = {
                            running = code
                            showCode = false
                            revision.intValue += 1
                        },
                        icon = Icons.Rounded.PlayArrow,
                        modifier = Modifier.weight(1f),
                    )
                    GhostButton(
                        text = stringResource(R.string.sandbox_save),
                        onClick = { onSave(code, name) },
                        icon = Icons.Rounded.Download,
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_cancel))
                    }
                }
            }
        }
    }
}
