package com.omniconvert.app.presentation.state

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.omniconvert.app.OmniConvertContainer
import com.omniconvert.app.data.storage.DocumentFileHelper
import com.omniconvert.app.domain.engine.FontCandidateStatus
import com.omniconvert.app.domain.engine.FontFallbackManager
import com.omniconvert.app.domain.model.ConversionHistoryItem
import com.omniconvert.app.domain.model.ConversionOptions
import com.omniconvert.app.domain.model.ConversionTaskState
import com.omniconvert.app.domain.model.ConversionType
import com.omniconvert.app.domain.model.SelectedInputFile
import com.omniconvert.app.domain.model.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class WorkspaceUiState(
    val activeType: ConversionType = ConversionType.DOCX_TO_PDF,
    val selectedFiles: List<SelectedInputFile> = emptyList(),
    val options: ConversionOptions = ConversionOptions(),
    val taskState: ConversionTaskState = ConversionTaskState.Idle
)

class OmniConvertViewModel(
    private val container: OmniConvertContainer
) : ViewModel() {

    private val _workspace = MutableStateFlow(WorkspaceUiState())
    val workspace: StateFlow<WorkspaceUiState> = _workspace.asStateFlow()

    val history: StateFlow<List<ConversionHistoryItem>> = container.historyRepository.history
    val themeMode: StateFlow<ThemeMode> = container.historyRepository.themeMode

    private val _fontDiagnostics = MutableStateFlow<List<FontCandidateStatus>>(emptyList())
    val fontDiagnostics: StateFlow<List<FontCandidateStatus>> = _fontDiagnostics.asStateFlow()

    init {
        refreshFontDiagnostics()
    }

    fun selectConversionType(type: ConversionType) {
        _workspace.update { current ->
            if (current.activeType == type) {
                current
            } else {
                WorkspaceUiState(
                    activeType = type,
                    options = current.options.copy(customOutputName = "")
                )
            }
        }
    }

    fun addSelectedUris(uris: List<Uri>, append: Boolean = false) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val inspected = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    runCatching { container.fileHelper.inspectUri(uri) }.getOrNull()
                }
            }
            if (inspected.isEmpty()) return@launch
            _workspace.update { state ->
                val multiAllowed = state.activeType == ConversionType.IMAGES_TO_PDF ||
                    state.activeType == ConversionType.MERGE_PDF
                val merged = if (append && multiAllowed) {
                    (state.selectedFiles + inspected).distinctBy { it.uriString }
                } else if (multiAllowed) {
                    inspected
                } else {
                    listOf(inspected.first())
                }
                val nextOptions = if (append && multiAllowed) {
                    state.options
                } else {
                    state.options.copy(customOutputName = "")
                }
                state.copy(
                    selectedFiles = merged,
                    options = nextOptions,
                    taskState = ConversionTaskState.Idle
                )
            }
        }
    }

    fun removeInputFile(index: Int) {
        _workspace.update { state ->
            if (index !in state.selectedFiles.indices) return@update state
            val updated = state.selectedFiles.toMutableList().apply { removeAt(index) }
            state.copy(selectedFiles = updated, taskState = ConversionTaskState.Idle)
        }
    }

    fun moveInputFile(fromIndex: Int, toIndex: Int) {
        _workspace.update { state ->
            val list = state.selectedFiles.toMutableList()
            if (fromIndex !in list.indices || toIndex !in list.indices) return@update state
            val item = list.removeAt(fromIndex)
            list.add(toIndex, item)
            state.copy(selectedFiles = list)
        }
    }

    fun clearSelectedFiles() {
        _workspace.update {
            it.copy(
                selectedFiles = emptyList(),
                options = it.options.copy(customOutputName = ""),
                taskState = ConversionTaskState.Idle
            )
        }
    }

    fun updateOptions(transform: (ConversionOptions) -> ConversionOptions) {
        _workspace.update { it.copy(options = transform(it.options)) }
    }

    fun updateCustomOutputName(name: String) {
        _workspace.update {
            if (it.options.customOutputName == name) it
            else it.copy(options = it.options.copy(customOutputName = name))
        }
    }

    fun resetTaskState() {
        _workspace.update { it.copy(taskState = ConversionTaskState.Idle) }
    }

    fun startConversion() {
        val current = _workspace.value
        if (current.taskState is ConversionTaskState.Running) return
        if (current.selectedFiles.isEmpty()) {
            _workspace.update {
                it.copy(taskState = ConversionTaskState.Error("请先选择待转换的源文件"))
            }
            return
        }

        viewModelScope.launch {
            _workspace.update {
                it.copy(taskState = ConversionTaskState.Running(0.05f, "正在准备转换引擎…"))
            }
            val result = runCatching {
                container.conversionCoordinator.execute(
                    type = current.activeType,
                    inputs = current.selectedFiles,
                    options = current.options
                ) { progress, stage ->
                    _workspace.update {
                        it.copy(taskState = ConversionTaskState.Running(progress.coerceIn(0f, 1f), stage))
                    }
                }
            }
            result.onSuccess { summary ->
                _workspace.update { it.copy(taskState = ConversionTaskState.Success(summary)) }
                refreshFontDiagnostics()
            }.onFailure { err ->
                _workspace.update {
                    it.copy(
                        taskState = ConversionTaskState.Error(
                            message = err.message ?: "转换过程中出现异常",
                            technicalDetail = err.stackTraceToString().take(800)
                        )
                    )
                }
            }
        }
    }

    fun openFile(context: Context, uriString: String, extension: String) {
        val mime = DocumentFileHelper.mimeTypeForExtension(extension)
        runCatching {
            val intent = container.fileHelper.createOpenIntent(uriString, mime)
            context.startActivity(intent)
        }.onFailure {
            Toast.makeText(context, "未找到可打开该格式的应用，可尝试直接分享或导出", Toast.LENGTH_SHORT).show()
        }
    }

    fun shareFile(context: Context, uriString: String, extension: String, title: String) {
        val mime = DocumentFileHelper.mimeTypeForExtension(extension)
        runCatching {
            val intent = container.fileHelper.createShareIntent(uriString, mime, title)
            context.startActivity(intent)
        }.onFailure {
            Toast.makeText(context, "无法调起系统分享：${it.message}", Toast.LENGTH_SHORT).show()
        }
    }

    fun exportToDownloads(
        context: Context,
        uris: List<String>,
        fileName: String,
        extension: String
    ) {
        viewModelScope.launch {
            val exportedNames = withContext(Dispatchers.IO) {
                runCatching {
                    container.fileHelper.exportResultToDownloads(uris, fileName, extension)
                }.getOrDefault(emptyList())
            }
            val msg = when {
                exportedNames.isEmpty() -> "导出失败，请使用分享或另存功能"
                exportedNames.size == 1 -> "已保存到系统「下载/OmniConvert」：${exportedNames.first()}"
                else -> "已批量保存 ${exportedNames.size} 个文件到「下载/OmniConvert」"
            }
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    fun renameCurrentOutput(context: Context, newRawName: String) {
        val snapshot = _workspace.value
        val result = (snapshot.taskState as? ConversionTaskState.Success)?.result ?: return
        val sourceUris = result.extraOutputUris.ifEmpty { listOf(result.outputUriString) }
        performOutputRename(
            context = context,
            sourceUris = sourceUris,
            extension = snapshot.activeType.outputExtension,
            newRawName = newRawName,
            historyId = result.historyItemId,
            previousPrimaryUri = result.outputUriString,
            hadMultipleOutputs = result.extraOutputUris.isNotEmpty()
        )
    }

    fun renameHistoryItem(context: Context, item: ConversionHistoryItem, newRawName: String) {
        val sourceUris = item.extraOutputUris.ifEmpty { listOf(item.outputUriString) }
        performOutputRename(
            context = context,
            sourceUris = sourceUris,
            extension = item.conversionType.outputExtension,
            newRawName = newRawName,
            historyId = item.id,
            previousPrimaryUri = item.outputUriString,
            hadMultipleOutputs = item.extraOutputUris.isNotEmpty()
        )
    }

    private fun performOutputRename(
        context: Context,
        sourceUris: List<String>,
        extension: String,
        newRawName: String,
        historyId: String,
        previousPrimaryUri: String,
        hadMultipleOutputs: Boolean
    ) {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    container.fileHelper.renameOutputFiles(
                        sourceUris = sourceUris,
                        newRawName = newRawName,
                        extension = extension
                    )
                }
            }
            outcome.onSuccess { renamed ->
                val updatedExtra = if (hadMultipleOutputs) renamed.allUris else emptyList()
                if (historyId.isNotBlank()) {
                    container.historyRepository.updateRenamedRecord(
                        id = historyId,
                        newOutputFileName = renamed.displayFileName,
                        newOutputUriString = renamed.primaryUriString,
                        newExtraOutputUris = updatedExtra,
                        newOutputSizeBytes = renamed.totalSizeBytes
                    )
                }
                _workspace.update { state ->
                    val currentSuccess = state.taskState as? ConversionTaskState.Success ?: return@update state
                    val matchesWorkspace = (historyId.isNotBlank() && currentSuccess.result.historyItemId == historyId) ||
                        currentSuccess.result.outputUriString == previousPrimaryUri
                    if (!matchesWorkspace) return@update state
                    state.copy(
                        taskState = ConversionTaskState.Success(
                            currentSuccess.result.copy(
                                outputUriString = renamed.primaryUriString,
                                outputFileName = renamed.displayFileName,
                                outputSizeBytes = renamed.totalSizeBytes,
                                extraOutputUris = if (currentSuccess.result.extraOutputUris.isNotEmpty()) {
                                    renamed.allUris
                                } else {
                                    emptyList()
                                }
                            )
                        )
                    )
                }
                Toast.makeText(context, "已重命名为：${renamed.displayFileName}", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "重命名失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun saveToSafUri(context: Context, sourceUriString: String, destinationUri: Uri) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    container.fileHelper.copyFileToUri(sourceUriString, destinationUri)
                    true
                }.getOrDefault(false)
            }
            Toast.makeText(
                context,
                if (ok) "文件已另存到指定目录" else "另存失败",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun removeHistoryItem(id: String) {
        container.historyRepository.removeRecord(id)
    }

    fun clearHistory() {
        container.historyRepository.clearHistory()
    }

    fun setThemeMode(mode: ThemeMode) {
        container.historyRepository.setThemeMode(mode)
    }

    fun refreshFontDiagnostics() {
        viewModelScope.launch(Dispatchers.IO) {
            _fontDiagnostics.value = FontFallbackManager.getDiagnostics()
        }
    }

    class Factory(private val container: OmniConvertContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return OmniConvertViewModel(container) as T
        }
    }
}
