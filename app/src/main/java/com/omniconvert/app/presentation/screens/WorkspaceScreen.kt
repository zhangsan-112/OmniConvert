package com.omniconvert.app.presentation.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.omniconvert.app.domain.model.ConversionOptions
import com.omniconvert.app.domain.model.ConversionType
import com.omniconvert.app.presentation.components.ConversionActionAndResultSection
import com.omniconvert.app.presentation.components.ConversionOptionsCard
import com.omniconvert.app.presentation.components.CustomOutputNameCard
import com.omniconvert.app.presentation.components.FileSelectionQueueCard
import com.omniconvert.app.presentation.state.OmniConvertViewModel
import com.omniconvert.app.presentation.state.WorkspaceUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceScreen(
    state: WorkspaceUiState,
    viewModel: OmniConvertViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val activeType = state.activeType
    val isMulti = activeType == ConversionType.IMAGES_TO_PDF || activeType == ConversionType.MERGE_PDF

    val singlePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.addSelectedUris(listOf(uri), append = false)
        }
    }

    val multiPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.addSelectedUris(uris, append = true)
        }
    }

    fun launchPicker(append: Boolean) {
        val mimeTypes = mimeTypesForConversion(activeType)
        if (isMulti) {
            multiPickerLauncher.launch(mimeTypes)
        } else {
            singlePickerLauncher.launch(mimeTypes)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "返回"
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = activeType.title,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = activeType.subtitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        val parameterOptions = remember(
            state.options.pagePreset,
            state.options.enforceLineSpacing135,
            state.options.filterOrphanPageNumbers,
            state.options.smartParagraphReassembly,
            state.options.imageScaleMode,
            state.options.imageQualityPercent,
            state.options.pdfRenderDpi,
            state.options.splitPageRangeExpression
        ) {
            state.options.copy(customOutputName = "")
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "queue") {
                FileSelectionQueueCard(
                    type = activeType,
                    files = state.selectedFiles,
                    onPickFiles = { launchPicker(append = false) },
                    onAddMoreFiles = { launchPicker(append = true) },
                    onRemoveAt = viewModel::removeInputFile,
                    onMove = viewModel::moveInputFile
                )
            }

            item(key = "options") {
                ConversionOptionsCard(
                    type = activeType,
                    options = parameterOptions,
                    onUpdateOptions = viewModel::updateOptions
                )
            }

            item(key = "custom_output_name") {
                CustomOutputNameCard(
                    customOutputName = state.options.customOutputName,
                    outputExtension = activeType.outputExtension,
                    onCustomNameChange = viewModel::updateCustomOutputName
                )
            }

            item(key = "actions") {
                ConversionActionAndResultSection(
                    type = activeType,
                    hasFiles = state.selectedFiles.isNotEmpty(),
                    taskState = state.taskState,
                    onStartConvert = viewModel::startConversion,
                    onOpenOutput = { summary ->
                        viewModel.openFile(context, summary.outputUriString, activeType.outputExtension)
                    },
                    onShareOutput = { summary ->
                        viewModel.shareFile(
                            context,
                            summary.outputUriString,
                            activeType.outputExtension,
                            summary.outputFileName
                        )
                    },
                    onExportDownloads = { summary ->
                        viewModel.exportToDownloads(
                            context = context,
                            uris = summary.extraOutputUris.ifEmpty { listOf(summary.outputUriString) },
                            fileName = summary.outputFileName,
                            extension = activeType.outputExtension
                        )
                    },
                    onRenameOutput = { _, newName ->
                        viewModel.renameCurrentOutput(context, newName)
                    },
                    onResetError = viewModel::resetTaskState
                )
            }
        }
    }
}

private fun mimeTypesForConversion(type: ConversionType): Array<String> = when (type) {
    ConversionType.DOCX_TO_PDF -> arrayOf(
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/octet-stream",
        "*/*"
    )
    ConversionType.PDF_TO_DOCX,
    ConversionType.PDF_TO_IMAGES,
    ConversionType.MERGE_PDF,
    ConversionType.SPLIT_PDF -> arrayOf("application/pdf")
    ConversionType.IMAGES_TO_PDF -> arrayOf("image/*")
    ConversionType.TEXT_TO_PDF -> arrayOf("text/plain", "text/markdown", "text/*", "*/*")
}
