package com.example.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.util.Log
import com.example.data.OpsDateTime
import com.example.data.sync.LocalFolderArchiveManager
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.roundToInt

private const val TAG = "BookingParserService"

data class ParsedBookingDraft(
    val sport: String = "",
    val date: String = "",
    val time: String = "",
    val name: String = "",
    val unitDetails: String = "",
    val discount: String = "",
    val referenceNo: String = "",
    val durationPlayed: Double = 0.0,
    val remarks: String = "",
    val attachmentPath: String? = null,
    val needsReview: Boolean = true
)

class BookingParserService(private val context: Context) {

    private val bookingSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "sport" to Schema.enumeration(
                    values = listOf("FOOTBALL", "PADEL"),
                    description = "Sport type: FOOTBALL or PADEL"
                ),
                "date" to Schema.string(description = "Booking date in dd/MM/yyyy format, e.g. ${OpsDateTime.todayDisplay()}"),
                "time" to Schema.string(description = "Time slot, e.g. 18:00 - 19:30"),
                "name" to Schema.string(description = "Resident or player full name"),
                "unitDetails" to Schema.string(description = "Masaken Mesaimeer unit code such as M-A04-16 or flat details"),
                "discount" to Schema.string(description = "Discount label, usually FREE"),
                "referenceNo" to Schema.string(description = "Booking reference or T-code"),
                "durationPlayed" to Schema.double(description = "Duration played in hours, e.g. 1.0 or 1.5"),
                "remarks" to Schema.string(description = "Any operational remarks from the booking")
            ),
            optionalProperties = listOf("discount", "referenceNo", "remarks")
        )
    }

    @Volatile
    private var cachedVisionModel: Pair<String, GenerativeModel>? = null

    private fun currentVisionModel(): GenerativeModel {
        val modelName = AiModelConfig.currentModelName()
        val existing = cachedVisionModel
        if (existing != null && existing.first == modelName) return existing.second
        val created = Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = bookingSchema
            }
        )
        cachedVisionModel = modelName to created
        return created
    }

    fun isOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    suspend fun savePickedPhotoLocally(uri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            val dir = File(context.filesDir, "attachments").apply { mkdirs() }
            val outFile = File(dir, "booking_${System.currentTimeMillis()}.jpg")
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, bounds)
            } ?: return@withContext null
            val opts = BitmapFactory.Options().apply {
                inSampleSize = LocalFolderArchiveManager.calculateInSampleSize(bounds.outWidth, bounds.outHeight, 1600)
            }
            context.contentResolver.openInputStream(uri)?.use { input ->
                val rawBitmap = BitmapFactory.decodeStream(input, null, opts) ?: return@withContext null
                val scaled = scaleDownIfNeeded(rawBitmap, 1600)
                FileOutputStream(outFile).use { fos ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, 86, fos)
                }
                if (scaled !== rawBitmap) rawBitmap.recycle()
                scaled.recycle()
            } ?: return@withContext null
            outFile.absolutePath
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed saving picked booking photo", e)
            null
        }
    }

    fun parseTextOffline(rawText: String, attachmentPath: String? = null): ParsedBookingDraft =
        Companion.parseTextOffline(rawText, attachmentPath)

    companion object {
        fun parseTextOffline(rawText: String, attachmentPath: String? = null): ParsedBookingDraft {
            val text = rawText.trim()
            val lower = text.lowercase(Locale.ROOT)

            val sport = when {
                lower.contains("football") || lower.contains("soccer") || lower.contains("pitch") || Regex("""\bfb\b""").containsMatchIn(lower) -> "FOOTBALL"
                lower.contains("padel") || lower.contains("paddle") -> "PADEL"
                else -> ""
            }

            val unitRegex = Regex("""\b(?:[Mm]{1,2}-)?[A-Za-z]\d{2}-\d{2}\b""")
            val unitMatch = unitRegex.find(text)?.value?.uppercase(Locale.ROOT) ?: ""

            val dateRegex = Regex("""\b(\d{4}-\d{2}-\d{2}|\d{1,2}[/-]\d{1,2}[/-]\d{2,4})\b""")
            val rawDate = dateRegex.find(text)?.value.orEmpty()
            val dateRes = if (rawDate.isNotBlank()) OpsDateTime.parseFormDateToIso(rawDate) else null
            val parsedDate = when {
                dateRes == null -> ""
                dateRes.isIso -> OpsDateTime.formatForDisplay(dateRes.value)
                else -> dateRes.value
            }

            val timeRangeRegex = Regex("""\b(\d{1,2}:\d{2}\s*(?:am|pm)?\s*[-–to]+\s*\d{1,2}:\d{2}\s*(?:am|pm)?)\b""", RegexOption.IGNORE_CASE)
            val singleTimeRegex = Regex("""\b(\d{1,2}:\d{2})\b""")
            val timeRange = timeRangeRegex.find(text)?.value?.trim()
                ?: singleTimeRegex.find(text)?.value?.trim()
                ?: ""

            val refRegex = Regex("""\b(T-[A-Z0-9-]+|REF[-:\s]*[A-Z0-9-]+)\b""", RegexOption.IGNORE_CASE)
            val refNo = refRegex.find(text)?.value?.uppercase(Locale.ROOT)?.replace("REF:", "")?.trim() ?: ""

            val durationFromHours = Regex("""(\d+(?:\.\d+)?)\s*(?:hrs?|hours?)\b""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
            val durationFromMins = Regex("""(\d+)\s*(?:mins?|minutes?)\b""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.div(60.0)
            val rawDuration = durationFromHours ?: durationFromMins
            val duration = rawDuration?.let { ((it * 2.0).roundToInt() / 2.0).coerceIn(0.5, 24.0) } ?: 0.0

            val discount = when {
                lower.contains("paid") && !lower.contains("free") -> "PAID"
                lower.contains("free") -> "FREE"
                else -> ""
            }

            val nameLine = Regex("""(?:name|player|booked by|resident)\s*[:\-]\s*([^\n,]+)""", RegexOption.IGNORE_CASE)
                .find(text)?.groupValues?.getOrNull(1)?.trim()
                ?: text.lines().firstOrNull { line ->
                    val l = line.trim()
                    l.isNotBlank() &&
                        !l.contains("padel", true) &&
                        !l.contains("football", true) &&
                        !dateRegex.containsMatchIn(l) &&
                        !timeRangeRegex.containsMatchIn(l) &&
                        !unitRegex.containsMatchIn(l)
                }?.trim() ?: ""

            val remarks = text.replace("\n", " ").trim()
            val needsReview = sport.isBlank() ||
                parsedDate.isBlank() ||
                (dateRes?.needsReview == true) ||
                timeRange.isBlank() ||
                nameLine.isBlank() ||
                unitMatch.isBlank() ||
                discount.isBlank() ||
                duration <= 0.0

            return ParsedBookingDraft(
                sport = sport,
                date = parsedDate,
                time = timeRange,
                name = nameLine,
                unitDetails = unitMatch,
                discount = discount,
                referenceNo = refNo,
                durationPlayed = duration,
                remarks = remarks,
                attachmentPath = attachmentPath,
                needsReview = needsReview
            )
        }
    }

    suspend fun extractFromPhotoWithGemini(
        imagePath: String,
        optionalHint: String
    ): Result<ParsedBookingDraft> = withContext(Dispatchers.IO) {
        if (!isOnline()) {
            return@withContext Result.failure(
                IllegalStateException("Device is offline. Connect to the internet for Gemini Vision, or use the offline text parser below.")
            )
        }

        val file = File(imagePath)
        if (!LocalFolderArchiveManager.isWithinAppStorage(context, file) || !file.exists() || !file.isFile) {
            return@withContext Result.failure(IllegalStateException("Attached photo file could not be read."))
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = LocalFolderArchiveManager.calculateInSampleSize(bounds.outWidth, bounds.outHeight, 1280)
        }
        val bitmap = BitmapFactory.decodeFile(file.absolutePath, opts)
            ?: return@withContext Result.failure(IllegalStateException("Could not decode attached image."))

        val scaledBitmap = scaleDownIfNeeded(bitmap, 1280)
        try {
            val prompt = buildString {
                appendLine("Extract Masaken Mesaimeer court booking details from this booking screenshot or log photo.")
                appendLine("Rules:")
                appendLine("- Only extract values clearly visible in the image. NEVER guess or invent missing fields.")
                appendLine("- sport must be FOOTBALL or PADEL if visible, otherwise empty string.")
                appendLine("- date must use dd/MM/yyyy; leave empty string if not clearly visible.")
                appendLine("- Leave unitDetails, time, name, discount, referenceNo, or remarks empty if not visible; set durationPlayed to 0 if not visible.")
                if (optionalHint.isNotBlank()) {
                    appendLine("Additional desk note: $optionalHint")
                }
            }

            val activeVisionModel = currentVisionModel()
            val response = withTimeout(60_000L) {
                activeVisionModel.generateContent(
                    content {
                        image(scaledBitmap)
                        text(prompt)
                    }
                )
            }
            val jsonText = response.text ?: throw IllegalStateException("Gemini returned an empty response.")
            val json = JSONObject(jsonText)
            val sport = json.optString("sport", "").trim().uppercase(Locale.ROOT).let {
                if (it == "FOOTBALL" || it == "PADEL") it else ""
            }
            val rawDate = json.optString("date", "").trim()
            val dateRes = OpsDateTime.parseFormDateToIso(rawDate)
            val displayDate = if (dateRes.isIso) OpsDateTime.formatForDisplay(dateRes.value) else rawDate
            val time = json.optString("time", "").trim()
            val name = json.optString("name", "").trim()
            val unitDetails = json.optString("unitDetails", "").trim()
            val discount = json.optString("discount", "").trim()
            val referenceNo = json.optString("referenceNo", "").trim()
            val duration = json.optDouble("durationPlayed", 0.0).let {
                if (it.isNaN() || it <= 0.0) 0.0 else it
            }
            val remarks = json.optString("remarks", "").trim()

            val draft = ParsedBookingDraft(
                sport = sport,
                date = displayDate,
                time = time,
                name = name,
                unitDetails = unitDetails,
                discount = discount,
                referenceNo = referenceNo,
                durationPlayed = duration,
                remarks = remarks,
                attachmentPath = imagePath,
                needsReview = true
            )
            Result.success(draft)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Gemini Vision extraction timed out", e)
            Result.failure(IllegalStateException("Gemini Vision timed out after 60 seconds. Please retry or edit fields manually."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Gemini Vision extraction failed", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Gemini Vision extraction failed."))
        } finally {
            if (scaledBitmap !== bitmap) bitmap.recycle()
            scaledBitmap.recycle()
        }
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= maxDim && h <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / maxOf(w, h).toFloat()
        return Bitmap.createScaledBitmap(bitmap, (w * ratio).toInt().coerceAtLeast(1), (h * ratio).toInt().coerceAtLeast(1), true)
    }
}
