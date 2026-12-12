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

private const val TAG = "InspectionAiService"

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

    @Volatile
    private var cachedModelPair: Pair<String, GenerativeModel>? = null

    private fun currentModel(): GenerativeModel {
        val modelName = AiModelConfig.currentModelName()
        val existing = cachedModelPair
        if (existing != null && existing.first == modelName) return existing.second
        val created = Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = inspectionSchema
            }
        )
        cachedModelPair = modelName to created
        return created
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
                            val activeModel = currentModel()
                            val response = withTimeout(60_000L) {
                                activeModel.generateContent(
                                    content {
                                        image(scaled)
                                        text(prompt)
                                    }
                                )
                            }
                            val text = response.text ?: throw IllegalStateException("AI returned an empty inspection response.")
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
            Result.failure(IllegalStateException("AI inspection timed out after 60 seconds. Please retry or edit rows manually."))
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
