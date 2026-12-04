package com.pixelmaster.camera.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface ExportResult {
    data class Success(val locationLabel: String, val uri: Uri) : ExportResult
    data class Failure(val reason: String) : ExportResult
}

class ReportExporter(private val context: Context) {

    companion object {
        private const val TAG = "ReportExporter"
    }

    suspend fun saveToDownloads(
        content: String,
        fileName: String = ReportFormatter.REPORT_FILE_NAME
    ): ExportResult = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val uri = try {
            resolver.insert(collection, values)
        } catch (e: Exception) {
            Log.e(TAG, "MediaStore insert failed", e)
            return@withContext ExportResult.Failure("MediaStore insert failed: ${e.message}")
        } ?: return@withContext ExportResult.Failure("MediaStore returned null URI")

        try {
            resolver.openOutputStream(uri)?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: return@withContext ExportResult.Failure("Unable to open output stream for $uri")

            val finalizeValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(uri, finalizeValues, null, null)
            ExportResult.Success("Downloads/$fileName", uri)
        } catch (e: Exception) {
            Log.e(TAG, "Failed writing report to Downloads", e)
            try {
                resolver.delete(uri, null, null)
            } catch (_: Exception) {
            }
            ExportResult.Failure("Write failed: ${e.message}")
        }
    }

    suspend fun writeToUri(uri: Uri, content: String): ExportResult = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: return@withContext ExportResult.Failure("Unable to open selected document URI")
            ExportResult.Success(uri.lastPathSegment ?: ReportFormatter.REPORT_FILE_NAME, uri)
        } catch (e: Exception) {
            Log.e(TAG, "Failed writing report to custom URI", e)
            ExportResult.Failure("Document export failed: ${e.message}")
        }
    }
}
