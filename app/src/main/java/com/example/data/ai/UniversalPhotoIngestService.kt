package com.example.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.example.data.OpsDateTime
import com.example.data.db.KahramaaAccountEntity
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.KeyStatus
import com.example.data.db.MaintenanceRequestEntity
import com.example.data.db.SpareKeyInventoryEntity
import com.example.data.db.SpareKeyMovementType
import com.example.data.db.SportsBookingEntity
import com.example.data.db.VisitorDayEntity
import com.example.data.db.WorkOrderCategory
import com.example.data.db.WorkOrderEntity
import com.example.data.db.WorkOrderNumberNormalizer
import com.example.data.db.WorkOrderReps
import com.example.data.db.WorkOrderStatusHelper
import com.example.data.db.normalizeSpareUnitCode
import com.example.data.sync.ImportedWorkbookBundle
import com.example.data.sync.IngestTarget
import com.example.data.sync.LocalFolderArchiveManager
import com.example.data.sync.TestRecordFilter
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

private const val TAG = "PhotoIngestService"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val PHOTO_TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
private val PHOTO_NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
private val PHOTO_TRANSIENT_PHRASES = listOf(
    "unavailable", "overloaded", "high demand", "resource exhausted",
    "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
)

class UniversalPhotoIngestService(private val context: Context) {

    private val photoCategorySchema by lazy {
        Schema.obj(
            properties = mapOf(
                "category" to Schema.enumeration(
                    values = listOf("KEYS", "SPARE_KEYS", "KAHRAMAA", "VISITORS", "MAINTENANCE", "WORK_ORDERS", "SPORTS"),
                    description = "Operational log category matching this image"
                ),
                "confidence" to Schema.enumeration(
                    values = listOf("HIGH", "MEDIUM", "LOW"),
                    description = "Classification confidence"
                ),
                "reason" to Schema.string(description = "Brief visual cue explaining the category choice")
            ),
            optionalProperties = listOf("reason")
        )
    }

