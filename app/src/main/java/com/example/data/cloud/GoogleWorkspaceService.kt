package com.example.data.cloud

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.activity.result.IntentSenderRequest
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

sealed interface WorkspaceAuthOutcome {
    data class Authorized(val accessToken: String) : WorkspaceAuthOutcome
    data class NeedsResolution(val intentSenderRequest: IntentSenderRequest) : WorkspaceAuthOutcome
    data class Error(val message: String) : WorkspaceAuthOutcome
}

data class DriveUploadOutcome(
    val fileId: String,
    val fileName: String,
    val webViewLink: String
)

data class DriveMasterFileMetadata(
    val fileId: String,
    val fileName: String,
    val webViewLink: String,
    val headRevisionId: String,
    val modifiedTime: String,
    val md5Checksum: String,
    val trashed: Boolean,
    val folderId: String = ""
)

data class EmailAttachmentBytes(
    val fileName: String,
    val mimeType: String,
    val bytes: ByteArray
)

class GoogleWorkspaceService {

    companion object {
        const val SCOPE_GMAIL_SEND = "https://www.googleapis.com/auth/gmail.send"
        const val SCOPE_DRIVE_FILE = "https://www.googleapis.com/auth/drive.file"
        const val DRIVE_ROOT_FOLDER = "Masaken Mesaimeer Ops"
        const val MIME_XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        private const val MAX_DRIVE_DOWNLOAD_BYTES = 25L * 1024L * 1024L

        private val EMAIL_PATTERN = Regex("^[A-Za-z0-9+_.%-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
        private val DRIVE_ID_PATTERN = Regex("^[A-Za-z0-9_-]+$")
        private val MIME_TYPE_PATTERN = Regex("^[a-zA-Z0-9!#$&^_.+-]+/[a-zA-Z0-9!#$&^_.+-]+$")

        fun sanitizeEmailAddress(raw: String): String? {
            if (raw.any { it == '\r' || it == '\n' || it == '\u0000' || it.isISOControl() }) {
                return null
            }
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || !EMAIL_PATTERN.matches(trimmed)) {
                return null
            }
            return trimmed
        }

        fun sanitizeMimeHeaderValue(raw: String): String =
            raw.replace(Regex("[\\u0000-\\u001F\\u007F\";\\\\]"), "_")
                .trim()
                .ifBlank { "attachment.bin" }

        fun sanitizeAttachmentMimeType(raw: String): String {
            val trimmed = raw.trim()
            return if (MIME_TYPE_PATTERN.matches(trimmed)) trimmed else "application/octet-stream"
        }

        fun escapeDriveQueryLiteral(raw: String): String =
            raw.replace("\\", "\\\\").replace("'", "\\'")

        fun isValidDriveId(id: String): Boolean = DRIVE_ID_PATTERN.matches(id)

        fun isSafeDriveWebUrl(rawUrl: String): Boolean {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty()) return false
            val uri = Uri.parse(trimmed)
            if (!uri.scheme.equals("https", ignoreCase = true)) return false
            if (!uri.userInfo.isNullOrEmpty()) return false
            val host = uri.host?.lowercase(java.util.Locale.US) ?: return false
            return host == "drive.google.com" || host == "docs.google.com" || host == "sheets.google.com"
        }
    }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    @Volatile
    private var cachedToken: String? = null

    @Volatile
    private var cachedIncludesGmail: Boolean = false

    fun getCachedToken(): String? = cachedToken

    fun clearCachedToken() {
        cachedToken = null
        cachedIncludesGmail = false
    }

    private fun scopesFor(includeGmail: Boolean): List<Scope> = if (includeGmail) {
        listOf(Scope(SCOPE_GMAIL_SEND), Scope(SCOPE_DRIVE_FILE))
    } else {
        listOf(Scope(SCOPE_DRIVE_FILE))
    }

    suspend fun authorizeScopes(activity: Activity, includeGmail: Boolean = true): WorkspaceAuthOutcome {
        return try {
            val request = AuthorizationRequest.builder()
                .setRequestedScopes(scopesFor(includeGmail))
                .build()
            val result = Identity.getAuthorizationClient(activity).authorize(request).await()
            if (result.hasResolution()) {
                val pendingIntent = result.pendingIntent
                if (pendingIntent != null) {
                    WorkspaceAuthOutcome.NeedsResolution(
                        IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                    )
                } else {
                    WorkspaceAuthOutcome.Error("Google Workspace consent resolution was unavailable.")
                }
            } else {
                val token = result.accessToken
                if (token.isNullOrBlank()) {
                    WorkspaceAuthOutcome.Error("No OAuth access token returned by Google Workspace.")
                } else {
                    cachedToken = token
                    cachedIncludesGmail = includeGmail
                    WorkspaceAuthOutcome.Authorized(token)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            WorkspaceAuthOutcome.Error(e.localizedMessage ?: "Google Workspace authorization failed.")
        }
    }

    fun handleAuthorizationResult(
        activity: Activity,
        data: Intent?,
        includeGmail: Boolean = true
    ): WorkspaceAuthOutcome {
        return try {
            val result = Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(data)
            val token = result.accessToken
            if (token.isNullOrBlank()) {
                WorkspaceAuthOutcome.Error(
                    "Google Drive/Workspace authorization was blocked or cancelled. " +
                        "If Google showed Error 403 (Testing app), sign in with the project owner Gmail or add this account under OAuth Test Users in Google Cloud Console, or use 'Sync App Only'."
                )
            } else {
                cachedToken = token
                cachedIncludesGmail = includeGmail
                WorkspaceAuthOutcome.Authorized(token)
            }
        } catch (e: Exception) {
            WorkspaceAuthOutcome.Error(
                e.localizedMessage ?: "Could not complete Google Workspace sign-in."
            )
        }
    }

    suspend fun trySilentAccessToken(context: Context, includeGmail: Boolean = true): String? {
        return try {
            val request = AuthorizationRequest.builder()
                .setRequestedScopes(scopesFor(includeGmail))
                .build()
            val result = Identity.getAuthorizationClient(context).authorize(request).await()
            if (result.hasResolution()) {
                null
            } else {
                val token = result.accessToken
                if (!token.isNullOrBlank()) {
                    cachedToken = token
                    cachedIncludesGmail = includeGmail
                    token
                } else if (!includeGmail || cachedIncludesGmail) {
                    cachedToken
                } else {
                    null
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (!includeGmail || cachedIncludesGmail) cachedToken else null
        }
    }

    suspend fun uploadMasterWorkbookToDrive(
        accessToken: String,
        folderName: String,
        fileName: String,
        bytes: ByteArray,
        existingFileId: String? = null
    ): Result<DriveMasterFileMetadata> = withContext(Dispatchers.IO) {
        try {
            val safeFileName = sanitizeMimeHeaderValue(fileName).let {
                if (it.lowercase().endsWith(".xlsx")) it else "$it.xlsx"
            }
            if (!existingFileId.isNullOrBlank()) {
                if (!isValidDriveId(existingFileId)) {
                    return@withContext Result.failure(IllegalArgumentException("Invalid Google Drive file ID."))
                }
                val request = Request.Builder()
                    .url(
                        "https://www.googleapis.com/upload/drive/v3/files/$existingFileId" +
                            "?uploadType=media&fields=id,name,webViewLink,headRevisionId,modifiedTime,md5Checksum,trashed,parents"
                    )
                    .addHeader("Authorization", "Bearer $accessToken")
                    .patch(bytes.toRequestBody(MIME_XLSX.toMediaType()))
                    .build()

                client.newCall(request).execute().use { response ->
                    val raw = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        if (response.code == 401) cachedToken = null
                        return@withContext Result.failure(
                            IllegalStateException("Drive master update failed (${response.code}): ${extractGoogleErrorMessage(raw)}")
                        )
                    }
                    return@withContext Result.success(parseDriveMasterMetadata(JSONObject(raw), safeFileName))
                }
            }

            val folderId = ensureDriveFolder(
                accessToken = accessToken,
                name = folderName.ifBlank { DRIVE_ROOT_FOLDER },
                parentId = null
            )
            val metadataJson = JSONObject().apply {
                put("name", safeFileName)
                put("mimeType", MIME_XLSX)
                put("parents", JSONArray().put(folderId))
            }
            val multipartBody = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addPart(
                    metadataJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
                )
                .addPart(
                    bytes.toRequestBody(MIME_XLSX.toMediaType())
                )
                .build()

            val request = Request.Builder()
                .url(
                    "https://www.googleapis.com/upload/drive/v3/files" +
                        "?uploadType=multipart&fields=id,name,webViewLink,headRevisionId,modifiedTime,md5Checksum,trashed,parents"
                )
                .addHeader("Authorization", "Bearer $accessToken")
                .post(multipartBody)
                .build()

            client.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    if (response.code == 401) cachedToken = null
                    return@withContext Result.failure(
                        IllegalStateException("Drive master upload failed (${response.code}): ${extractGoogleErrorMessage(raw)}")
                    )
                }
                val parsed = parseDriveMasterMetadata(JSONObject(raw), safeFileName)
                Result.success(if (parsed.folderId.isBlank()) parsed.copy(folderId = folderId) else parsed)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getDriveFileMetadata(
        accessToken: String,
        fileId: String
    ): Result<DriveMasterFileMetadata> = withContext(Dispatchers.IO) {
        try {
            if (!isValidDriveId(fileId)) {
                return@withContext Result.failure(IllegalArgumentException("Invalid Google Drive file ID."))
            }
            val request = Request.Builder()
                .url(
                    "https://www.googleapis.com/drive/v3/files/$fileId" +
                        "?fields=id,name,webViewLink,headRevisionId,modifiedTime,md5Checksum,trashed,parents"
                )
                .addHeader("Authorization", "Bearer $accessToken")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    if (response.code == 401) cachedToken = null
                    return@withContext Result.failure(
                        IllegalStateException("Drive metadata fetch failed (${response.code}): ${extractGoogleErrorMessage(raw)}")
                    )
                }
                Result.success(parseDriveMasterMetadata(JSONObject(raw), "Masaken_Master.xlsx"))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadDriveFileBytes(
        accessToken: String,
        fileId: String
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        try {
            if (!isValidDriveId(fileId)) {
                return@withContext Result.failure(IllegalArgumentException("Invalid Google Drive file ID."))
            }
            val request = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/files/$fileId?alt=media")
                .addHeader("Authorization", "Bearer $accessToken")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val raw = response.body?.string().orEmpty()
                    if (response.code == 401) cachedToken = null
                    return@withContext Result.failure(
                        IllegalStateException("Drive download failed (${response.code}): ${extractGoogleErrorMessage(raw)}")
                    )
                }
                val body = response.body
                    ?: return@withContext Result.failure(IllegalStateException("Drive returned empty workbook body."))
                val len = body.contentLength()
                if (len > MAX_DRIVE_DOWNLOAD_BYTES) {
                    return@withContext Result.failure(IllegalStateException("Drive workbook exceeds 25 MB safety limit."))
                }
                val baos = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0L
                body.byteStream().use { input ->
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_DRIVE_DOWNLOAD_BYTES) {
                            return@withContext Result.failure(IllegalStateException("Drive workbook exceeds 25 MB safety limit."))
                        }
                        baos.write(buf, 0, read)
                    }
                }
                Result.success(baos.toByteArray())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun shareDriveFileWithStaffEmails(
        accessToken: String,
        fileId: String,
        emails: List<String>,
        ownerEmailLower: String = "",
        revokeUnlistedUsers: Boolean = false
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            if (!isValidDriveId(fileId)) {
                return@withContext Result.failure(IllegalArgumentException("Invalid Google Drive file ID."))
            }
            // Lock writers from resharing or modifying permissions (never transfer ownership)
            val lockBody = JSONObject().put("writersCanShare", false).toString()
            val lockReq = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/files/$fileId?fields=id,writersCanShare")
                .addHeader("Authorization", "Bearer $accessToken")
                .patch(lockBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            client.newCall(lockReq).execute().use { resp ->
                if (resp.code == 401) cachedToken = null
            }

            val normalizedOwner = ownerEmailLower.trim().lowercase()
            val allowedNormalized = emails.mapNotNull { sanitizeEmailAddress(it)?.lowercase() }.toSet()
            val existingEmails = mutableSetOf<String>()
            val permissionsToRevoke = mutableListOf<String>()

            val listReq = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/files/$fileId/permissions?fields=permissions(id,type,emailAddress,role)")
                .addHeader("Authorization", "Bearer $accessToken")
                .get()
                .build()
            client.newCall(listReq).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    val arr = JSONObject(raw).optJSONArray("permissions")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val permId = obj.optString("id").trim()
                            val permType = obj.optString("type").trim().lowercase()
                            val role = obj.optString("role").trim().lowercase()
                            val em = obj.optString("emailAddress").trim().lowercase()
                            if (em.isNotBlank()) existingEmails.add(em)
                            if (revokeUnlistedUsers &&
                                isValidDriveId(permId) &&
                                role != "owner" &&
                                permType == "user" &&
                                em.isNotBlank() &&
                                em != normalizedOwner &&
                                em !in allowedNormalized
                            ) {
                                permissionsToRevoke.add(permId)
                            }
                        }
                    }
                }
            }

            permissionsToRevoke.forEach { permId ->
                val delReq = Request.Builder()
                    .url("https://www.googleapis.com/drive/v3/files/$fileId/permissions/$permId")
                    .addHeader("Authorization", "Bearer $accessToken")
                    .delete()
                    .build()
                client.newCall(delReq).execute().use { resp ->
                    if (resp.code == 401) cachedToken = null
                }
            }

            var sharedCount = 0
            allowedNormalized
                .filter { it != normalizedOwner && it !in existingEmails }
                .forEach { targetEmail ->
                    val permJson = JSONObject().apply {
                        put("type", "user")
                        put("role", "writer")
                        put("emailAddress", targetEmail)
                    }
                    val permReq = Request.Builder()
                        .url("https://www.googleapis.com/drive/v3/files/$fileId/permissions?sendNotificationEmail=false")
                        .addHeader("Authorization", "Bearer $accessToken")
                        .post(permJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .build()
                    client.newCall(permReq).execute().use { resp ->
                        if (resp.isSuccessful) {
                            sharedCount++
                        } else if (resp.code == 401) {
                            cachedToken = null
                        }
                    }
                }
            Result.success(sharedCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parseDriveMasterMetadata(json: JSONObject, fallbackName: String): DriveMasterFileMetadata {
        val parents = json.optJSONArray("parents")
        val folderId = if (parents != null && parents.length() > 0) parents.optString(0) else ""
        return DriveMasterFileMetadata(
            fileId = json.optString("id"),
            fileName = json.optString("name", fallbackName),
            webViewLink = json.optString("webViewLink"),
            headRevisionId = json.optString("headRevisionId"),
            modifiedTime = json.optString("modifiedTime"),
            md5Checksum = json.optString("md5Checksum"),
            trashed = json.optBoolean("trashed", false),
            folderId = folderId
        )
    }

    suspend fun uploadToDriveFolder(
        accessToken: String,
        subfolderName: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray
    ): Result<DriveUploadOutcome> = withContext(Dispatchers.IO) {
        try {
            val cleanSubfolder = subfolderName
                .replace(Regex("[\\u0000-\\u001F\\u007F]"), "")
                .trim()
            val safeFileName = sanitizeMimeHeaderValue(fileName)
            val safeMimeType = sanitizeAttachmentMimeType(mimeType)
            val rootFolderId = ensureDriveFolder(accessToken, DRIVE_ROOT_FOLDER, parentId = null)
            val targetFolderId = if (cleanSubfolder.isBlank()) {
                rootFolderId
            } else {
                ensureDriveFolder(accessToken, cleanSubfolder, parentId = rootFolderId)
            }

            val metadataJson = JSONObject().apply {
                put("name", safeFileName)
                put("parents", JSONArray().put(targetFolderId))
            }

            val multipartBody = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addPart(
                    metadataJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
                )
                .addPart(
                    bytes.toRequestBody(safeMimeType.toMediaType())
                )
                .build()

            val request = Request.Builder()
                .url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,name,webViewLink")
                .addHeader("Authorization", "Bearer $accessToken")
                .post(multipartBody)
                .build()

            client.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    if (response.code == 401) cachedToken = null
                    return@withContext Result.failure(
                        IllegalStateException("Drive upload failed (${response.code}): ${extractGoogleErrorMessage(raw)}")
                    )
                }
                val json = JSONObject(raw)
                Result.success(
                    DriveUploadOutcome(
                        fileId = json.optString("id"),
                        fileName = json.optString("name", safeFileName),
                        webViewLink = json.optString("webViewLink")
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun ensureDriveFolder(accessToken: String, name: String, parentId: String?): String {
        require(parentId == null || isValidDriveId(parentId)) { "Invalid Google Drive parent folder ID." }
        val escapedName = escapeDriveQueryLiteral(name)
        val parentClause = if (parentId != null) " and '$parentId' in parents" else " and 'root' in parents"
        val query = "name='$escapedName' and mimeType='application/vnd.google-apps.folder' and trashed=false$parentClause"
        val encodedQ = URLEncoder.encode(query, "UTF-8")
        val searchReq = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files?q=$encodedQ&fields=files(id,name)&pageSize=1")
            .addHeader("Authorization", "Bearer $accessToken")
            .get()
            .build()

        client.newCall(searchReq).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (resp.isSuccessful) {
                val files = JSONObject(raw).optJSONArray("files")
                if (files != null && files.length() > 0) {
                    return files.getJSONObject(0).getString("id")
                }
            } else if (resp.code == 401) {
                cachedToken = null
                throw IllegalStateException("Google Workspace session expired. Re-authorize and retry.")
            }
        }

        val createJson = JSONObject().apply {
            put("name", name)
            put("mimeType", "application/vnd.google-apps.folder")
            if (parentId != null) {
                put("parents", JSONArray().put(parentId))
            }
        }
        val createReq = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files?fields=id")
            .addHeader("Authorization", "Bearer $accessToken")
            .post(createJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        client.newCall(createReq).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Failed creating Drive folder '$name' (${resp.code}): ${extractGoogleErrorMessage(raw)}")
            }
            return JSONObject(raw).getString("id")
        }
    }

    suspend fun sendEmailViaGmailApi(
        accessToken: String,
        toAddresses: List<String>,
        ccAddresses: List<String>,
        subject: String,
        plainBody: String,
        htmlBody: String,
        attachments: List<EmailAttachmentBytes>
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val cleanTo = mutableListOf<String>()
            for (addr in toAddresses) {
                if (addr.isBlank()) continue
                val sanitized = sanitizeEmailAddress(addr)
                    ?: return@withContext Result.failure(IllegalArgumentException("Invalid 'To' email address."))
                cleanTo.add(sanitized)
            }
            if (cleanTo.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Enter at least one 'To' recipient email address."))
            }
            val cleanCc = mutableListOf<String>()
            for (addr in ccAddresses) {
                if (addr.isBlank()) continue
                val sanitized = sanitizeEmailAddress(addr)
                    ?: return@withContext Result.failure(IllegalArgumentException("Invalid 'CC' email address."))
                cleanCc.add(sanitized)
            }

            val mixedBoundary = "=_MasakenMixed_${System.currentTimeMillis()}"
            val altBoundary = "=_MasakenAlt_${System.currentTimeMillis()}"

            val mime = buildString {
                append("To: ").append(cleanTo.joinToString(", ")).append("\r\n")
                if (cleanCc.isNotEmpty()) {
                    append("Cc: ").append(cleanCc.joinToString(", ")).append("\r\n")
                }
                append("Subject: =?UTF-8?B?")
                    .append(Base64.encodeToString(subject.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
                    .append("?=\r\n")
                append("MIME-Version: 1.0\r\n")
                append("Content-Type: multipart/mixed; boundary=\"$mixedBoundary\"\r\n\r\n")

                append("--$mixedBoundary\r\n")
                append("Content-Type: multipart/alternative; boundary=\"$altBoundary\"\r\n\r\n")

                append("--$altBoundary\r\n")
                append("Content-Type: text/plain; charset=\"UTF-8\"\r\n")
                append("Content-Transfer-Encoding: base64\r\n\r\n")
                append(chunkedBase64(plainBody.toByteArray(Charsets.UTF_8))).append("\r\n")

                append("--$altBoundary\r\n")
                append("Content-Type: text/html; charset=\"UTF-8\"\r\n")
                append("Content-Transfer-Encoding: base64\r\n\r\n")
                append(chunkedBase64(htmlBody.toByteArray(Charsets.UTF_8))).append("\r\n")

                append("--$altBoundary--\r\n")

                attachments.forEach { att ->
                    val safeName = sanitizeMimeHeaderValue(att.fileName)
                    val safeMime = sanitizeAttachmentMimeType(att.mimeType)
                    append("--$mixedBoundary\r\n")
                    append("Content-Type: $safeMime; name=\"$safeName\"\r\n")
                    append("Content-Disposition: attachment; filename=\"$safeName\"\r\n")
                    append("Content-Transfer-Encoding: base64\r\n\r\n")
                    append(chunkedBase64(att.bytes)).append("\r\n")
                }

                append("--$mixedBoundary--\r\n")
            }

            val encodedRaw = Base64.encodeToString(
                mime.toByteArray(Charsets.UTF_8),
                Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
            )
            val payload = JSONObject().put("raw", encodedRaw).toString()

            val request = Request.Builder()
                .url("https://gmail.googleapis.com/gmail/v1/users/me/messages/send")
                .addHeader("Authorization", "Bearer $accessToken")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            client.newCall(request).execute().use { response ->
                val rawResp = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    if (response.code == 401) cachedToken = null
                    return@withContext Result.failure(
                        IllegalStateException("Gmail send failed (${response.code}): ${extractGoogleErrorMessage(rawResp)}")
                    )
                }
                val id = JSONObject(rawResp).optString("id", "sent")
                Result.success(id)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun launchShareEmailChooser(
        context: Context,
        toAddresses: List<String>,
        ccAddresses: List<String>,
        subject: String,
        plainBody: String,
        attachmentUris: List<Uri>
    ): Boolean {
        return try {
            val cleanTo = toAddresses.mapNotNull(::sanitizeEmailAddress)
            if (cleanTo.isEmpty()) return false
            val cleanCc = ccAddresses.mapNotNull(::sanitizeEmailAddress)
            val expectedAuthority = "${context.packageName}.fileprovider"
            val safeUris = attachmentUris.filter { uri ->
                uri.scheme.equals("content", ignoreCase = true) && uri.authority == expectedAuthority
            }
            if (safeUris.isEmpty()) return false

            val inferredType = when {
                safeUris.all { it.toString().endsWith(".pdf", ignoreCase = true) } -> "application/pdf"
                safeUris.all { it.toString().endsWith(".xlsx", ignoreCase = true) } -> MIME_XLSX
                else -> "*/*"
            }
            val cleanSubject = subject.replace(Regex("[\\u0000-\\u001F\\u007F]"), " ").trim()

            val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = inferredType
                putExtra(Intent.EXTRA_EMAIL, cleanTo.toTypedArray())
                if (cleanCc.isNotEmpty()) {
                    putExtra(Intent.EXTRA_CC, cleanCc.toTypedArray())
                }
                putExtra(Intent.EXTRA_SUBJECT, cleanSubject)
                putExtra(Intent.EXTRA_TEXT, plainBody)
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(safeUris))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "Send Report via Mail App").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun extractGoogleErrorMessage(rawBody: String): String {
        return try {
            val msg = JSONObject(rawBody).optJSONObject("error")?.optString("message").orEmpty()
            msg.ifBlank { "Request rejected by Google API." }
        } catch (_: Exception) {
            "Request rejected by Google API."
        }
    }

    private fun chunkedBase64(bytes: ByteArray): String {
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val sb = StringBuilder(b64.length + b64.length / 76 * 2)
        var idx = 0
        while (idx < b64.length) {
            val end = (idx + 76).coerceAtMost(b64.length)
            sb.append(b64, idx, end)
            if (end < b64.length) sb.append("\r\n")
            idx = end
        }
        return sb.toString()
    }
}
