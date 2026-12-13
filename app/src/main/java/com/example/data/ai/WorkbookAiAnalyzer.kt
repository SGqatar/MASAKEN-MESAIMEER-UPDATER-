package com.example.data.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.example.data.sync.AiSheetMapping
import com.example.data.sync.IngestTarget
import com.example.data.sync.SpareKeyInterpretationMode
import com.example.data.sync.WorkbookSheetPreview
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
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

private const val TAG = "WorkbookAiAnalyzer"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable", "overloaded", "high demand", "resource exhausted",
    "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
)

data class AppContextDigest(
    val totalKeys: Int = 0,
    val nextKeySi: Int = 1,
    val openUnreturnedUnits: List<String> = emptyList(),
    val moveInUnits: List<String> = emptyList(),
    val knownStaffNames: List<String> = emptyList(),
    val knownUnitsSample: List<String> = emptyList(),
    val totalKahramaa: Int = 0,
    val kahramaaMissingMeterUnits: List<String> = emptyList(),
    val totalSpareKeys: Int = 0,
    val totalVisitors: Int = 0,
    val latestVisitorDateIso: String = "",
    val totalMaintenance: Int = 0,
    val nextMaintenanceSn: Int = 1,
    val totalSports: Int = 0,
    val nextSportsSn: Int = 1,
    val totalWorkOrders: Int = 0,
    val nextWorkOrderSn: Int = 1
) {
    fun toPromptSummary(): String = buildString {
        appendLine("Existing App Database Digest (Masaken Mesaimeer):")
        appendLine("- Key Register: $totalKeys rows (next SI=$nextKeySi); open unreturned=${openUnreturnedUnits.take(8).joinToString(", ").ifBlank { "none" }}; move-in pending=${moveInUnits.take(8).joinToString(", ").ifBlank { "none" }}")
        appendLine("- Known Staff / Issuers: ${knownStaffNames.take(10).joinToString(", ").ifBlank { "none" }}")
        appendLine("- Unit Catalog Format Examples: ${knownUnitsSample.take(12).joinToString(", ").ifBlank { "M-A01-11, M-D20-11" }}")
        appendLine("- Kahramaa Master: $totalKahramaa units; missing meters on=${kahramaaMissingMeterUnits.take(10).joinToString(", ").ifBlank { "none" }}")
        appendLine("- Spare Keys Inventory: $totalSpareKeys units")
        appendLine("- Visitors: $totalVisitors days (latest=${latestVisitorDateIso.ifBlank { "none" }}) • Maintenance: $totalMaintenance rows (next SN=$nextMaintenanceSn) • Work Orders: $totalWorkOrders rows (next SN=$nextWorkOrderSn) • Sports: $totalSports rows (next SN=$nextSportsSn)")
    }
}

data class WorkbookAiAnalysisOutcome(
    val mappingsByPath: Map<String, AiSheetMapping> = emptyMap(),
    val insights: List<String> = emptyList(),
    val crossIntelligence: List<String> = emptyList(),
    val modelUsed: String = "",
    val statusNotice: String = ""
)

class WorkbookAiAnalyzer(private val context: Context) {

