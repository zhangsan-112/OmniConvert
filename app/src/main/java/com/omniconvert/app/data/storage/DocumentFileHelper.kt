package com.omniconvert.app.data.storage

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.omniconvert.app.domain.model.OutputFileNameUtils
import com.omniconvert.app.domain.model.SelectedInputFile
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Storage & SAF helper managing document reads, FileProvider output URIs, Downloads export,
 * and external viewer/share intents.
 */
class DocumentFileHelper(private val context: Context) {

    private val outputDir: File
        get() = File(context.filesDir, "converted").apply { mkdirs() }

    private val tempCacheDir: File
        get() = File(context.cacheDir, "omni_work").apply { mkdirs() }

    fun inspectUri(uri: Uri): SelectedInputFile {
        var displayName = "document"
        var sizeBytes = 0L

        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) {
                    displayName = cursor.getString(nameIdx) ?: displayName
                }
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                    sizeBytes = cursor.getLong(sizeIdx)
                }
            }
        }

        val mimeType = context.contentResolver.getType(uri)
        return SelectedInputFile(
            uriString = uri.toString(),
            displayName = displayName,
            sizeBytes = sizeBytes,
            mimeType = mimeType
        )
    }

    fun openInputStream(uriString: String): InputStream {
        val uri = Uri.parse(uriString)
        return context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("无法读取所选文件：$uriString")
    }

    fun copyUriToTempFile(uriString: String, prefix: String = "input", suffix: String = ".tmp"): File {
        val tempFile = File.createTempFile(prefix, suffix, tempCacheDir)
        openInputStream(uriString).use { input ->
            FileOutputStream(tempFile).use { output ->
                input.copyTo(output)
            }
        }
        return tempFile
    }

    data class RenamedOutputs(
        val primaryUriString: String,
        val displayFileName: String,
        val allUris: List<String>,
        val totalSizeBytes: Long
    )

    fun createOutputFile(
        baseName: String,
        extension: String,
        customOutputName: String = ""
    ): File {
        val cleanExt = extension.trim().trimStart('.').ifBlank { "bin" }
        if (customOutputName.isNotBlank()) {
            val customBase = OutputFileNameUtils.sanitizeBaseName(customOutputName, cleanExt)
            return resolveUniqueOutputFile(customBase, cleanExt)
        }
        val cleanBase = OutputFileNameUtils.sanitizeBaseName(
            rawName = baseName.substringBeforeLast('.'),
            expectedExtension = cleanExt
        )
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        return resolveUniqueOutputFile("${cleanBase}_${stamp}", cleanExt)
    }

    private fun resolveUniqueOutputFile(cleanBase: String, extension: String): File {
        var candidate = File(outputDir, "$cleanBase.$extension")
        var counter = 1
        while (candidate.exists()) {
            candidate = File(outputDir, "${cleanBase}_${counter}.$extension")
            counter++
        }
        return candidate
    }

    fun resolveConvertedFile(uriString: String): File? {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return null
        val outputRootCanonical = outputDir.canonicalFile
        val candidate = when {
            uri.scheme == "content" && uri.authority == "${context.packageName}.fileprovider" -> {
                val segments = uri.pathSegments
                if (segments.size != 2 || segments[0] != "converted_docs") return null
                File(outputDir, segments[1])
            }
            uri.scheme == "file" && uri.path != null -> File(uri.path!!)
            else -> return null
        }
        val canonical = runCatching { candidate.canonicalFile }.getOrNull() ?: return null
        if (canonical.parentFile != outputRootCanonical || !canonical.exists()) return null
        return canonical
    }

    fun renameOutputFiles(
        sourceUris: List<String>,
        newRawName: String,
        extension: String
    ): RenamedOutputs {
        val cleanExt = extension.trim().trimStart('.').ifBlank { "bin" }
        val cleanBase = OutputFileNameUtils.sanitizeBaseName(
            rawName = newRawName,
            expectedExtension = cleanExt,
            fallback = ""
        )
        require(cleanBase.isNotBlank()) { "请输入有效的文件名" }
        require(sourceUris.isNotEmpty()) { "没有可重命名的导出文件" }

        val sourceFiles = sourceUris.mapNotNull { resolveConvertedFile(it) }
        require(sourceFiles.size == sourceUris.size) { "原导出文件不存在或已被清理，无法重命名" }

        val renamedFiles = sourceFiles.mapIndexed { index, sourceFile ->
            val targetBase = if (sourceFiles.size == 1) cleanBase else "${cleanBase}_p${index + 1}"
            val desiredName = "$targetBase.$cleanExt"
            if (sourceFile.name == desiredName) {
                sourceFile
            } else {
                val targetFile = resolveUniqueOutputFile(targetBase, cleanExt)
                val moved = sourceFile.renameTo(targetFile) || run {
                    sourceFile.copyTo(targetFile, overwrite = false)
                    sourceFile.delete()
                }
                check(moved && targetFile.exists()) { "文件重命名失败：${sourceFile.name}" }
                targetFile
            }
        }

        val newUris = renamedFiles.map { getShareableUri(it).toString() }
        return RenamedOutputs(
            primaryUriString = newUris.first(),
            displayFileName = OutputFileNameUtils.formatDisplayFileName(renamedFiles.map { it.name }),
            allUris = newUris,
            totalSizeBytes = renamedFiles.sumOf { it.length() }
        )
    }

    fun getShareableUri(file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    fun copyFileToUri(sourceUriString: String, targetUri: Uri) {
        openInputStream(sourceUriString).use { input ->
            context.contentResolver.openOutputStream(targetUri)?.use { output ->
                input.copyTo(output)
            } ?: throw IllegalStateException("无法写入目标存储位置")
        }
    }

    fun exportResultToDownloads(
        uris: List<String>,
        displayFileName: String,
        extension: String
    ): List<String> {
        val cleanExt = extension.trim().trimStart('.').ifBlank { "bin" }
        val mimeType = mimeTypeForExtension(cleanExt)
        if (uris.isEmpty()) return emptyList()
        if (uris.size == 1) {
            val safeBase = OutputFileNameUtils.sanitizeBaseName(displayFileName, cleanExt)
            val targetName = "$safeBase.$cleanExt"
            val exported = exportToDownloads(uris.first(), targetName, mimeType) ?: return emptyList()
            val resolvedName = inspectUri(exported).displayName.ifBlank { targetName }
            return listOf(resolvedName)
        }
        return uris.mapIndexedNotNull { index, uriStr ->
            val fallbackName = "OmniConvert_p${index + 1}.$cleanExt"
            val actualName = resolveConvertedFile(uriStr)?.name
                ?: runCatching { inspectUri(Uri.parse(uriStr)).displayName }.getOrNull()
                ?: fallbackName
            val exported = exportToDownloads(uriStr, actualName, mimeType)
            exported?.let { runCatching { inspectUri(it).displayName }.getOrNull() ?: actualName }
        }
    }

    fun exportToDownloads(sourceUriString: String, fileName: String, mimeType: String): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/OmniConvert")
        }
        val resolver = context.contentResolver
        val destUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        openInputStream(sourceUriString).use { input ->
            resolver.openOutputStream(destUri)?.use { output ->
                input.copyTo(output)
            }
        }
        return destUri
    }

    fun createOpenIntent(uriString: String, mimeType: String): Intent {
        val uri = Uri.parse(uriString)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun createShareIntent(uriString: String, mimeType: String, title: String): Intent {
        val uri = Uri.parse(uriString)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, title).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun writeStream(targetFile: File, block: (OutputStream) -> Unit) {
        FileOutputStream(targetFile).use(block)
    }

    fun clearWorkCache() {
        tempCacheDir.listFiles()?.forEach { it.delete() }
    }

    companion object {
        fun mimeTypeForExtension(ext: String): String = when (ext.lowercase()) {
            "pdf" -> "application/pdf"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            else -> "*/*"
        }

        fun formatByteSize(bytes: Long): String {
            if (bytes <= 0L) return "0 B"
            val kb = bytes / 1024.0
            if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
            val mb = kb / 1024.0
            return String.format(Locale.US, "%.2f MB", mb)
        }
    }
}
