package com.omniconvert.app.presentation.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.MergeType
import androidx.compose.material.icons.automirrored.rounded.TextSnippet
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.omniconvert.app.domain.engine.FontCandidateStatus
import com.omniconvert.app.domain.model.ConversionHistoryItem
import com.omniconvert.app.domain.model.ConversionType
import com.omniconvert.app.presentation.components.OmniFeatureCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    recentHistory: List<ConversionHistoryItem>,
    fontDiagnostics: List<FontCandidateStatus>,
    onSelectTool: (ConversionType) -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val loadedFontsCount = fontDiagnostics.count { it.loaded }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = {
                    Column {
                        Text(
                            text = "OmniConvert",
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "高还原度本地离线文档转换引擎",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                scrollBehavior = scrollBehavior
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                EngineStatusHeroCard(
                    loadedFontsCount = loadedFontsCount,
                    totalFontProbes = fontDiagnostics.size,
                    recentCount = recentHistory.size,
                    onClickFonts = onOpenSettings,
                    onClickHistory = onOpenHistory
                )
            }

            item {
                SectionHeader("高保真文档双向引擎")
            }

            items(
                items = listOf(
                    ConversionType.DOCX_TO_PDF,
                    ConversionType.PDF_TO_DOCX,
                    ConversionType.TEXT_TO_PDF
                ),
                key = { it.name }
            ) { type ->
                val (icon, container, content) = styleForType(type)
                OmniFeatureCard(
                    type = type,
                    icon = icon,
                    accentContainerColor = container,
                    accentContentColor = content,
                    onClick = { onSelectTool(type) }
                )
            }

            item {
                Spacer(modifier = Modifier.height(4.dp))
                SectionHeader("图像与 PDF 工具箱")
            }

            items(
                items = listOf(
                    ConversionType.IMAGES_TO_PDF,
                    ConversionType.PDF_TO_IMAGES,
                    ConversionType.MERGE_PDF,
                    ConversionType.SPLIT_PDF
                ),
                key = { it.name }
            ) { type ->
                val (icon, container, content) = styleForType(type)
                OmniFeatureCard(
                    type = type,
                    icon = icon,
                    accentContainerColor = container,
                    accentContentColor = content,
                    onClick = { onSelectTool(type) }
                )
            }

            item {
                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun EngineStatusHeroCard(
    loadedFontsCount: Int,
    totalFontProbes: Int,
    recentCount: Int,
    onClickFonts: () -> Unit,
    onClickHistory: () -> Unit
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "DocumentIR + 多字体回退内核已就绪",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Text(
                text = "支持 Word 页边距/表格比例精准还原、OpenPDF 1.35x 行距与防跨页截断、PDFBox 视觉坐标段落重组。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    onClick = onClickFonts,
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FontDownload,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "已缓存 $loadedFontsCount/$totalFontProbes 字体",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }

                Surface(
                    onClick = onClickHistory,
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Description,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "历史记录 $recentCount 项",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
    )
}

@Composable
private fun styleForType(
    type: ConversionType
): Triple<ImageVector, androidx.compose.ui.graphics.Color, androidx.compose.ui.graphics.Color> {
    val cs = MaterialTheme.colorScheme
    return when (type) {
        ConversionType.DOCX_TO_PDF -> Triple(Icons.Rounded.PictureAsPdf, cs.primaryContainer, cs.onPrimaryContainer)
        ConversionType.PDF_TO_DOCX -> Triple(Icons.Rounded.Description, cs.secondaryContainer, cs.onSecondaryContainer)
        ConversionType.TEXT_TO_PDF -> Triple(Icons.AutoMirrored.Rounded.TextSnippet, cs.tertiaryContainer, cs.onTertiaryContainer)
        ConversionType.IMAGES_TO_PDF -> Triple(Icons.Rounded.Collections, cs.primaryContainer, cs.onPrimaryContainer)
        ConversionType.PDF_TO_IMAGES -> Triple(Icons.Rounded.Collections, cs.secondaryContainer, cs.onSecondaryContainer)
        ConversionType.MERGE_PDF -> Triple(Icons.AutoMirrored.Rounded.MergeType, cs.tertiaryContainer, cs.onTertiaryContainer)
        ConversionType.SPLIT_PDF -> Triple(Icons.AutoMirrored.Rounded.CallSplit, cs.primaryContainer, cs.onPrimaryContainer)
    }
}
