package com.example.core.filesystem

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.example.core.common.AppDispatchers
import com.example.core.common.AppResult
import com.example.core.common.GitFlowError
import com.example.core.security.PathSafety
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.withContext

data class ImportPreviewItem(
  val sourceUri: Uri,
  val relativeDestinationPath: String,
  val sizeBytes: Long,
  val willOverwrite: Boolean,
  val exceedsSizeLimit: Boolean = false,
)

data class ImportExecutionResult(
  val importedPaths: List<String>,
  val skippedOversizedPaths: List<String>,
  val totalBytesCopied: Long,
)

/**
 * Result of scanning a folder picked with SAF.
 *
 * [rootFolderName] is the sanitized display name of the selected folder itself, and [items] are the
 * preview entries using the destination paths matching the requested root-folder handling.
 */
data class FolderImportPreview(
  val rootFolderName: String,
  val items: List<ImportPreviewItem>,
)

/**
 * Handles importing individual files and complete directory trees via Android Storage Access
 * Framework (SAF), preserving nested folder hierarchies and protecting against path traversal
 * and oversized artifacts.
 */
class SafImportManager(
  private val context: Context,
  private val dispatchers: AppDispatchers,
) {

  suspend fun previewFiles(
    uris: List<Uri>,
    repoRootPath: String,
    targetSubdir: String = "",
    maxFileBytes: Long = DEFAULT_MAX_FILE_BYTES,
  ): AppResult<List<ImportPreviewItem>> =
    withContext(dispatchers.io) {
      runCatching {
        val repoRoot = File(repoRootPath)
        val cleanSubdir = targetSubdir.trim().trim('/')
        uris.map { uri ->
          val (name, size) = queryFileMeta(uri)
          val safeName = PathSafety.sanitizeFileName(name)
          val rel = if (cleanSubdir.isEmpty()) safeName else "$cleanSubdir/$safeName"
          val dest = PathSafety.resolveSafe(repoRoot, rel)
          ImportPreviewItem(
            sourceUri = uri,
            relativeDestinationPath = rel,
            sizeBytes = size,
            willOverwrite = dest.exists(),
            exceedsSizeLimit = size > maxFileBytes,
          )
        }
      }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Failure(GitFlowError.fromThrowable(it, "Inspect selected files")) },
      )
    }

  /**
   * Scans the folder selected through SAF.
   *
   * When [preserveRootFolderName] is true, imported files keep the selected folder itself in their
   * destination path (e.g. `Stats/app.py`). When false, only the folder's contents are imported
   * (e.g. `app.py` at the target directory), which matches the common GitHub layout where files sit
   * at the repository root.
   */
  suspend fun previewFolderTree(
    treeUri: Uri,
    repoRootPath: String,
    targetSubdir: String = "",
    preserveRootFolderName: Boolean = true,
    maxFileBytes: Long = DEFAULT_MAX_FILE_BYTES,
  ): AppResult<FolderImportPreview> =
    withContext(dispatchers.io) {
      runCatching {
        val repoRoot = File(repoRootPath)
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
        val (rootDisplayName, _) = queryFileMeta(rootDocUri)
        val safeRootName =
          runCatching { PathSafety.sanitizeFileName(rootDisplayName) }.getOrElse { "folder" }
        val basePrefix = buildString {
          val sub = targetSubdir.trim().trim('/')
          if (sub.isNotEmpty()) append(sub)
          if (preserveRootFolderName) {
            if (isNotEmpty()) append('/')
            append(safeRootName)
          }
        }

        val collected = mutableListOf<ImportPreviewItem>()
        traverseTree(
          treeUri = treeUri,
          parentDocId = rootDocId,
          relativePrefix = basePrefix,
          repoRoot = repoRoot,
          maxFileBytes = maxFileBytes,
          out = collected,
        )
        FolderImportPreview(rootFolderName = safeRootName, items = collected)
      }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Failure(GitFlowError.fromThrowable(it, "Scan folder")) },
      )
    }

  suspend fun executeImport(
    items: List<ImportPreviewItem>,
    repoRootPath: String,
    skipOversized: Boolean = true,
  ): AppResult<ImportExecutionResult> =
    withContext(dispatchers.io) {
      runCatching {
        val repoRoot = File(repoRootPath)
        val imported = mutableListOf<String>()
        val skipped = mutableListOf<String>()
        var totalBytes = 0L

        for (item in items) {
          if (item.exceedsSizeLimit && skipOversized) {
            skipped.add(item.relativeDestinationPath)
            continue
          }
          val destFile = PathSafety.resolveSafe(repoRoot, item.relativeDestinationPath)
          destFile.parentFile?.mkdirs()

          val tempFile = File(destFile.parentFile, ".${destFile.name}.import.tmp")
          try {
            val copied = copyUriToFile(item.sourceUri, tempFile)
            if (!tempFile.renameTo(destFile)) {
              tempFile.copyTo(destFile, overwrite = true)
            }
            totalBytes += copied
            imported.add(item.relativeDestinationPath)
          } finally {
            if (tempFile.exists()) tempFile.delete()
          }
        }

        ImportExecutionResult(
          importedPaths = imported,
          skippedOversizedPaths = skipped,
          totalBytesCopied = totalBytes,
        )
      }.fold(
        onSuccess = { AppResult.Success(it) },
        onFailure = { AppResult.Failure(GitFlowError.fromThrowable(it, "Import files")) },
      )
    }

  private fun traverseTree(
    treeUri: Uri,
    parentDocId: String,
    relativePrefix: String,
    repoRoot: File,
    maxFileBytes: Long,
    out: MutableList<ImportPreviewItem>,
  ) {
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
    val projection =
      arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_SIZE,
      )
    context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
      val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
      val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
      val mimeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
      val sizeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)

      while (cursor.moveToNext()) {
        val docId = cursor.getString(idIdx)
        val rawName = cursor.getString(nameIdx) ?: continue
        val mime = cursor.getString(mimeIdx) ?: ""
        val size = if (cursor.isNull(sizeIdx)) 0L else cursor.getLong(sizeIdx)

        // Never overwrite or import a nested .git directory
        if (rawName == ".git") continue
        val safeName = PathSafety.sanitizeFileName(rawName)
        val relPath = if (relativePrefix.isEmpty()) safeName else "$relativePrefix/$safeName"

        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
          traverseTree(treeUri, docId, relPath, repoRoot, maxFileBytes, out)
        } else {
          val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
          val dest = PathSafety.resolveSafe(repoRoot, relPath)
          out.add(
            ImportPreviewItem(
              sourceUri = docUri,
              relativeDestinationPath = relPath,
              sizeBytes = size,
              willOverwrite = dest.exists(),
              exceedsSizeLimit = size > maxFileBytes,
            )
          )
        }
      }
    }
  }

  private fun copyUriToFile(uri: Uri, dest: File): Long {
    var total = 0L
    context.contentResolver.openInputStream(uri)?.use { input ->
      FileOutputStream(dest).use { output ->
        val buffer = ByteArray(16 * 1024)
        while (true) {
          val read = input.read(buffer)
          if (read <= 0) break
          output.write(buffer, 0, read)
          total += read
        }
      }
    } ?: error("Permission denied or unreadable document: $uri")
    return total
  }

  private fun queryFileMeta(uri: Uri): Pair<String, Long> {
    var name = uri.lastPathSegment?.substringAfterLast('/') ?: "imported_file"
    var size = 0L
    val cursor: Cursor? =
      context.contentResolver.query(
        uri,
        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
        null,
        null,
        null,
      )
    cursor?.use {
      if (it.moveToFirst()) {
        val nameCol = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        val sizeCol = it.getColumnIndex(OpenableColumns.SIZE)
        if (nameCol >= 0 && !it.isNull(nameCol)) name = it.getString(nameCol)
        if (sizeCol >= 0 && !it.isNull(sizeCol)) size = it.getLong(sizeCol)
      }
    }
    return name to size
  }

  companion object {
    const val DEFAULT_MAX_FILE_BYTES: Long = 50L * 1024L * 1024L // 50 MB GitHub soft limit guard
  }
}
