package com.omniconvert.app.presentation.components

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.omniconvert.app.data.storage.DocumentFileHelper
import com.omniconvert.app.domain.model.ConversionOptions
import com.omniconvert.app.domain.model.ConversionResultSummary
import com.omniconvert.app.domain.model.ConversionTaskState
import com.omniconvert.app.domain.model.ConversionType
import com.omniconvert.app.domain.model.ImageScaleMode
import com.omniconvert.app.domain.model.OutputFileNameUtils
import com.omniconvert.app.domain.model.PagePresetOption
import com.omniconvert.app.domain.model.SelectedInputFile
import kotlin.math.roundToInt

@Composable
fun OmniFeatureCard(
    type: ConversionType,
    icon: ImageVector,
    accentContainerColor: Color,
    accentContentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    ElevatedCard(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(accentContainerColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = type.title,
                    tint = accentContentColor,
                    modifier = Modifier.size(28.dp)
                )
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = type.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "${type.inputExtensionLabel} → .${type.outputExtension}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = type.subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun FileSelectionQueueCard(
    type: ConversionType,
    files: List<SelectedInputFile>,
    onPickFiles: () -> Unit,
    onAddMoreFiles: () -> Unit,
    onRemoveAt: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val isMulti = type == ConversionType.IMAGES_TO_PDF || type == ConversionType.MERGE_PDF

    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (files.isEmpty()) "选择输入文件" else "已就绪 (${files.size})",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "支持格式：${type.inputExtensionLabel}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (files.isNotEmpty() && isMulti) {
                    FilledTonalButton(onClick = onAddMoreFiles) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("追加")
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (files.isEmpty()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .clickable(onClick = onPickFiles),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(
                        modifier = Modifier.padding(vertical = 28.dp, horizontal = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = if (isMulti) "点击从本机选择多个文件" else "点击从本机选择文件",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = "全程本地离线处理，文档不上传云端",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    files.forEachIndexed { index, file ->
                        OutlinedCard(
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (type == ConversionType.IMAGES_TO_PDF) {
                                    AsyncImage(
                                        model = Uri.parse(file.uriString),
                                        contentDescription = file.displayName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MaterialTheme.colorScheme.primaryContainer),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Description,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = file.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = DocumentFileHelper.formatByteSize(file.sizeBytes),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                if (isMulti && files.size > 1) {
                                    IconButton(
                                        onClick = { onMove(index, index - 1) },
                                        enabled = index > 0
                                    ) {
                                        Icon(Icons.Rounded.ArrowUpward, contentDescription = "上移")
                                    }
                                    IconButton(
                                        onClick = { onMove(index, index + 1) },
                                        enabled = index < files.lastIndex
                                    ) {
                                        Icon(Icons.Rounded.ArrowDownward, contentDescription = "下移")
                                    }
                                }

                                IconButton(onClick = { onRemoveAt(index) }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "移除")
                                }
                            }
                        }
                    }

                    if (!isMulti) {
                        OutlinedButton(
                            onClick = onPickFiles,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("重新选择文件")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConversionOptionsCard(
    type: ConversionType,
    options: ConversionOptions,
    onUpdateOptions: ((ConversionOptions) -> ConversionOptions) -> Unit,
    modifier: Modifier = Modifier
) {
    if (type == ConversionType.MERGE_PDF) return

    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "排版与引擎参数",
                style = MaterialTheme.typography.titleMedium
            )

            if (type == ConversionType.DOCX_TO_PDF ||
                type == ConversionType.IMAGES_TO_PDF ||
                type == ConversionType.TEXT_TO_PDF
            ) {
                Text(
                    text = "目标纸张规格",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PagePresetOption.entries.forEach { preset ->
                        if (type != ConversionType.DOCX_TO_PDF && preset == PagePresetOption.ORIGINAL) {
                            return@forEach
                        }
                        FilterChip(
                            selected = options.pagePreset == preset,
                            onClick = { onUpdateOptions { it.copy(pagePreset = preset) } },
                            label = { Text(preset.label) }
                        )
                    }
                }
            }

            if (type == ConversionType.DOCX_TO_PDF) {
                OptionSwitchRow(
                    title = "强制 1.35 倍舒适行距",
                    subtitle = "按照字号 × 1.35f 自动优化行距，防止中文拥挤",
                    checked = options.enforceLineSpacing135,
                    onCheckedChange = { checked ->
                        onUpdateOptions { it.copy(enforceLineSpacing135 = checked) }
                    }
                )
            }

            if (type == ConversionType.PDF_TO_DOCX) {
                OptionSwitchRow(
                    title = "智能自然段重组",
                    subtitle = "依据视觉基线坐标、首行缩进与标点自动合并碎片断行",
                    checked = options.smartParagraphReassembly,
                    onCheckedChange = { checked ->
                        onUpdateOptions { it.copy(smartParagraphReassembly = checked) }
                    }
                )
                OptionSwitchRow(
                    title = "过滤孤立页码",
                    subtitle = "自动剔除页眉/页脚中孤立的阿拉伯/中文页码编号",
                    checked = options.filterOrphanPageNumbers,
                    onCheckedChange = { checked ->
                        onUpdateOptions { it.copy(filterOrphanPageNumbers = checked) }
                    }
                )
            }

            if (type == ConversionType.IMAGES_TO_PDF) {
                Text(
                    text = "图片缩放策略",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ImageScaleMode.entries.forEach { mode ->
                        FilterChip(
                            selected = options.imageScaleMode == mode,
                            onClick = { onUpdateOptions { it.copy(imageScaleMode = mode) } },
                            label = { Text(mode.label) }
                        )
                    }
                }
                Column {
                    Text(
                        text = "图像压缩质量：${options.imageQualityPercent}%",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Slider(
                        value = options.imageQualityPercent.toFloat(),
                        onValueChange = { value ->
                            onUpdateOptions { it.copy(imageQualityPercent = value.roundToInt()) }
                        },
                        valueRange = 50f..100f
                    )
                }
            }

            if (type == ConversionType.PDF_TO_IMAGES) {
                Text(
                    text = "渲染清晰度（DPI）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(144, 200, 300).forEach { dpi ->
                        FilterChip(
                            selected = options.pdfRenderDpi == dpi,
                            onClick = { onUpdateOptions { it.copy(pdfRenderDpi = dpi) } },
                            label = { Text("$dpi DPI") }
                        )
                    }
                }
            }

            if (type == ConversionType.SPLIT_PDF) {
                OutlinedTextField(
                    value = options.splitPageRangeExpression,
                    onValueChange = { expr ->
                        onUpdateOptions { it.copy(splitPageRangeExpression = expr) }
                    },
                    label = { Text("提取页码范围（例如 1-3, 5, 8）") },
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Done
                    ),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
fun CustomOutputNameCard(
    customOutputName: String,
    outputExtension: String,
    onCustomNameChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val cleanExt = outputExtension.trim().trimStart('.')
    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = customOutputName,
                onValueChange = onCustomNameChange,
                label = { Text("自定义导出文件名（可选）") },
                placeholder = { Text("留空则按原文件名与时间戳自动命名") },
                trailingIcon = {
                    FilenameExtensionTrailing(
                        extensionLabel = ".$cleanExt",
                        onClear = if (customOutputName.isNotEmpty()) {
                            { onCustomNameChange("") }
                        } else {
                            null
                        }
                    )
                },
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Done
                ),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun FilenameExtensionTrailing(
    extensionLabel: String,
    onClear: (() -> Unit)?
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(end = 8.dp)
    ) {
        if (onClear != null) {
            IconButton(onClick = onClear) {
                Icon(Icons.Rounded.Close, contentDescription = "清除自定义文件名")
            }
        }
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
            shape = MaterialTheme.shapes.small
        ) {
            Text(
                text = extensionLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun OptionSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun ConversionActionAndResultSection(
    type: ConversionType,
    hasFiles: Boolean,
    taskState: ConversionTaskState,
    onStartConvert: () -> Unit,
    onOpenOutput: (ConversionResultSummary) -> Unit,
    onShareOutput: (ConversionResultSummary) -> Unit,
    onExportDownloads: (ConversionResultSummary) -> Unit,
    onRenameOutput: (ConversionResultSummary, String) -> Unit,
    onResetError: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        val isRunning = taskState is ConversionTaskState.Running

        Button(
            onClick = onStartConvert,
            enabled = hasFiles && !isRunning,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = MaterialTheme.shapes.large
        ) {
            Text(
                text = if (isRunning) "本地转换处理中…" else "开始高保真转换",
                style = MaterialTheme.typography.titleMedium
            )
        }

        AnimatedVisibility(
            visible = taskState is ConversionTaskState.Running,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            if (taskState is ConversionTaskState.Running) {
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = taskState.stageMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "${(taskState.progress * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        LinearProgressIndicator(
                            progress = { taskState.progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(CircleShape)
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = taskState is ConversionTaskState.Success,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            if (taskState is ConversionTaskState.Success) {
                val res = taskState.result
                var showRenameDialog by remember(res.outputUriString) { mutableStateOf(false) }

                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "转换成功 (${res.durationMs} ms)",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = res.outputFileName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { showRenameDialog = true }) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = "重命名",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("重命名")
                            }
                        }
                        Text(
                            text = "${res.detailNote} · ${DocumentFileHelper.formatByteSize(res.outputSizeBytes)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = { onOpenOutput(res) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("打开")
                            }
                            FilledTonalButton(
                                onClick = { onExportDownloads(res) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("存下载")
                            }
                            OutlinedButton(
                                onClick = { onShareOutput(res) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("分享")
                            }
                        }
                    }
                }

                if (showRenameDialog) {
                    RenameOutputFileDialog(
                        initialDisplayName = res.outputFileName,
                        extension = type.outputExtension,
                        isMultiOutput = res.extraOutputUris.size > 1,
                        onDismiss = { showRenameDialog = false },
                        onConfirm = { newName ->
                            showRenameDialog = false
                            onRenameOutput(res, newName)
                        }
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = taskState is ConversionTaskState.Error,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            if (taskState is ConversionTaskState.Error) {
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = taskState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        OutlinedButton(
                            onClick = onResetError,
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            )
                        ) {
                            Text("知道了")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RenameOutputFileDialog(
    initialDisplayName: String,
    extension: String,
    isMultiOutput: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val cleanExt = extension.trim().trimStart('.')
    var draftName by remember(initialDisplayName) {
        mutableStateOf(OutputFileNameUtils.editableBaseNameFromDisplay(initialDisplayName, cleanExt))
    }
    val sanitizedPreview = OutputFileNameUtils.sanitizeBaseName(
        rawName = draftName,
        expectedExtension = cleanExt,
        fallback = ""
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("重命名导出文件") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draftName,
                    onValueChange = { draftName = it },
                    label = { Text("新文件名") },
                    trailingIcon = {
                        FilenameExtensionTrailing(
                            extensionLabel = if (isMultiOutput) "_p1.$cleanExt" else ".$cleanExt",
                            onClear = if (draftName.isNotEmpty()) {
                                { draftName = "" }
                            } else {
                                null
                            }
                        )
                    },
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Done
                    ),
                    isError = draftName.isNotEmpty() && sanitizedPreview.isEmpty(),
                    supportingText = {
                        Text(
                            if (isMultiOutput) {
                                "批量图片将按顺序重命名为 _p1、_p2….$cleanExt"
                            } else {
                                "将同步更新本地输出、历史记录与后续下载名称"
                            }
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(draftName) },
                enabled = sanitizedPreview.isNotBlank()
            ) {
                Text("确定")
            }
        }
    )
}
