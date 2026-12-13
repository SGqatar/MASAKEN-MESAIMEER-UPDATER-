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

private const val TAG = "InspectionAiService"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val INSP_TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
private val INSP_NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
private val INSP_TRANSIENT_PHRASES = listOf(
    "unavailable", "overloaded", "high demand", "resource exhausted",
    "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
)

data class InspectionPhotoDraft(
    val id: String,
    val photoPath: String,
    val area: String = "",
    val finding: String = "",
    val severity: String = "", // "Pass" | "Minor" | "Urgent" | "" (needs review)
    val actionRequired: String = "",
    val needsReview: Boolean = false
)

class InspectionAiService(private val context: Context) {

    companion object {
        fun normalizeAiSeverity(raw: String): String {
            val clean = raw.trim()
            return when {
                clean.equals("Urgent", true) -> "Urgent"
                clean.equals("Minor", true) -> "Minor"
                clean.equals("Pass", true) -> "Pass"
                else -> ""
            }
        }
    }

    private val inspectionSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "area" to Schema.string(description = "Building area or zone shown e.g. Lobby, Electrical Room, Roof, Basement, Staircase, Corridor, Facade, Pump Room"),
                "finding" to Schema.string(description = "Concise factual facility inspection observation of condition or defect"),
                "severity" to Schema.enumeration(
                    values = listOf("Pass", "Minor", "Urgent"),
                    description = "Severity classification"
                ),
                "actionRequired" to Schema.string(description = "Recommended corrective or preventive maintenance action, or empty if none needed")
            )
        )
    }

    private fun inspectionConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = inspectionSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = inspectionConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = inspectionConfig(ThinkingLevel.MINIMAL)
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase(Locale.US)
            if ("app check" in msg || INSP_NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)) return false
            return INSP_TRANSIENT_HTTP_REGEX.containsMatchIn(msg) ||
                INSP_TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runWithFallback(block: suspend (GenerativeModel) -> T): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary inspection model timed out after ${PRIMARY_TIMEOUT_MS}ms; failing over", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary inspection model transient error; failing over", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    private fun isOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    suspend fun analyzePhotosBatch(
        buildingName: String,
        drafts: List<InspectionPhotoDraft>,
        operatorHint: String = ""
    ): Result<List<InspectionPhotoDraft>> = withContext(Dispatchers.IO) {
        if (!isOnline()) {
            return@withContext Result.failure(
                IllegalStateException("Device is offline. You can edit area, finding, and severity manually or connect to run AI organization.")
            )
        }
        try {
            val analyzed = drafts.mapIndexed { idx, draft ->
                val file = File(draft.photoPath)
                if (!LocalFolderArchiveManager.isWithinAppStorage(context, file) || !file.exists() || !file.isFile) {
                    draft.copy(needsReview = true)
                } else {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.absolutePath, bounds)
                    val opts = BitmapFactory.Options().apply {
                        inSampleSize = LocalFolderArchiveManager.calculateInSampleSize(bounds.outWidth, bounds.outHeight, 1024)
                    }
                    val bitmap = BitmapFactory.decodeFile(file.absolutePath, opts)
                    if (bitmap == null) {
                        draft.copy(needsReview = true)
                    } else {
                        val scaled = scaleDownIfNeeded(bitmap, 1024)
                        try {
                            val prompt = buildString {
                                appendLine("Analyze photo #${idx + 1} for a building inspection report at Masaken Mesaimeer, Building: ${buildingName.ifBlank { "Unspecified Building" }}.")
                                appendLine("Identify the specific building area/zone, concise inspection finding, severity (Pass, Minor, Urgent), and action required. Leave empty if unclear.")
                                if (draft.area.isNotBlank()) {
                                    appendLine("Current area label: ${draft.area}")
                                }
                                if (operatorHint.isNotBlank()) {
                                    appendLine("Inspector context: $operatorHint")
                                }
                            }
                            val text = runWithFallback { model ->
                                val sb = StringBuilder()
                                model.generateContentStream(
                                    content {
                                        image(scaled)
                                        text(prompt)
                                    }
                                ).collect { chunk ->
                                    val delta = chunk.text
                                    if (!delta.isNullOrEmpty()) sb.append(delta)
                                }
                                sb.toString()
                            }
                            if (text.isBlank()) throw IllegalStateException("AI returned an empty inspection response.")
                            val json = JSONObject(text)
                            val severity = normalizeAiSeverity(json.optString("severity", draft.severity))
                            val extractedArea = json.optString("area", draft.area).trim()
                            val extractedFinding = json.optString("finding", draft.finding).trim()
                            val extractedAction = json.optString("actionRequired", draft.actionRequired).trim()
                            draft.copy(
                                area = extractedArea,
                                finding = extractedFinding,
                                severity = severity.ifBlank { draft.severity },
                                actionRequired = extractedAction,
                                needsReview = extractedArea.isBlank() || extractedFinding.isBlank() || severity.isBlank()
                            )
                        } finally {
                            if (scaled !== bitmap) bitmap.recycle()
                            scaled.recycle()
                        }
                    }
                }
            }
            Result.success(analyzed)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Inspection AI timed out", e)
            Result.failure(IllegalStateException("AI inspection timed out. Please retry or edit rows manually."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Inspection AI analysis failed", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Failed to organize inspection photos with AI."))
        }
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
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
}
