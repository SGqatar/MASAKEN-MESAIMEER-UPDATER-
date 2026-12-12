package com.example.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.example.data.sync.LocalFolderArchiveManager
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.File
import java.util.Locale

data class KahramaaMeterAiResult(
    val electricMeterNo: String = "",
    val electricReadingKwh: String = "",
    val waterMeterNo: String = "",
    val waterReadingM3: String = "",
    val electricBarcodeReadable: Boolean = true,
    val waterBarcodeReadable: Boolean = true,
    val confidenceNote: String = ""
)

class KahramaaMeterAiService(private val context: Context) {

    private val meterSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "electricMeterNo" to Schema.string(
                    description = "Kahramaa Electric meter serial/sticker number (e.g. 1046462 or EL... if no short sticker number), empty if not pictured"
                ),
                "electricReadingKwh" to Schema.string(
                    description = "Electric meter LCD KWH reading preserving leading zeros and decimals exactly as displayed (e.g. 00086091), empty if unreadable"
                ),
                "waterMeterNo" to Schema.string(
                    description = "Kahramaa Water meter serial/tag number printed on meter sticker or plate (e.g. 967285), empty if not pictured"
                ),
                "waterReadingM3" to Schema.string(
                    description = "Water meter LCD/register m3 reading preserving leading zeros and decimal point (e.g. 00547.737), empty if unreadable"
                ),
                "electricBarcodeReadable" to Schema.boolean(
                    description = "True if the electric meter barcode/serial and LCD display are clearly legible"
                ),
                "waterBarcodeReadable" to Schema.boolean(
                    description = "True if the water meter tag/barcode and reading are clearly legible"
                ),
                "confidenceNote" to Schema.string(
                    description = "Brief note if either meter number or display is partially obscured or needs manual verification"
                )
            )
        )
    }

    private fun meterConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = meterSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    // Primary uses gemini-4-hydrogen with ThinkingLevel.LOW (MINIMAL throws HTTP 400 on 4-hydrogen).
    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = meterConfig(ThinkingLevel.LOW)
        )
    }

    // Automatic failover uses gemini-3.5-flash-lite with ThinkingLevel.MINIMAL.
    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = meterConfig(ThinkingLevel.MINIMAL)
        )
    }

    private fun isOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase(Locale.US)
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(block: suspend (GenerativeModel) -> T): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary Kahramaa AI timed out after ${PRIMARY_TIMEOUT_MS}ms; failing over", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary Kahramaa AI hit transient error; failing over", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    suspend fun extractMeterReadings(
        electricPhotoPath: String?,
        waterPhotoPath: String?,
        unitHint: String = ""
    ): Result<KahramaaMeterAiResult> = withContext(Dispatchers.IO) {
        val hasElectric = !electricPhotoPath.isNullOrBlank() && File(electricPhotoPath).exists()
        val hasWater = !waterPhotoPath.isNullOrBlank() && File(waterPhotoPath).exists()
        if (!hasElectric && !hasWater) {
            return@withContext Result.failure(
                IllegalArgumentException("Attach at least one Electric or Water meter photo before scanning.")
            )
        }
        if (!isOnline()) {
            return@withContext Result.failure(
                IllegalStateException("Device is offline. Connect to the internet to read meters with AI, or type numbers manually.")
            )
        }

        val electricBitmap = if (hasElectric) decodeScaledBitmap(electricPhotoPath!!) else null
        val waterBitmap = if (hasWater) decodeScaledBitmap(waterPhotoPath!!) else null
        if (electricBitmap == null && waterBitmap == null) {
            return@withContext Result.failure(
                IllegalStateException("Unable to decode the selected meter photos.")
            )
        }

        try {
            val prompt = content {
                text(
                    buildString {
                        appendLine("Extract Kahramaa utility meter serial numbers and meter readings for Masaken Mesaimeer unit ${unitHint.ifBlank { "Unspecified" }}.")
                        appendLine("Rules:")
                        appendLine("1. Preserve exact leading zeros and decimal points on readings (e.g. 00086091 for KWH, 00547.737 for water m3).")
                        appendLine("2. Prefer the prominent short Kahramaa/Honeywell meter number sticker/label (e.g. 1046462 or 967285) or handwritten/barcode meter number.")
                        appendLine("3. Return empty string if a meter was not provided or digits are completely unreadable.")
                    }
                )
                if (electricBitmap != null) {
                    text("IMAGE 1: ELECTRIC METER (KWH)")
                    image(electricBitmap)
                }
                if (waterBitmap != null) {
                    text("IMAGE 2: WATER METER (m3)")
                    image(waterBitmap)
                }
            }

            val rawJson = runWithFallback { model ->
                val sb = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        sb.append(delta)
                    }
                }
                sb.toString()
            }

            if (rawJson.isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException("AI returned an empty response while reading meter photos.")
                )
            }

            val json = JSONObject(rawJson)
            val parsed = KahramaaMeterAiResult(
                electricMeterNo = normalizeMeterSerial(json.optString("electricMeterNo", "")),
                electricReadingKwh = normalizeReadingValue(json.optString("electricReadingKwh", "")),
                waterMeterNo = normalizeMeterSerial(json.optString("waterMeterNo", "")),
                waterReadingM3 = normalizeReadingValue(json.optString("waterReadingM3", "")),
                electricBarcodeReadable = json.optBoolean("electricBarcodeReadable", true),
                waterBarcodeReadable = json.optBoolean("waterBarcodeReadable", true),
                confidenceNote = json.optString("confidenceNote", "").trim()
            )
            Result.success(parsed)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Kahramaa meter AI scan timed out", e)
            Result.failure(
                IllegalStateException("Meter scan timed out. Please retry or enter the readings manually.")
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Kahramaa meter AI scan failed", e)
            Result.failure(
                IllegalStateException(e.localizedMessage ?: "Failed to read meter photos with AI.")
            )
        } finally {
            electricBitmap?.recycle()
            waterBitmap?.recycle()
        }
    }

    private fun decodeScaledBitmap(path: String): Bitmap? {
        val file = File(path)
        if (!LocalFolderArchiveManager.isWithinAppStorage(context, file)) return null
        if (!file.exists() || !file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = LocalFolderArchiveManager.calculateInSampleSize(
                bounds.outWidth,
                bounds.outHeight,
                MAX_AI_DIM_PX
            )
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        if (decoded.width <= MAX_AI_DIM_PX && decoded.height <= MAX_AI_DIM_PX) {
            return decoded
        }
        val ratio = MAX_AI_DIM_PX.toFloat() / maxOf(decoded.width, decoded.height).toFloat()
        val scaled = Bitmap.createScaledBitmap(
            decoded,
            (decoded.width * ratio).toInt().coerceAtLeast(1),
            (decoded.height * ratio).toInt().coerceAtLeast(1),
            true
        )
        if (scaled !== decoded) decoded.recycle()
        return scaled
    }

    companion object {
        private const val TAG = "KahramaaMeterAiService"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L
        private const val MAX_AI_DIM_PX = 1280

        private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
        private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
        private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
            "unavailable",
            "overloaded",
            "high demand",
            "resource exhausted",
            "resource_exhausted",
            "quota",
            "rate limit",
            "too many requests",
            "deadline exceeded"
        )

        fun normalizeMeterSerial(raw: String): String =
            raw.trim().uppercase(Locale.US).replace(Regex("""\s+"""), "")

        fun normalizeReadingValue(raw: String): String =
            raw.trim()
                .uppercase(Locale.US)
                .replace("KWH", "")
                .replace("M3", "")
                .replace("M³", "")
                .trim()
    }
}