    private val workbookAnalysisSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "workbookSummary" to Schema.string(description = "One-sentence summary of what operational logs this Excel workbook contains"),
                "crossFileIntelligence" to Schema.array(
                    items = Schema.string(description = "Actionable correspondence insight comparing uploaded sheet(s) against the existing app database (e.g., units matched, missing meters filled, open keys affected, anomalies)"),
                    description = "Up to 4 concise, data-grounded operational insights comparing this workbook to the app database"
                ),
                "sheets" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "sheetPath" to Schema.string(description = "Exact sheetPath string supplied in the input"),
                            "category" to Schema.enumeration(
                                values = listOf("KEYS", "SPARE_KEYS", "KAHRAMAA", "VISITORS", "MAINTENANCE", "WORK_ORDERS", "SPORTS", "IGNORE"),
                                description = "Operational category this worksheet belongs to, or IGNORE for cover/summary/empty tabs"
                            ),
                            "headerRowIndex" to Schema.integer(description = "0-based row index inside sampleRows containing the primary column headers"),
                            "dataStartRowIndex" to Schema.integer(description = "0-based row index inside sampleRows where the first real data row begins (e.g. headerRowIndex + 2 if a sub-header row exists), or -1 if headerRowIndex + 1"),
                            "confidence" to Schema.enumeration(
                                values = listOf("HIGH", "MEDIUM", "LOW"),
                                description = "Confidence level of sheet classification"
                            ),
                            "reasoning" to Schema.string(description = "Short explanation of detected columns and key/count rules"),
                            "correspondenceNote" to Schema.string(description = "Brief note on how this sheet corresponds with existing app records or date ranges"),
                            "unitColumnIndex" to Schema.integer(description = "0-based column index for flat/unit/apartment code, or -1"),
                            "countColumnIndices" to Schema.array(
                                items = Schema.integer(description = "0-based column index for numeric/key counts"),
                                description = "0-based column index(es) holding spare key count or individual key-type columns to sum; empty array if none"
                            ),
                            "statusColumnIndex" to Schema.integer(description = "0-based column index for status or availability text (including Work Order status such as Closed/Open/Pending), or -1"),
                            "notesColumnIndex" to Schema.integer(description = "0-based column index for notes/remarks, or -1"),
                            "spareMode" to Schema.enumeration(
                                values = listOf("SINGLE_COUNT_COLUMN", "SUM_KEY_COLUMNS", "STATUS_TEXT_TO_COUNT", "AUTO_HEURISTIC"),
                                description = "How spare key counts are represented on SPARE_KEYS sheets"
                            ),
                            "dateColumnIndex" to Schema.integer(description = "0-based column index for primary Date / Date Out, or -1"),
                            "secondaryDateColumnIndex" to Schema.integer(description = "0-based column index for Date In / Return Date, or -1"),
                            "serialColumnIndex" to Schema.integer(description = "0-based column index for SI/SN serial number, or -1"),
                            "personColumnIndex" to Schema.integer(description = "0-based column index for resident/player/issued-to/account holder name, or -1"),
                            "detailsColumnIndex" to Schema.integer(description = "0-based column index for maintenance request/purpose/details, or -1"),
                            "workOrderColumnIndex" to Schema.integer(description = "0-based column index for work order number, or -1"),
                            "countPrimaryColumnIndex" to Schema.integer(description = "0-based column index for visitor count or sports duration, or -1"),
                            "countSecondaryColumnIndex" to Schema.integer(description = "0-based column index for apartment viewing count, or -1"),
                            "accountNumberColumnIndex" to Schema.integer(description = "0-based column index for Kahramaa / utility account / contract number, or -1"),
                            "electricityMeterColumnIndex" to Schema.integer(description = "0-based column index for Kahramaa electricity meter number, or -1"),
                            "waterMeterColumnIndex" to Schema.integer(description = "0-based column index for Kahramaa water meter number, or -1"),
                            "keyCardColumnIndex" to Schema.integer(description = "0-based column index for Key / Access Card type on KEYS sheet, or -1"),
                            "issuedByColumnIndex" to Schema.integer(description = "0-based column index for Issued By on KEYS sheet, or -1"),
                            "returnedByColumnIndex" to Schema.integer(description = "0-based column index for Returned By on KEYS sheet, or -1"),
                            "qidColumnIndex" to Schema.integer(description = "0-based column index for QID / ID number, or -1"),
                            "phoneColumnIndex" to Schema.integer(description = "0-based column index for phone/mobile number on MAINTENANCE sheet, or -1"),
                            "timeOutColumnIndex" to Schema.integer(description = "0-based column index for Time Out on KEYS sheet, or -1"),
                            "timeInColumnIndex" to Schema.integer(description = "0-based column index for Time In on KEYS sheet, or -1"),
                            "sportColumnIndex" to Schema.integer(description = "0-based column index for Sport/Court (Football/Padel) on SPORTS sheet, or -1"),
                            "referenceColumnIndex" to Schema.integer(description = "0-based column index for Reference No on SPORTS sheet, or -1"),
                            "discountColumnIndex" to Schema.integer(description = "0-based column index for Discount/Rate on SPORTS sheet, or -1"),
                            "categoryColumnIndex" to Schema.integer(description = "0-based column index for Work Order category/type on WORK_ORDERS sheet, or -1"),
                            "requestedViaColumnIndex" to Schema.integer(description = "0-based column index for Requested Via / Channel on WORK_ORDERS sheet, or -1"),
                            "pmRepColumnIndex" to Schema.integer(description = "0-based column index for PM Office Representative (e.g. Mr. Shajith / Mr. Rodel) on WORK_ORDERS sheet, or -1"),
                            "pmSignedColumnIndex" to Schema.integer(description = "0-based column index for PM Rep Signature / Approved status on WORK_ORDERS sheet, or -1"),
                            "tenantSignedColumnIndex" to Schema.integer(description = "0-based column index for Tenant Signature status on WORK_ORDERS sheet, or -1"),
                            "handedOverColumnIndex" to Schema.integer(description = "0-based column index for Handed Over to Mr. Sandeep status on WORK_ORDERS sheet, or -1")
                        ),
                        optionalProperties = listOf(
                            "dataStartRowIndex", "reasoning", "correspondenceNote",
                            "unitColumnIndex", "countColumnIndices", "statusColumnIndex",
                            "notesColumnIndex", "spareMode", "dateColumnIndex", "secondaryDateColumnIndex",
                            "serialColumnIndex", "personColumnIndex", "detailsColumnIndex",
                            "workOrderColumnIndex", "countPrimaryColumnIndex", "countSecondaryColumnIndex",
                            "accountNumberColumnIndex", "electricityMeterColumnIndex", "waterMeterColumnIndex",
                            "keyCardColumnIndex", "issuedByColumnIndex", "returnedByColumnIndex",
                            "qidColumnIndex", "phoneColumnIndex", "timeOutColumnIndex", "timeInColumnIndex",
                            "sportColumnIndex", "referenceColumnIndex", "discountColumnIndex",
                            "categoryColumnIndex", "requestedViaColumnIndex", "pmRepColumnIndex",
                            "pmSignedColumnIndex", "tenantSignedColumnIndex", "handedOverColumnIndex"
                        )
                    )
                )
            )
        )
    }

    private val systemPrompt by lazy {
        content {
            text(
                """
                You are an expert facility operations & property management data analyst for Masaken Mesaimeer (Doha, Qatar).
                Your job is to inspect Excel (.xlsx) worksheet previews alongside a live digest of the app's existing database, determine exact sheet categories, pinpoint exact 0-based column indices, and explain how the uploaded file corresponds to the existing app data.

                Operational Categories:
                1. KEYS: Key & Access Card Register (WSF-PMD-F-07) — chronological log of keys/cards issued out & returned (SI, Date Out, Time Out, Flat/Unit, Key/Card Type, Purpose, Issued By, Issued To, QID, Date In, Time In, Returned By, Remarks, Status).
                2. SPARE_KEYS: Office Spare Key Inventory — apartment/flat snapshot showing physical spare keys kept in the office or NIL/none at property takeover. Modes:
                   - SINGLE_COUNT_COLUMN: single numeric column ("Office Spare Keys", "Balance", "Qty", "Total Keys", "Keys Available").
                   - SUM_KEY_COLUMNS: multiple key-type columns ("Main Door", "Bedroom", "Mailbox", "Access Card", etc. with numbers, "Yes", or "NIL"). Put ALL those column indices in countColumnIndices.
                   - STATUS_TEXT_TO_COUNT: text availability/status column ("In Office", "Available", "NIL", "None", "With Tenant", "Occupied", "Move-In").
                3. KAHRAMAA: Kahramaa Electricity & Water Utility Register — list of apartments/flats with Kahramaa account/contract number, electricity meter number, water meter number, account holder/tenant name, utility status (Active/Connected/Disconnected), and notes.
                4. VISITORS: PM Visitors Log — daily dates with visitor count and apartment viewing count (skip SUM/TOTAL summary rows).
                5. MAINTENANCE: Maintenance Request Log — SN, Date, Resident Name, Phone, Work Order (WO) number, QID, Flat Details, Request/Complaint Details (without PM/Tenant/Sandeep sign-off workflow columns).
                6. WORK_ORDERS: Waseef Work Orders Register — Work Order (WO#) log covering requests like Key Duplication, Clubhouse Booking, Door Opening / Delivery, Unit Repair, or Compound / Waseef Works, tracking PM Representative Sign-off (Mr. Shajith / Mr. Rodel), Tenant Signature, Description, Handover to Mr. Sandeep, and Status (a Work Order marked Closed/Completed/Done means all steps are done). Set statusColumnIndex if a Status column exists.
                7. SPORTS: Padel & Football Court Bookings — SN, Sport (PADEL/FOOTBALL), Date, Time slot, Player Name, Unit Details, Discount, Reference No, Duration Played, Remarks.
                8. IGNORE: Empty tabs, cover pages, charts/pivot helpers, or non-log reference tabs.

                CRITICAL RULES:
                - Pay attention to merged header cells and grouped headers: if there is a sub-header row (e.g., row 3 = "READING", row 4 = "Move In | Move Out"), set headerRowIndex to the row with detailed column labels (row 4) OR set dataStartRowIndex to the first actual data row (row 5).
                - Use exact 0-based row and column indices from sampleRows (use -1 if absent). Never guess or swap unitColumnIndex with S/N or phone columns.
                - Use the Existing App Database Digest to note real correspondences (e.g., units matching Move-In pending keys, Kahramaa missing meters that this sheet populates, overlapping dates, or conflicting records) ONLY grounded in the data shown. Never fabricate statistics or units.
                """.trimIndent()
            )
        }
    }

    private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = workbookAnalysisSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = systemPrompt
        )

    private val primaryModel: GenerativeModel by lazy { createModel(PRIMARY_MODEL, ThinkingLevel.LOW) }
    private val fallbackModel: GenerativeModel by lazy { createModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL) }

    fun isOnline(): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return@runCatching false
        val network = cm.activeNetwork ?: return@runCatching false
        val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(false)

    suspend fun analyzeWorkbook(
        sourceName: String,
        previews: List<WorkbookSheetPreview>,
        targetHint: IngestTarget,
        appContext: AppContextDigest? = null
    ): Result<WorkbookAiAnalysisOutcome> = withContext(Dispatchers.IO) {
        val nonEmpty = previews.filter { it.sampleRows.isNotEmpty() }
        if (nonEmpty.isEmpty()) {
            return@withContext Result.success(WorkbookAiAnalysisOutcome())
        }
        if (!isOnline()) {
            return@withContext Result.failure(
                IllegalStateException("Device is offline; Gemini AI workbook analysis unavailable.")
            )
        }

        val prompt = buildWorkbookPrompt(sourceName, nonEmpty, targetHint, appContext)
        var usedModel = PRIMARY_MODEL
        val rawJson = try {
            withTimeout(PRIMARY_TIMEOUT_MS) {
                streamJson(primaryModel, prompt)
            }
        } catch (t: TimeoutCancellationException) {
            Log.w(TAG, "$PRIMARY_MODEL timed out; failing over to $FALLBACK_MODEL", t)
            currentCoroutineContext().ensureActive()
            usedModel = FALLBACK_MODEL
            runFallback(prompt)
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            if (isTransientFailure(e)) {
                Log.w(TAG, "$PRIMARY_MODEL transient failure; failing over to $FALLBACK_MODEL", e)
                currentCoroutineContext().ensureActive()
                usedModel = FALLBACK_MODEL
                runFallback(prompt)
            } else {
                Log.e(TAG, "Workbook AI analysis failed", e)
                return@withContext Result.failure(e)
            }
        }

        try {
            val outcome = parseOutcomeJson(rawJson, nonEmpty, usedModel)
            Result.success(outcome)
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            Log.e(TAG, "Failed parsing workbook AI JSON response", e)
            Result.failure(IllegalStateException("AI returned invalid schema JSON: ${e.localizedMessage}"))
        }
    }

    private suspend fun runFallback(prompt: String): String =
        withTimeout(FALLBACK_TIMEOUT_MS) {
            streamJson(fallbackModel, prompt)
        }

    private suspend fun streamJson(model: GenerativeModel, prompt: String): String {
        val sb = StringBuilder()
        model.generateContentStream(content { text(prompt) }).collect { chunk ->
            chunk.text?.let { sb.append(it) }
        }
        val text = sb.toString().trim()
        if (text.isEmpty()) {
            throw IllegalStateException("Gemini AI returned an empty response.")
        }
        return text
    }

    private fun isTransientFailure(t: Throwable): Boolean {
        if (t is QuotaExceededException || t is RequestTimeoutException || t is TimeoutCancellationException) {
            return true
        }
        val msg = t.message.orEmpty().lowercase(Locale.ROOT)
        if (NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)) return false
        if (t is ServerException) {
            return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) ||
                TRANSIENT_PHRASES.any { msg.contains(it) }
        }
        return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) || TRANSIENT_PHRASES.any { msg.contains(it) }
    }

    internal fun buildWorkbookPrompt(
        sourceName: String,
        previews: List<WorkbookSheetPreview>,
        targetHint: IngestTarget,
        appContext: AppContextDigest? = null
    ): String = buildString {
        appendLine("Analyze Excel workbook file: \"$sourceName\"")
        appendLine("Operator target hint: ${targetHint.name} (${targetHint.label})")
        if (appContext != null) {
            appendLine()
            append(appContext.toPromptSummary())
        }
        appendLine()
        appendLine("Sheets (${previews.size}):")
        previews.forEach { sheet ->
            appendLine("--- SHEET ---")
            appendLine("sheetPath: ${sheet.sheetPath}")
            appendLine("sheetName: ${sheet.sheetName.ifBlank { "(unnamed)" }}")
            appendLine("totalRows: ${sheet.totalRowCount}")
            if (sheet.mergedHints.isNotEmpty()) {
                appendLine("mergedCells: ${sheet.mergedHints.take(12).joinToString("; ")}")
            }
            sheet.sampleRows.forEachIndexed { rIdx, row ->
                val formattedCols = row.mapIndexedNotNull { cIdx, v ->
                    v.takeIf { it.isNotBlank() }?.let { "c$cIdx=${JSONObject.quote(it)}" }
                }
                if (formattedCols.isNotEmpty()) {
                    appendLine("  r$rIdx: ${formattedCols.joinToString(" | ")}")
                }
            }
            if (sheet.tailSampleRows.isNotEmpty()) {
                appendLine("  [tail rows near end of sheet]:")
                sheet.tailSampleRows.forEachIndexed { idx, row ->
                    val formattedCols = row.mapIndexedNotNull { cIdx, v ->
                        v.takeIf { it.isNotBlank() }?.let { "c$cIdx=${JSONObject.quote(it)}" }
                    }
                    if (formattedCols.isNotEmpty()) {
                        appendLine("    tail$idx: ${formattedCols.joinToString(" | ")}")
                    }
                }
            }
        }
    }

    internal fun parseOutcomeJson(
        rawJson: String,
        previews: List<WorkbookSheetPreview>,
        usedModel: String
    ): WorkbookAiAnalysisOutcome {
        val root = JSONObject(rawJson)
        val summary = root.optString("workbookSummary").trim()
        val crossArr = root.optJSONArray("crossFileIntelligence") ?: JSONArray()
        val crossIntelligence = buildList {
            for (i in 0 until crossArr.length()) {
                val item = crossArr.optString(i).trim()
                if (item.isNotBlank()) add(item)
            }
        }
        val sheetsArr = root.optJSONArray("sheets") ?: JSONArray()
        val sheetNameByPath = previews.associate { it.sheetPath to it.sheetName }
        val mappings = linkedMapOf<String, AiSheetMapping>()
        val insights = mutableListOf<String>()
        if (summary.isNotBlank()) {
            insights.add(summary)
        }

        for (i in 0 until sheetsArr.length()) {
            val o = sheetsArr.optJSONObject(i) ?: continue
            val path = o.optString("sheetPath").trim()
            if (path.isBlank()) continue
            val catStr = o.optString("category").trim().uppercase(Locale.ROOT)
            val target = when (catStr) {
                "KEYS" -> IngestTarget.KEYS
                "SPARE_KEYS" -> IngestTarget.SPARE_KEYS
                "KAHRAMAA" -> IngestTarget.KAHRAMAA
                "VISITORS" -> IngestTarget.VISITORS
                "MAINTENANCE" -> IngestTarget.MAINTENANCE
                "WORK_ORDERS" -> IngestTarget.WORK_ORDERS
                "SPORTS" -> IngestTarget.SPORTS
                else -> IngestTarget.AUTO
            }
            val spareMode = when (o.optString("spareMode").trim().uppercase(Locale.ROOT)) {
                "SINGLE_COUNT_COLUMN" -> SpareKeyInterpretationMode.SINGLE_COUNT_COLUMN
                "SUM_KEY_COLUMNS" -> SpareKeyInterpretationMode.SUM_KEY_COLUMNS
                "STATUS_TEXT_TO_COUNT" -> SpareKeyInterpretationMode.STATUS_TEXT_TO_COUNT
                else -> SpareKeyInterpretationMode.AUTO_HEURISTIC
            }
            val countColsArr = o.optJSONArray("countColumnIndices")
            val countCols = buildList {
                if (countColsArr != null) {
                    for (j in 0 until countColsArr.length()) {
                        val c = countColsArr.optInt(j, -1)
                        if (c >= 0) add(c)
                    }
                }
            }
            val reasoning = o.optString("reasoning").trim()
            val correspondenceNote = o.optString("correspondenceNote").trim()
            val confidence = o.optString("confidence").trim().ifBlank { "HIGH" }
            val sheetTitle = sheetNameByPath[path].orEmpty().ifBlank { path.substringAfterLast('/') }

            mappings[path] = AiSheetMapping(
                sheetPath = path,
                sheetName = sheetNameByPath[path].orEmpty(),
                detectedTarget = target,
                headerRowIndex = o.optInt("headerRowIndex", 0).coerceAtLeast(0),
                dataStartRowIndex = o.optInt("dataStartRowIndex", -1),
                confidence = confidence,
                reasoning = reasoning,
                correspondenceNote = correspondenceNote,
                unitColumnIndex = o.optInt("unitColumnIndex", -1),
                countColumnIndices = countCols,
                statusColumnIndex = o.optInt("statusColumnIndex", -1),
                notesColumnIndex = o.optInt("notesColumnIndex", -1),
                spareMode = spareMode,
                dateColumnIndex = o.optInt("dateColumnIndex", -1),
                secondaryDateColumnIndex = o.optInt("secondaryDateColumnIndex", -1),
                serialColumnIndex = o.optInt("serialColumnIndex", -1),
                personColumnIndex = o.optInt("personColumnIndex", -1),
                detailsColumnIndex = o.optInt("detailsColumnIndex", -1),
                workOrderColumnIndex = o.optInt("workOrderColumnIndex", -1),
                countPrimaryColumnIndex = o.optInt("countPrimaryColumnIndex", -1),
                countSecondaryColumnIndex = o.optInt("countSecondaryColumnIndex", -1),
                accountNumberColumnIndex = o.optInt("accountNumberColumnIndex", -1),
                electricityMeterColumnIndex = o.optInt("electricityMeterColumnIndex", -1),
                waterMeterColumnIndex = o.optInt("waterMeterColumnIndex", -1),
                keyCardColumnIndex = o.optInt("keyCardColumnIndex", -1),
                issuedByColumnIndex = o.optInt("issuedByColumnIndex", -1),
                returnedByColumnIndex = o.optInt("returnedByColumnIndex", -1),
                qidColumnIndex = o.optInt("qidColumnIndex", -1),
                phoneColumnIndex = o.optInt("phoneColumnIndex", -1),
                timeOutColumnIndex = o.optInt("timeOutColumnIndex", -1),
                timeInColumnIndex = o.optInt("timeInColumnIndex", -1),
                sportColumnIndex = o.optInt("sportColumnIndex", -1),
                referenceColumnIndex = o.optInt("referenceColumnIndex", -1),
                discountColumnIndex = o.optInt("discountColumnIndex", -1),
                categoryColumnIndex = o.optInt("categoryColumnIndex", -1),
                requestedViaColumnIndex = o.optInt("requestedViaColumnIndex", -1),
                pmRepColumnIndex = o.optInt("pmRepColumnIndex", -1),
                pmSignedColumnIndex = o.optInt("pmSignedColumnIndex", -1),
                tenantSignedColumnIndex = o.optInt("tenantSignedColumnIndex", -1),
                handedOverColumnIndex = o.optInt("handedOverColumnIndex", -1)
            )

            val catLabel = if (target == IngestTarget.AUTO) "Skipped" else target.label
            val modeLabel = if (target == IngestTarget.SPARE_KEYS && spareMode != SpareKeyInterpretationMode.AUTO_HEURISTIC) {
                " • ${spareMode.name.lowercase(Locale.ROOT).replace('_', ' ')}"
            } else ""
            val detail = correspondenceNote.ifBlank { reasoning.ifBlank { "Detected $catLabel ($confidence confidence)" } }
            insights.add("$sheetTitle -> $catLabel$modeLabel: $detail")
        }

        crossIntelligence.forEach { ci ->
            if (insights.none { it.equals(ci, ignoreCase = true) }) {
                insights.add(ci)
            }
        }

        val notice = "Analyzed ${mappings.size} sheet(s) with Gemini AI ($usedModel)"
        return WorkbookAiAnalysisOutcome(
            mappingsByPath = mappings,
            insights = insights,
            crossIntelligence = crossIntelligence,
            modelUsed = usedModel,
            statusNotice = notice
        )
    }
}
