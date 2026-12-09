package com.personalaiagent.ui.screens.studio

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personalaiagent.core.Outcome
import com.personalaiagent.core.PdfPages
import com.personalaiagent.core.PdfPagesException
import com.personalaiagent.domain.repository.WorkspaceRepository
import com.personalaiagent.platform.PdfTextExtractor
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PdfFile(
    val name: String,
    val pageCount: Int,
)

data class PdfStudioUiState(
    val isLoading: Boolean = false,
    val file: PdfFile? = null,
    val mergeFile: PdfFile? = null,
    val selection: Set<Int> = emptySet(),
    val rangeText: String = "",
    val outputName: String = "cut",
    val busy: Boolean = false,
    /** A reason code from [PdfPagesException], or a storage error, waiting to be shown. */
    val failure: String? = null,
    val failureIsError: Boolean = false,
) {
    val allSelected: Boolean
        get() {
            val count = file?.pageCount ?: 0
            return count > 0 && selection.size == count
        }
}

sealed interface PdfStudioMessage {
    data class Saved(val path: String) : PdfStudioMessage
    data class ExportedText(val path: String, val characters: Int) : PdfStudioMessage
}

/**
 * Cuts and merges PDFs in memory, then writes the result into the workspace.
 *
 * The bytes of the picked files are kept here rather than re-read from the picker:
 * a content URI can expire, and a second read in the middle of a cut would fail
 * with an error that has nothing to do with the PDF.
 */