    private val keySchema by lazy {
        Schema.obj(
            properties = mapOf(
                "rows" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "si" to Schema.integer(description = "Serial SI number if visible, or 0 if not shown"),
                            "dateOut" to Schema.string(description = "Date out in dd/MM/yyyy"),
                            "timeOut" to Schema.string(description = "Time out in HH:mm"),
                            "flatUnitLocation" to Schema.string(description = "Flat or unit code if visible, else empty"),
                            "keyCardType" to Schema.string(description = "Key or access card type if visible (e.g. ORIGINAL, DUPLICATE), else empty"),
                            "purpose" to Schema.string(description = "Purpose of key issuance if visible, else empty"),
                            "issuedBy" to Schema.string(description = "Staff member who issued the key if shown, else empty"),
                            "issuedTo" to Schema.string(description = "Person or vendor issued to"),
                            "qidOrNote" to Schema.string(description = "QID number or note"),
                            "dateIn" to Schema.string(description = "Return date if returned, else empty"),
                            "timeIn" to Schema.string(description = "Return time if returned, else empty"),
                            "returnedBy" to Schema.string(description = "Returned by name if returned, else empty"),
                            "remarks" to Schema.string(description = "Remarks"),
                            "status" to Schema.string(description = "Exact key status if shown (e.g. Key returned, Key issued, Move-In Keys Given to Client, Key not yet returned), else empty")
                        ),
                        optionalProperties = listOf("dateOut", "timeOut", "keyCardType", "purpose", "issuedBy", "dateIn", "timeIn", "returnedBy", "remarks", "qidOrNote", "status")
                    )
                )
            )
        )
    }

    private val spareKeysSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "rows" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "unitCode" to Schema.string(description = "Flat or unit code (e.g. M-A04-16)"),
                            "officeKeyCount" to Schema.integer(description = "Number of spare keys currently held in office (0 for NIL/With Tenant)"),
                            "notes" to Schema.string(description = "Optional remarks or key breakdown")
                        ),
                        optionalProperties = listOf("notes")
                    )
                )
            )
        )
    }

    private val visitorSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "rows" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "displayDate" to Schema.string(description = "Date formatted as dd/MM/yyyy if visible, else empty"),
                            "visitorCount" to Schema.integer(description = "Number of PM visitors"),
                            "viewingCount" to Schema.integer(description = "Number of apartment viewings"),
                            "flatDetails" to Schema.string(description = "Comma-separated unit codes viewed if visible, else empty"),
                            "notes" to Schema.string(description = "Notes")
                        ),
                        optionalProperties = listOf("displayDate", "flatDetails", "notes")
                    )
                )
            )
        )
    }

    private val maintenanceSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "rows" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "date" to Schema.string(description = "Date dd/MM/yyyy if visible, else empty"),
                            "names" to Schema.string(description = "Resident or requester name"),
                            "phoneNumber" to Schema.string(description = "Phone number"),
                            "workOrderNumber" to Schema.string(description = "Work order number"),
                            "qidNumber" to Schema.string(description = "QID number"),
                            "flatDetails" to Schema.string(description = "Flat code if visible"),
                            "requestDetails" to Schema.string(description = "Maintenance request description")
                        ),
                        optionalProperties = listOf("date", "phoneNumber", "workOrderNumber", "qidNumber", "flatDetails")
                    )
                )
            )
        )
    }

    private val sportsSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "rows" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "sport" to Schema.string(description = "FOOTBALL or PADEL if clearly visible, else empty"),
                            "date" to Schema.string(description = "Date dd/MM/yyyy if visible, else empty"),
                            "time" to Schema.string(description = "Time range if visible, else empty"),
                            "name" to Schema.string(description = "Player or resident name"),
                            "unitDetails" to Schema.string(description = "Unit code if visible, else empty"),
                            "discount" to Schema.string(description = "Discount label if visible, else empty"),
                            "referenceNo" to Schema.string(description = "Reference or T-code if visible, else empty"),
                            "durationPlayed" to Schema.double(description = "Hours played if visible, else 0"),
                            "remarks" to Schema.string(description = "Remarks")
                        ),
                        optionalProperties = listOf("sport", "date", "time", "unitDetails", "discount", "referenceNo", "durationPlayed", "remarks")
                    )
                )
            )
        )
    }

    private val kahramaaSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "rows" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "unitCode" to Schema.string(description = "Apartment or flat unit code (e.g. M-A04-16), or empty if not shown on a close-up meter photo"),
                            "kahramaaNumber" to Schema.string(description = "Kahramaa account or contract number if visible"),
                            "electricityMeterNumber" to Schema.string(description = "Electricity meter number if visible"),
                            "electricReadingKwh" to Schema.string(description = "Electric meter LCD KWH reading preserving leading zeros if visible"),
                            "waterMeterNumber" to Schema.string(description = "Water meter number if visible"),
                            "waterReadingM3" to Schema.string(description = "Water meter m3 reading preserving leading zeros and decimals if visible"),
                            "accountHolderName" to Schema.string(description = "Account holder or tenant name if visible"),
                            "status" to Schema.string(description = "Utility status (e.g. Active, Connected, Disconnected)"),
                            "notes" to Schema.string(description = "Notes or remarks")
                        ),
                        optionalProperties = listOf(
                            "unitCode",
                            "kahramaaNumber",
                            "electricityMeterNumber",
                            "electricReadingKwh",
                            "waterMeterNumber",
                            "waterReadingM3",
                            "accountHolderName",
                            "status",
                            "notes"
                        )
                    )
                )
            )
        )
    }

    private val workOrderSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "rows" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "workOrderNumber" to Schema.string(description = "Work Order number (e.g. WO-1045)"),
                            "requestDate" to Schema.string(description = "Date dd/MM/yyyy if visible, else empty"),
                            "category" to Schema.string(description = "Category: Key Duplication, Clubhouse Booking, Door Opening / Delivery, Unit Repair / Maintenance, Compound / Waseef Works, or Other"),
                            "flatUnitLocation" to Schema.string(description = "Flat or unit code if visible"),
                            "tenantName" to Schema.string(description = "Tenant or resident name"),
                            "phoneNumber" to Schema.string(description = "Phone number if visible"),
                            "qidNumber" to Schema.string(description = "QID number if visible"),
                            "description" to Schema.string(description = "Work order description"),
                            "pmRepName" to Schema.string(description = "PM Representative name (e.g. MR. SHAJITH or MR. RODEL)"),
                            "pmSigned" to Schema.boolean(description = "True if PM representative signature/approval is present or status is Closed"),
                            "tenantSigned" to Schema.boolean(description = "True if tenant signature is present or status is Closed"),
                            "handedOver" to Schema.boolean(description = "True if handed over to Mr. Sandeep or status is Closed"),
                            "status" to Schema.string(description = "Work order status if visible (e.g. Closed, Completed, Open, Pending)"),
                            "remarks" to Schema.string(description = "Remarks or notes")
                        ),
                        optionalProperties = listOf("requestDate", "category", "flatUnitLocation", "phoneNumber", "qidNumber", "pmRepName", "pmSigned", "tenantSigned", "handedOver", "status", "remarks")
                    )
                )
            )
        )
    }

    private fun schemaFor(target: IngestTarget): Schema = when (target) {
        IngestTarget.KEYS -> keySchema
        IngestTarget.SPARE_KEYS -> spareKeysSchema
        IngestTarget.KAHRAMAA -> kahramaaSchema
        IngestTarget.VISITORS -> visitorSchema
        IngestTarget.MAINTENANCE -> maintenanceSchema
        IngestTarget.WORK_ORDERS -> workOrderSchema
        IngestTarget.SPORTS -> sportsSchema
        IngestTarget.AUTO -> photoCategorySchema
    }

    private fun buildModel(modelName: String, level: ThinkingLevel, schema: Schema): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase(Locale.ROOT)
            if ("app check" in msg || PHOTO_NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)) return false
            return PHOTO_TRANSIENT_HTTP_REGEX.containsMatchIn(msg) ||
                PHOTO_TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun runStreamingJsonWithFailover(
        schema: Schema,
        scaled: Bitmap,
        promptText: String
    ): Pair<String, String> {
        val primary = buildModel(PRIMARY_MODEL, ThinkingLevel.LOW, schema)
        val fallback = buildModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, schema)

        suspend fun streamOnce(model: GenerativeModel): String {
            val sb = StringBuilder()
            model.generateContentStream(
                content {
                    image(scaled)
                    text(promptText)
                }
            ).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) sb.append(delta)
            }
            return sb.toString()
        }

        try {
            val text = withTimeout(PRIMARY_TIMEOUT_MS) { streamOnce(primary) }
            if (text.isNotBlank()) return text to PRIMARY_MODEL
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary photo model timed out; failing over to $FALLBACK_MODEL", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            Log.w(TAG, "Primary photo model transient error; failing over to $FALLBACK_MODEL", e)
        }
        val fallbackText = withTimeout(FALLBACK_TIMEOUT_MS) { streamOnce(fallback) }
        return fallbackText to FALLBACK_MODEL
    }

    private fun isOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    suspend fun extractRowsFromPhoto(
        imagePath: String,
        target: IngestTarget,
        nextKeySi: Int,
        nextMaintenanceSn: Int,
        nextSportsSn: Int,
        hint: String,
        signedInOperator: String = "",
        nextWorkOrderSn: Int = 1
    ): Result<ImportedWorkbookBundle> = withContext(Dispatchers.IO) {
        if (!isOnline()) {
            return@withContext Result.failure(
                IllegalStateException("Device is offline. Connect to the internet to parse photos with Gemini Vision, or use the offline note draft.")
            )
        }
        val file = File(imagePath)
        if (!file.exists()) {
            return@withContext Result.failure(IllegalStateException("Selected image file was not found."))
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = LocalFolderArchiveManager.calculateInSampleSize(bounds.outWidth, bounds.outHeight, 1280)
        }
        val bitmap = BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
            ?: return@withContext Result.failure(IllegalStateException("Could not decode attached photo."))

        val scaled = scaleDownIfNeeded(bitmap, 1280)
        try {
            var resolvedTarget = target
            var classificationReason = ""
            if (resolvedTarget == IngestTarget.AUTO) {
                val (clsJson, _) = runStreamingJsonWithFailover(
                    schema = photoCategorySchema,
                    scaled = scaled,
                    promptText = buildString {
                        appendLine("Classify this Masaken Mesaimeer (Doha, Qatar) operations photo into exactly one register:")
                        appendLine("- KEYS: physical key/access card sign-out or return register (WSF-PMD-F-07)")
                        appendLine("- SPARE_KEYS: office spare keys inventory table (unit code + spare key count / NIL / With Tenant)")
                        appendLine("- KAHRAMAA: utility register or meter assignment sheet (Kahramaa No, Electric KWH meter, Water m3 meter)")
                        appendLine("- VISITORS: daily PM visitors / apartment viewing log")
                        appendLine("- MAINTENANCE: maintenance request / repair log")
                        appendLine("- WORK_ORDERS: Waseef printed work order or work order log with PM rep (Mr. Shajith / Mr. Rodel), tenant signature, or Mr. Sandeep handover")
                        appendLine("- SPORTS: Padel or Football court booking sheet")
                        if (hint.isNotBlank()) appendLine("Operator note: $hint")
                    }
                )
                val clsObj = JSONObject(clsJson)
                val catStr = clsObj.optString("category", "").uppercase(Locale.ROOT)
                classificationReason = clsObj.optString("reason", "").trim()
                resolvedTarget = IngestTarget.entries.firstOrNull { it.name == catStr } ?: IngestTarget.KEYS
            }

            val promptText = when (resolvedTarget) {
                IngestTarget.KEYS -> buildPrompt("Key & Access Card Register (Form WSF-PMD-F-07)", hint)
                IngestTarget.SPARE_KEYS -> buildPrompt("Office Spare Keys Inventory Sheet (Unit Code, Spare Key Count or NIL)", hint)
                IngestTarget.KAHRAMAA -> buildPrompt("Kahramaa Utility & Meter Register (Unit Code, Kahramaa No., Electricity Meter No. & KWH LCD Reading, Water Meter No. & m3 Reading)", hint)
                IngestTarget.VISITORS -> buildPrompt("PM Visitors Log (${OpsDateTime.currentYear()})", hint)
                IngestTarget.MAINTENANCE -> buildPrompt("Maintenance Request Log", hint)
                IngestTarget.WORK_ORDERS -> buildPrompt("Work Orders Log (WO#, Category, Flat, Description, PM Rep Mr. Shajith/Mr. Rodel Sign, Tenant Sign, Handed Over to Mr. Sandeep, Status — if Closed/Completed/Done, everything was done so set pmSigned=true, tenantSigned=true, handedOver=true)", hint)
                IngestTarget.SPORTS, IngestTarget.AUTO -> buildPrompt("Padel & Football ${OpsDateTime.currentMonthLabel()} Log", hint)
            }

            val (jsonText, modelUsed) = runStreamingJsonWithFailover(
                schema = schemaFor(resolvedTarget),
                scaled = scaled,
                promptText = promptText
            )
            if (jsonText.isBlank()) throw IllegalStateException("Gemini Vision returned empty text.")
            val root = JSONObject(jsonText)
            val rows = root.optJSONArray("rows") ?: return@withContext Result.success(
                ImportedWorkbookBundle(
                    sheetDiagnostics = listOf("Photo -> ${resolvedTarget.label} (0 rows found)"),
                    aiInsights = listOfNotNull(classificationReason.takeIf { it.isNotBlank() }),
                    aiAnalysisUsed = true,
                    aiStatusNotice = "Analyzed photo with Gemini ($modelUsed)"
                )
            )

            val cleanOperator = signedInOperator.trim()
            val insights = buildList {
                if (target == IngestTarget.AUTO) {
                    add("Photo auto-classified as ${resolvedTarget.label}" + if (classificationReason.isNotBlank()) " — $classificationReason" else "")
                }
            }
            val bundle = when (resolvedTarget) {
                IngestTarget.KEYS -> {
                    var runningSi = nextKeySi
                    val rawKeys = (0 until rows.length()).map { i ->
                        val o = rows.getJSONObject(i)
                        val parsedSi = o.optInt("si", 0)
                        val finalSi = if (parsedSi > 0) parsedSi else runningSi++
                        val outRes = OpsDateTime.parseFormDateToIso(o.optString("dateOut", ""))
                        val inRes = OpsDateTime.parseFormDateToIso(o.optString("dateIn", ""))
                        val rawStatus = o.optString("status", "").trim()
                        val status = KeyStatus.canonicalOrNull(rawStatus) ?: rawStatus
                        KeyRegisterEntity(
                            si = finalSi,
                            dateOut = outRes.value,
                            timeOut = OpsDateTime.normalizeTime24h(o.optString("timeOut", "")),
                            flatUnitLocation = o.optString("flatUnitLocation", "").trim().uppercase(Locale.ROOT),
                            keyCardType = o.optString("keyCardType", "").trim().uppercase(Locale.ROOT),
                            purpose = o.optString("purpose", "").trim().uppercase(Locale.ROOT),
                            issuedTo = o.optString("issuedTo", "").trim().uppercase(Locale.ROOT),
                            qidOrNote = o.optString("qidOrNote", "").trim().uppercase(Locale.ROOT),
                            dateIn = inRes.value,
                            timeIn = OpsDateTime.normalizeTime24h(o.optString("timeIn", "")),
                            returnedBy = o.optString("returnedBy", "").trim().uppercase(Locale.ROOT),
                            remarks = o.optString("remarks", "").trim().uppercase(Locale.ROOT),
                            status = status,
                            issuedBy = o.optString("issuedBy", "").trim().ifBlank { cleanOperator }.uppercase(Locale.ROOT),
                            dateNeedsReview = outRes.needsReview || inRes.needsReview || !outRes.isIso,
                            needsReview = true
                        )
                    }
                    val filtered = TestRecordFilter.filterKeyRecords(rawKeys)
                    ImportedWorkbookBundle(
                        keys = filtered,
                        skippedTestRecords = rawKeys.size - filtered.size,
                        sheetDiagnostics = listOf("Photo -> Key Register [AI] (${filtered.size} rows)"),
                        aiInsights = insights,
                        aiAnalysisUsed = true,
                        aiStatusNotice = "Extracted ${filtered.size} key row(s) via Gemini Vision ($modelUsed)"
                    )
                }
                IngestTarget.SPARE_KEYS -> {
                    val items = (0 until rows.length()).mapNotNull { idx ->
                        val o = rows.getJSONObject(idx)
                        val unitCode = normalizeSpareUnitCode(o.optString("unitCode", ""))
                        if (unitCode.isBlank()) return@mapNotNull null
                        SpareKeyInventoryEntity(
                            unitCode = unitCode,
                            officeKeyCount = o.optInt("officeKeyCount", 0).coerceAtLeast(0),
                            lastMovementType = SpareKeyMovementType.XLSX_IMPORT,
                            lastKeyDelta = 0,
                            notes = o.optString("notes", "").trim().uppercase(Locale.ROOT),
                            needsReview = true
                        )
                    }
                    ImportedWorkbookBundle(
                        spareKeys = items,
                        sheetDiagnostics = listOf("Photo -> Office Spare Keys [AI] (${items.size} flats)"),
                        aiInsights = insights,
                        aiAnalysisUsed = true,
                        aiStatusNotice = "Extracted ${items.size} spare key flat(s) via Gemini Vision ($modelUsed)"
                    )
                }
                IngestTarget.VISITORS -> {
                    val visitors = (0 until rows.length()).mapNotNull { i ->
                        val o = rows.getJSONObject(i)
                        val rawDisp = o.optString("displayDate", "").trim()
                        if (rawDisp.isBlank()) return@mapNotNull null
                        val res = OpsDateTime.parseFormDateToIso(rawDisp)
                        val iso = res.value.ifBlank { rawDisp }
                        val disp = if (res.isIso) OpsDateTime.formatForDisplay(iso) else rawDisp
                        val month = OpsDateTime.monthKeyOf(iso).orEmpty()
                        VisitorDayEntity(
                            dateIso = iso,
                            displayDate = disp,
                            monthKey = month,
                            visitorCount = o.optInt("visitorCount", 0),
                            viewingCount = o.optInt("viewingCount", 0),
                            flatDetails = o.optString("flatDetails", "").trim().uppercase(Locale.ROOT),
                            notes = o.optString("notes", "").trim().uppercase(Locale.ROOT),
                            dateNeedsReview = res.needsReview || !res.isIso,
                            needsReview = true
                        )
                    }
                    ImportedWorkbookBundle(
                        visitors = visitors,
                        sheetDiagnostics = listOf("Photo -> PM Visitors [AI] (${visitors.size} days)"),
                        aiInsights = insights,
                        aiAnalysisUsed = true,
                        aiStatusNotice = "Extracted ${visitors.size} visitor day(s) via Gemini Vision ($modelUsed)"
                    )
                }
                IngestTarget.MAINTENANCE -> {
                    val items = (0 until rows.length()).mapIndexed { idx, _ ->
                        val o = rows.getJSONObject(idx)
                        val rawDate = o.optString("date", "").trim()
                        val dateRes = OpsDateTime.parseFormDateToIso(rawDate)
                        MaintenanceRequestEntity(
                            sn = nextMaintenanceSn + idx,
                            date = dateRes.value,
                            names = o.optString("names", "").trim().uppercase(Locale.ROOT),
                            phoneNumber = o.optString("phoneNumber", "").trim(),
                            workOrderNumber = o.optString("workOrderNumber", "").trim().uppercase(Locale.ROOT),
                            qidNumber = o.optString("qidNumber", "").trim().uppercase(Locale.ROOT),
                            flatDetails = o.optString("flatDetails", "").trim().uppercase(Locale.ROOT),
                            requestDetails = o.optString("requestDetails", "").trim().uppercase(Locale.ROOT),
                            dateNeedsReview = dateRes.needsReview || !dateRes.isIso,
                            needsReview = true
                        )
                    }
                    ImportedWorkbookBundle(
                        maintenance = items,
                        sheetDiagnostics = listOf("Photo -> Maintenance [AI] (${items.size} requests)"),
                        aiInsights = insights,
                        aiAnalysisUsed = true,
                        aiStatusNotice = "Extracted ${items.size} maintenance row(s) via Gemini Vision ($modelUsed)"
                    )
                }
                IngestTarget.WORK_ORDERS -> {
                    val items = (0 until rows.length()).mapIndexed { idx, _ ->
                        val o = rows.getJSONObject(idx)
                        val rawDate = o.optString("requestDate", "").trim()
                        val dateRes = OpsDateTime.parseFormDateToIso(rawDate)
                        val desc = o.optString("description", "").trim()
                        val catRaw = o.optString("category", "").trim()
                        val cat = WorkOrderCategory.ALL_CATEGORIES.firstOrNull { it.equals(catRaw, ignoreCase = true) }
                            ?: WorkOrderCategory.inferFromText(catRaw, desc)
                        val pmRep = WorkOrderReps.canonicalPmRep(o.optString("pmRepName", "")).ifBlank { WorkOrderReps.MR_SHAJITH }
                        val pmSigned = o.optBoolean("pmSigned", false)
                        val tenantSigned = o.optBoolean("tenantSigned", false)
                        val handedOver = o.optBoolean("handedOver", false)
                        val statusRaw = o.optString("status", "").trim()
                        val todayIso = OpsDateTime.todayIso()
                        val rawWo = WorkOrderEntity(
                            sn = nextWorkOrderSn + idx,
                            workOrderNumber = WorkOrderNumberNormalizer.normalize(o.optString("workOrderNumber", "")),
                            requestDate = dateRes.value,
                            category = cat,
                            flatUnitLocation = o.optString("flatUnitLocation", "").trim().uppercase(Locale.ROOT),
                            tenantName = o.optString("tenantName", "").trim().uppercase(Locale.ROOT),
                            phoneNumber = o.optString("phoneNumber", "").trim(),
                            qidNumber = o.optString("qidNumber", "").trim().uppercase(Locale.ROOT),
                            description = desc,
                            requestedVia = "Waseef Landline",
                            pmRepName = pmRep,
                            pmSigned = pmSigned,
                            pmSignedDate = if (pmSigned) dateRes.value.ifBlank { todayIso } else "",
                            tenantSigned = tenantSigned,
                            tenantSignedDate = if (tenantSigned) dateRes.value.ifBlank { todayIso } else "",
                            handedToName = WorkOrderReps.MR_SANDEEP,
                            handedOver = handedOver,
                            handedOverDate = if (handedOver) dateRes.value.ifBlank { todayIso } else "",
                            remarks = o.optString("remarks", "").trim(),
                            dateNeedsReview = dateRes.needsReview || !dateRes.isIso,
                            needsReview = true
                        )
                        WorkOrderStatusHelper.applyClosedCompletion(rawWo, statusText = statusRaw).let { applied ->
                            if (applied.isClosed) {
                                val fallback = dateRes.value.ifBlank { todayIso }
                                applied.copy(
                                    pmSignedDate = applied.pmSignedDate.ifBlank { fallback },
                                    tenantSignedDate = applied.tenantSignedDate.ifBlank { fallback },
                                    handedOverDate = applied.handedOverDate.ifBlank { fallback }
                                )
                            } else applied
                        }
                    }
                    ImportedWorkbookBundle(
                        workOrders = items,
                        sheetDiagnostics = listOf("Photo -> Work Orders [AI] (${items.size} work orders)"),
                        aiInsights = insights,
                        aiAnalysisUsed = true,
                        aiStatusNotice = "Extracted ${items.size} work order(s) via Gemini Vision ($modelUsed)"
                    )
                }
                IngestTarget.KAHRAMAA -> {
                    val hintUnit = Regex("""\b(?:MM?-)?[A-Z]\d{2}-\d{2}\b""", RegexOption.IGNORE_CASE)
                        .find(hint)?.value?.let(::normalizeSpareUnitCode).orEmpty()
                    val items = (0 until rows.length()).mapNotNull { idx ->
                        val o = rows.getJSONObject(idx)
                        val rawUnit = normalizeSpareUnitCode(o.optString("unitCode", ""))
                        val kmNo = o.optString("kahramaaNumber", "").trim().uppercase(Locale.ROOT)
                        val elecNo = o.optString("electricityMeterNumber", "").trim().uppercase(Locale.ROOT)
                        val elecRead = o.optString("electricReadingKwh", "").trim().uppercase(Locale.ROOT)
                        val waterNo = o.optString("waterMeterNumber", "").trim().uppercase(Locale.ROOT)
                        val waterRead = o.optString("waterReadingM3", "").trim().uppercase(Locale.ROOT)
                        val hasMeterData = kmNo.isNotBlank() || elecNo.isNotBlank() || waterNo.isNotBlank() ||
                            elecRead.isNotBlank() || waterRead.isNotBlank()
                        val unitCode = rawUnit.ifBlank { hintUnit }.ifBlank {
                            if (hasMeterData) "UNSPECIFIED" else ""
                        }
                        if (unitCode.isBlank()) return@mapNotNull null
                        val combinedNotes = buildList {
                            o.optString("notes", "").trim().takeIf { it.isNotBlank() }?.let { add(it.uppercase(Locale.ROOT)) }
                            if (elecRead.isNotBlank()) add("ELEC KWH: $elecRead")
                            if (waterRead.isNotBlank()) add("WATER M3: $waterRead")
                        }.joinToString(" • ")
                        KahramaaAccountEntity(
                            unitCode = unitCode,
                            kahramaaNumber = kmNo,
                            electricityMeterNumber = elecNo,
                            waterMeterNumber = waterNo,
                            accountHolderName = o.optString("accountHolderName", "").trim().uppercase(Locale.ROOT),
                            status = o.optString("status", "").trim().uppercase(Locale.ROOT),
                            notes = combinedNotes,
                            needsReview = true
                        )
                    }
                    ImportedWorkbookBundle(
                        kahramaaAccounts = items,
                        sheetDiagnostics = listOf("Photo -> Kahramaa [AI] (${items.size} units)"),
                        aiInsights = insights,
                        aiAnalysisUsed = true,
                        aiStatusNotice = "Extracted ${items.size} Kahramaa unit(s) via Gemini Vision ($modelUsed)"
                    )
                }
                IngestTarget.SPORTS, IngestTarget.AUTO -> {
                    val bookings = (0 until rows.length()).mapIndexed { idx, _ ->
                        val o = rows.getJSONObject(idx)
                        val rawDate = o.optString("date", "").trim()
                        val dateRes = OpsDateTime.parseFormDateToIso(rawDate)
                        val rawSport = o.optString("sport", "").trim().uppercase(Locale.ROOT)
                        val cleanSport = if (rawSport == "FOOTBALL" || rawSport == "PADEL") rawSport else ""
                        val duration = o.optDouble("durationPlayed", 0.0).let {
                            if (it.isNaN() || it <= 0.0) 0.0 else it
                        }
                        SportsBookingEntity(
                            sn = nextSportsSn + idx,
                            sport = cleanSport,
                            date = dateRes.value,
                            time = o.optString("time", "").trim(),
                            name = o.optString("name", "").trim().uppercase(Locale.ROOT),
                            unitDetails = o.optString("unitDetails", "").trim().uppercase(Locale.ROOT),
                            discount = o.optString("discount", "").trim().uppercase(Locale.ROOT),
                            referenceNo = o.optString("referenceNo", "").trim().uppercase(Locale.ROOT),
                            durationPlayed = duration,
                            remarks = o.optString("remarks", "").trim().uppercase(Locale.ROOT),
                            attachmentPath = imagePath,
                            dateNeedsReview = dateRes.needsReview || !dateRes.isIso,
                            needsReview = true
                        )
                    }
                    ImportedWorkbookBundle(
                        sports = bookings,
                        sheetDiagnostics = listOf("Photo -> Padel & Football [AI] (${bookings.size} bookings)"),
                        aiInsights = insights,
                        aiAnalysisUsed = true,
                        aiStatusNotice = "Extracted ${bookings.size} sports booking(s) via Gemini Vision ($modelUsed)"
                    )
                }
            }
            Result.success(bundle)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Photo extraction timed out after fallback attempt", e)
            Result.failure(IllegalStateException("Gemini Vision timed out. Please check connection and retry."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Photo extraction failed", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Failed to extract rows from photo."))
        } finally {
            if (scaled !== bitmap) bitmap.recycle()
            scaled.recycle()
        }
    }

    private fun buildPrompt(sheetName: String, hint: String): String = buildString {
        appendLine("Extract all structured rows visible in this photo for the Masaken Mesaimeer (Doha, Qatar) $sheetName.")
        appendLine("Return text values cleanly in UPPERCASE where appropriate (names, flat unit codes like M-D20-11, key/card type like ORIGINAL/DUPLICATE).")
        appendLine("NEVER invent, guess, or fill default dates, unit codes, durations, statuses, or names that are not visible in the photo—leave unclear fields empty or 0.")
        if (hint.isNotBlank()) {
            appendLine("Operator note: $hint")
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
