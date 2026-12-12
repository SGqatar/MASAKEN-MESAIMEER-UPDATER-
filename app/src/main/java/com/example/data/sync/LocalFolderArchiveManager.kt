package com.example.data.sync

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

enum class ArchiveSubfolder(val dirName: String) {
    KEY_REGISTER("Key Register"),
    WEEKLY_MONTHLY("Weekly & Monthly Reports"),
    INSPECTIONS("Inspections"),
    KAHRAMAA("Kahramaa"),
    BACKUPS("Backups")
}

data class ArchivedFileResult(
    val fileName: String,
    val subfolder: ArchiveSubfolder,
    val publicDisplayPath: String,
    val cacheFile: File,
    val shareUri: Uri,
    val mimeType: String,
    val sizeBytes: Long
)

data class LocalArchiveEntry(
    val fileName: String,
    val subfolderName: String,
    val filePath: String,
    val sizeBytes: Long,
    val modifiedAtMillis: Long,
    val mimeType: String
)

class LocalFolderArchiveManager(private val context: Context) {

    private val exportsCacheDir: File
        get() = File(context.cacheDir, "exports").apply { mkdirs() }

    private val inspectionPhotosDir: File
        get() = File(context.filesDir, "inspection_photos").apply { mkdirs() }

    suspend fun saveExportArtifact(
        subfolder: ArchiveSubfolder,
        fileName: String,
        mimeType: String,
        bytes: ByteArray
    ): ArchivedFileResult = withContext(Dispatchers.IO) {
        val safeName = sanitizeFileName(fileName)
        val subCacheDir = File(exportsCacheDir, subfolder.dirName).apply { mkdirs() }
        val cacheFile = File(subCacheDir, safeName)
        require(isWithinDirectory(cacheFile, subCacheDir)) { "Blocked invalid export cache path." }
        FileOutputStream(cacheFile).use { it.write(bytes) }

        // Keep an indexed copy in app-private filesDir/Masaken Mesaimeer/<Subfolder>
        val appDocsDir = File(
            context.filesDir,
            "Masaken Mesaimeer/${subfolder.dirName}"
        ).apply { mkdirs() }
        val appDocFile = File(appDocsDir, safeName)
        require(isWithinDirectory(appDocFile, appDocsDir)) { "Blocked invalid export archive path." }
        if (appDocFile.canonicalPath != cacheFile.canonicalPath) {
            FileOutputStream(appDocFile).use { it.write(bytes) }
        }

        val shareUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            cacheFile
        )