@HiltViewModel
class PdfStudioViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val workspaceRepository: WorkspaceRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(PdfStudioUiState())
    val uiState: StateFlow<PdfStudioUiState> = _uiState.asStateFlow()

    private val messages = Channel<PdfStudioMessage>(Channel.BUFFERED)
    val events: Flow<PdfStudioMessage> = messages.receiveAsFlow()

    private var source: ByteArray? = null
    private var mergeSource: ByteArray? = null

    fun load(uri: Uri, asMerge: Boolean = false) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, failure = null) }
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
                        val buffer = ByteArray(PdfPages.MAX_BYTES + 1)
                        var total = 0
                        while (total < buffer.size) {
                            val read = stream.read(buffer, total, buffer.size - total)
                            if (read <= 0) break
                            total += read
                        }
                        buffer.copyOf(total)
                    } ?: throw PdfPagesException("unreadable")
                    val count = PdfPages.pageCount(bytes)
                    val name = displayName(uri).substringBeforeLast('.')
                    Triple(bytes, count, name)
                }
            }
            loaded.fold(
                onSuccess = { (bytes, count, name) ->
                    if (asMerge) {
                        mergeSource = bytes
                        _uiState.update {
                            it.copy(isLoading = false, mergeFile = PdfFile(name, count))
                        }
                    } else {
                        source = bytes
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                file = PdfFile(name, count),
                                mergeFile = null,
                                selection = (1..count).toSet(),
                                rangeText = if (count <= 3) "1-$count" else "1-${minOf(count, 5)}",
                                outputName = if (name.isBlank()) "cut" else "$name-cut",
                            )
                        }
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(isLoading = false, failure = reasonOf(error), failureIsError = true)
                    }
                },
            )
        }
    }

    fun clearFile() {
        source = null
        mergeSource = null
        _uiState.update { PdfStudioUiState() }
    }

    fun clearMerge() {
        mergeSource = null
        _uiState.update { it.copy(mergeFile = null) }
    }

    fun setRange(text: String) {
        _uiState.update { it.copy(rangeText = text, failure = null) }
        applyRange(text)
    }

    fun togglePage(page: Int) {
        _uiState.update { state ->
            val selection = state.selection.toMutableSet()
            if (!selection.add(page)) selection.remove(page)
            state.copy(selection = selection, rangeText = PdfPages.formatSelection(selection.toList()))
        }
    }

    fun selectAll() {
        _uiState.update { state ->
            val count = state.file?.pageCount ?: return@update state
            val all = (1..count).toSet()
            state.copy(selection = all, rangeText = PdfPages.formatSelection(all.toList()))
        }
    }

    fun selectEveryOther(odd: Boolean) {
        _uiState.update { state ->
            val count = state.file?.pageCount ?: return@update state
            val pages = (1..count).filter { if (odd) it % 2 == 1 else it % 2 == 0 }
            state.copy(selection = pages.toSet(), rangeText = PdfPages.formatSelection(pages))
        }
    }

    fun setOutputName(name: String) {
        _uiState.update { it.copy(outputName = name) }
    }

    fun cut() {
        val state = _uiState.value
        val bytes = source ?: return
        val file = state.file ?: return
        val selection = state.selection.sorted()
        if (selection.isEmpty()) {
            _uiState.update { it.copy(failure = "no_pages_selected", failureIsError = true) }
            return
        }
        if (state.busy) return
        _uiState.update { it.copy(busy = true, failure = null) }

        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val parts = mutableListOf(PdfPages.Part(bytes, selection))
                    mergeSource?.let { second ->
                        val count = PdfPages.pageCount(second)
                        parts += PdfPages.Part(second, (1..count).toList())
                    }
                    PdfPages.merge(parts)
                }
            }
            result.fold(
                onSuccess = { cut ->
                    val name = safeName(state.outputName)
                    val path = "pdf/$name.pdf"
                    when (val written = workspaceRepository.writeBytes(path, cut.bytes, "application/pdf")) {
                        is Outcome.Success -> messages.send(PdfStudioMessage.Saved(path))
                        is Outcome.Failure -> _uiState.update {
                            it.copy(busy = false, failure = reasonOf(written.error), failureIsError = true)
                        }
                    }
                    _uiState.update { it.copy(busy = false) }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(busy = false, failure = reasonOf(error), failureIsError = true)
                    }
                },
            )
        }
    }

    /** Writes the text layer next to the cut, so the agent can read it afterwards. */
    fun extractText() {
        val state = _uiState.value
        val bytes = source ?: return
        if (state.busy) return
        _uiState.update { it.copy(busy = true, failure = null) }
        viewModelScope.launch {
            val extracted = withContext(Dispatchers.IO) { PdfTextExtractor.extract(bytes) }
            val text = extracted.asDocumentText()
            if (text.isBlank()) {
                _uiState.update {
                    it.copy(busy = false, failure = "no_text_layer", failureIsError = true)
                }
                return@launch
            }
            val path = "pdf/${safeName(state.outputName)}.txt"
            when (val written = workspaceRepository.write(path, text)) {
                is Outcome.Success -> {
                    messages.send(PdfStudioMessage.ExportedText(path, text.length))
                    _uiState.update { it.copy(busy = false) }
                }
                is Outcome.Failure -> _uiState.update {
                    it.copy(busy = false, failure = reasonOf(written.error), failureIsError = true)
                }
            }
        }
    }

    fun dismissFailure() {
        _uiState.update { it.copy(failure = null) }
    }

    private fun applyRange(text: String) {
        val count = _uiState.value.file?.pageCount ?: return
        val pages = PdfPages.parseSelection(text, count) ?: return
        _uiState.update { it.copy(selection = pages.toSet()) }
    }

    private fun displayName(uri: Uri): String {
        val fromProvider = runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
        return fromProvider?.takeIf { it.isNotBlank() } ?: (uri.lastPathSegment ?: "document.pdf")
    }

    /** A file name that cannot leave the folder it is written to. */
    private fun safeName(raw: String): String {
        val cleaned = raw.trim().replace(Regex("[^\\p{L}\\p{N} _-]"), "-").replace(Regex("\\s+"), "-")
        return cleaned.ifBlank { "cut" }.take(60)
    }

    private fun reasonOf(error: Throwable): String = when (error) {
        is PdfPagesException -> error.reason
        else -> "failed"
    }

    private fun reasonOf(error: com.personalaiagent.core.AppError): String = "storage"
}
