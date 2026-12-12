package com.example.data.sync

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipInputStream

class DocxTemplateLogoExtractor(private val context: Context) {

    private val brandingDir: File
        get() = File(context.filesDir, BRANDING_DIR_NAME)

    private val masakenLogoFile: File
        get() = File(brandingDir, MASAKEN_LOGO_FILE)

    private val waseefLogoFile: File
        get() = File(brandingDir, WASEEF_LOGO_FILE)

    fun hasCustomLogos(): Boolean =
        (masakenLogoFile.exists() && masakenLogoFile.length() > 0L) ||
            (waseefLogoFile.exists() && waseefLogoFile.length() > 0L)

    fun loadLogoBitmaps(): Pair<Bitmap?, Bitmap?> {
        val left = if (masakenLogoFile.exists()) {
            runCatching { BitmapFactory.decodeFile(masakenLogoFile.absolutePath) }.getOrNull()
        } else null
        val right = if (waseefLogoFile.exists()) {
            runCatching { BitmapFactory.decodeFile(waseefLogoFile.absolutePath) }.getOrNull()
        } else null
        return left to right
    }

    fun resetToDefault(): Boolean {
        val dir = brandingDir
        if (!dir.exists()) return true
        val deletedLeft = !masakenLogoFile.exists() || masakenLogoFile.delete()
        val deletedRight = !waseefLogoFile.exists() || waseefLogoFile.delete()
        return deletedLeft && deletedRight
    }

    suspend fun importFromUri(uri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val stream = context.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(IllegalArgumentException("Unable to open selected DOCX file."))
            stream.use { importFromStream(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(e.localizedMessage ?: "Failed to read DOCX template."))
        }
    }

    suspend fun importFromStream(inputStream: InputStream): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val mediaEntries = linkedMapOf<String, ByteArray>()
            val relTargetsInOrder = mutableListOf<String>()
            var totalBytesRead = 0L

            ZipInputStream(inputStream).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val name = entry.name.replace('\\', '/')
                    if (!entry.isDirectory && !name.contains("..")) {
                        val entryBytes = readBoundedBytes(zis, MAX_ENTRY_BYTES)
                        totalBytesRead += entryBytes.size
                        if (totalBytesRead > MAX_TOTAL_ZIP_BYTES) {
                            return@withContext Result.failure(
                                IllegalArgumentException("DOCX archive exceeds safe extraction limit.")
                            )
                        }
                        if (name.startsWith("word/media/", ignoreCase = true)) {
                            mediaEntries[name] = entryBytes
                        } else if (
                            name.startsWith("word/_rels/header", ignoreCase = true) &&
                            name.endsWith(".rels", ignoreCase = true)
                        ) {
                            val relXml = entryBytes.toString(Charsets.UTF_8)
                            TARGET_ATTR_REGEX.findAll(relXml).forEach { match ->
                                val rawTarget = match.groupValues[1].trim()
                                val normalized = if (rawTarget.startsWith("media/", ignoreCase = true)) {
                                    "word/$rawTarget"
                                } else if (rawTarget.startsWith("/word/", ignoreCase = true)) {
                                    rawTarget.removePrefix("/")
                                } else {
                                    rawTarget
                                }
                                if (normalized.startsWith("word/media/", ignoreCase = true)) {
                                    relTargetsInOrder.add(normalized)
                                }
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            if (mediaEntries.isEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException("No header images found inside the selected DOCX template.")
                )
            }

            val orderedCandidates = buildList<Pair<String, ByteArray>> {
                relTargetsInOrder.forEach { relName ->
                    val exact = mediaEntries.entries.firstOrNull { it.key.equals(relName, ignoreCase = true) }
                    if (exact != null && none { existing -> existing.first == exact.key }) {
                        add(exact.key to exact.value)
                    }
                }
                mediaEntries.entries
                    .sortedBy { numericEntrySortKey(it.key) }
                    .forEach { (key, bytes) ->
                        if (none { existing -> existing.first == key }) add(key to bytes)
                    }
            }

            val decodedLogos = orderedCandidates.mapNotNull { (_, bytes) ->
                decodeAndScaleLogo(bytes)
            }

            if (decodedLogos.isEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException("Template images are not in a supported PNG/JPEG format.")
                )
            }

            val dir = brandingDir.apply { mkdirs() }
            if (!dir.exists()) {
                return@withContext Result.failure(IllegalStateException("Unable to create branding directory."))
            }

            // First image -> Left (Masaken), second image -> Right (Waseef)
            val savedCount = writeLogosToDisk(decodedLogos)
            decodedLogos.forEach { it.recycle() }
            Result.success(savedCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(e.localizedMessage ?: "Failed to extract logos from DOCX template."))
        }
    }

    private fun writeLogosToDisk(bitmaps: List<Bitmap>): Int {
        var count = 0
        bitmaps.getOrNull(0)?.let { left ->
            FileOutputStream(masakenLogoFile).use { fos ->
                left.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
            count++
        }
        bitmaps.getOrNull(1)?.let { right ->
            FileOutputStream(waseefLogoFile).use { fos ->
                right.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
            count++
        }
        return count
    }

    private fun decodeAndScaleLogo(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = LocalFolderArchiveManager.calculateInSampleSize(
                bounds.outWidth,
                bounds.outHeight,
                MAX_LOGO_DIM_PX
            )
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        if (decoded.width <= MAX_LOGO_DIM_PX && decoded.height <= MAX_LOGO_DIM_PX) {
            return decoded
        }
        val ratio = MAX_LOGO_DIM_PX.toFloat() / maxOf(decoded.width, decoded.height).toFloat()
        val scaled = Bitmap.createScaledBitmap(
            decoded,
            (decoded.width * ratio).toInt().coerceAtLeast(1),
            (decoded.height * ratio).toInt().coerceAtLeast(1),
            true
        )
        if (scaled !== decoded) decoded.recycle()
        return scaled
    }

    private fun readBoundedBytes(zis: ZipInputStream, maxBytes: Int): ByteArray {
        val baos = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val read = zis.read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                throw IllegalArgumentException("ZIP entry exceeds maximum allowed size.")
            }
            baos.write(buf, 0, read)
        }
        return baos.toByteArray()
    }

    private fun numericEntrySortKey(entryName: String): String {
        val digits = Regex("""(\d+)""").find(entryName.substringAfterLast('/'))?.groupValues?.getOrNull(1)?.toIntOrNull()
        return if (digits != null) {
            String.format(Locale.US, "%05d_%s", digits, entryName.lowercase(Locale.US))
        } else {
            "99999_${entryName.lowercase(Locale.US)}"
        }
    }

    companion object {
        private const val BRANDING_DIR_NAME = "kahramaa_branding"
        private const val MASAKEN_LOGO_FILE = "masaken_logo.png"
        private const val WASEEF_LOGO_FILE = "waseef_logo.png"
        private const val MAX_ENTRY_BYTES = 4 * 1024 * 1024
        private const val MAX_TOTAL_ZIP_BYTES = 16 * 1024 * 1024
        private const val MAX_LOGO_DIM_PX = 600
        private val TARGET_ATTR_REGEX = Regex("""Target\s*=\s*"([^"]+)"""")
    }
}