        ArchivedFileResult(
            fileName = safeName,
            subfolder = subfolder,
            publicDisplayPath = appDocFile.absolutePath,
            cacheFile = cacheFile,
            shareUri = shareUri,
            mimeType = mimeType,
            sizeBytes = bytes.size.toLong()
        )
    }

    suspend fun listCachedArchives(): List<LocalArchiveEntry> = withContext(Dispatchers.IO) {
        val entries = mutableListOf<LocalArchiveEntry>()
        ArchiveSubfolder.entries.forEach { sub ->
            val dir = File(exportsCacheDir, sub.dirName)
            if (dir.exists()) {
                dir.listFiles()?.forEach { file ->
                    if (file.isFile) {
                        val mime = when {
                            file.name.endsWith(".json", ignoreCase = true) -> MIME_JSON
                            file.name.endsWith(".pdf", ignoreCase = true) -> MIME_PDF
                            else -> MIME_XLSX
                        }
                        entries.add(
                            LocalArchiveEntry(
                                fileName = file.name,
                                subfolderName = sub.dirName,
                                filePath = file.absolutePath,
                                sizeBytes = file.length(),
                                modifiedAtMillis = file.lastModified(),
                                mimeType = mime
                            )
                        )
                    }
                }
            }
        }
        entries.sortedByDescending { it.modifiedAtMillis }
    }

    fun getShareUriForPath(cachePath: String): Uri? {
        val file = File(cachePath)
        if (!file.exists() || !file.isFile) return null
        val allowed = isWithinDirectory(file, context.cacheDir) || isWithinDirectory(file, context.filesDir)
        if (!allowed) return null
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    fun createCameraTempFileUri(prefix: String = "meter"): Pair<Uri, File> {
        val cameraDir = File(context.cacheDir, "camera_tmp").apply { mkdirs() }
        val safePrefix = prefix.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "meter" }
        val tmpFile = File(cameraDir, "${safePrefix}_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", tmpFile)
        return uri to tmpFile
    }

    suspend fun importPickedPhotoToLocal(uri: Uri, prefix: String = "insp"): String? = withContext(Dispatchers.IO) {
        val tempDir = File(context.cacheDir, "picked_tmp").apply { mkdirs() }
        val safePrefix = prefix.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "insp" }
        val tempFile = File(tempDir, "${safePrefix}_pick_${System.currentTimeMillis()}.tmp")
        try {
            // Buffer once so cloud DocumentsProviders (e.g., Google Drive) only download once.
            val maxBytes = 35L * 1024L * 1024L
            var totalBytes = 0L
            val copied = context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        totalBytes += read
                        if (totalBytes > maxBytes) return@withContext null
                        out.write(buf, 0, read)
                    }
                }
                totalBytes > 0L
            } ?: false
            if (!copied || !tempFile.exists() || tempFile.length() <= 0L) return@withContext null

            decodeOrientScaleAndSaveJpeg(
                sourceFile = tempFile,
                safePrefix = safePrefix,
                quality = 84
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    suspend fun saveCameraTempPhotoToLocal(tempFile: File, prefix: String = "km_photo"): String? = withContext(Dispatchers.IO) {
        try {
            if (!isWithinAppStorage(context, tempFile)) return@withContext null
            if (!tempFile.exists() || !tempFile.isFile || tempFile.length() <= 0L) return@withContext null
            val safePrefix = prefix.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "km_photo" }
            val savedPath = decodeOrientScaleAndSaveJpeg(
                sourceFile = tempFile,
                safePrefix = safePrefix,
                quality = 86
            )
            if (savedPath != null) {
                runCatching { tempFile.delete() }
            }
            savedPath
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeOrientScaleAndSaveJpeg(
        sourceFile: File,
        safePrefix: String,
        quality: Int
    ): String? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, reqMaxDim = 1280)
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = BitmapFactory.decodeFile(sourceFile.absolutePath, decodeOpts) ?: return null

        val rotationDegrees = runCatching {
            when (ExifInterface(sourceFile.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)

        val oriented = if (rotationDegrees != 0f) {
            val matrix = Matrix().apply { postRotate(rotationDegrees) }
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else {
            decoded
        }

        val scaled = scaleBitmap(oriented, maxDim = 1280)
        val outFile = File(
            inspectionPhotosDir,
            "${safePrefix}_${System.currentTimeMillis()}_${(100..999).random()}.jpg"
        )
        FileOutputStream(outFile).use { fos ->
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, fos)
        }
        if (scaled !== oriented) oriented.recycle()
        scaled.recycle()
        return outFile.absolutePath
    }

    suspend fun loadScaledJpegForExcel(path: String, maxDim: Int = 720, quality: Int = 78): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val file = File(path)
            if (!isWithinAppStorage(context, file) || !file.exists() || !file.isFile) return@withContext null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, reqMaxDim = maxDim)
            }
            val decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return@withContext null
            val scaled = scaleBitmap(decoded, maxDim = maxDim)
            val baos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, baos)
            if (scaled !== decoded) decoded.recycle()
            scaled.recycle()
            baos.toByteArray()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun scaleBitmap(bitmap: Bitmap, maxDim: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= maxDim && h <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / maxOf(w, h).toFloat()
        return Bitmap.createScaledBitmap(
            bitmap,
            (w * ratio).toInt().coerceAtLeast(1),
            (h * ratio).toInt().coerceAtLeast(1),
            true
        )
    }

    companion object {
        const val MIME_XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        const val MIME_PDF = "application/pdf"
        const val MIME_JSON = "application/json"

        fun sanitizeFileName(raw: String): String {
            var clean = raw
                .replace(Regex("[\\u0000-\\u001F\\u007F/:*?\"<>|\\\\]"), "_")
                .trim()
            while (clean.contains("..")) {
                clean = clean.replace("..", "_")
            }
            clean = clean.trim('.', ' ')
            return clean.ifBlank { "export.bin" }
        }

        fun isWithinDirectory(candidate: File, baseDir: File): Boolean = try {
            val baseCanonical = baseDir.canonicalPath
            val candidateCanonical = candidate.canonicalPath
            candidateCanonical.startsWith(baseCanonical + File.separator)
        } catch (_: Exception) {
            false
        }

        fun isWithinAppStorage(context: Context, candidate: File): Boolean =
            isWithinDirectory(candidate, context.filesDir) || isWithinDirectory(candidate, context.cacheDir)

        fun calculateInSampleSize(width: Int, height: Int, reqMaxDim: Int): Int {
            var inSampleSize = 1
            if (width <= 0 || height <= 0) return inSampleSize
            while ((width / inSampleSize) > reqMaxDim * 2 || (height / inSampleSize) > reqMaxDim * 2) {
                inSampleSize *= 2
            }
            return inSampleSize
        }
    }
}
