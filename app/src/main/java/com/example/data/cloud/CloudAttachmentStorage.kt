package com.example.data.cloud

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.data.sync.LocalFolderArchiveManager
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.storage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Uploads local photo and document attachments into Firebase Storage under the active
 * workspace prefix and returns the persistent cloud storage path.
 */
class CloudAttachmentStorage(
    private val auth: FirebaseAuth,
    private val appContext: Context? = null
) {
    private val storage: FirebaseStorage by lazy { Firebase.storage }

    companion object {
        fun buildSafeCloudPath(
            workspaceId: String,
            category: String,
            uid: String,
            fileName: String
        ): String {
            val cleanWorkspace = workspaceId.trim().ifBlank { "default" }.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val cleanCategory = category.trim().ifBlank { "general" }.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val cleanUid = uid.take(8).replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val safeName = fileName
                .replace("..", "_")
                .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                .trimStart('.')
                .ifBlank { "attachment.bin" }
            return "workspaces/$cleanWorkspace/attachments/$cleanCategory/${cleanUid}_$safeName"
        }
    }

    suspend fun uploadLocalFile(
        workspaceId: String,
        category: String,
        localFilePath: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val uid = auth.currentUser?.uid
            ?: return@withContext Result.failure(IllegalStateException("Sign in required to upload attachment."))
        val file = File(localFilePath)
        if (appContext != null && !LocalFolderArchiveManager.isWithinAppStorage(appContext, file)) {
            return@withContext Result.failure(IllegalArgumentException("Blocked invalid local attachment path."))
        }
        if (!file.exists() || !file.isFile) {
            return@withContext Result.failure(IllegalArgumentException("Local attachment file not found."))
        }
        val cloudPath = buildSafeCloudPath(workspaceId, category, uid, file.name)
        return@withContext try {
            val ref = storage.reference.child(cloudPath)
            ref.putFile(Uri.fromFile(file)).await()
            Result.success(cloudPath)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("CloudStorage", "Attachment upload deferred ($cloudPath): ${e.localizedMessage}")
            Result.failure(e)
        }
    }

    suspend fun uploadBytes(
        workspaceId: String,
        category: String,
        fileName: String,
        bytes: ByteArray
    ): Result<String> = withContext(Dispatchers.IO) {
        val uid = auth.currentUser?.uid
            ?: return@withContext Result.failure(IllegalStateException("Sign in required to upload attachment."))
        val cloudPath = buildSafeCloudPath(workspaceId, category, uid, fileName)
        return@withContext try {
            val ref = storage.reference.child(cloudPath)
            ref.putBytes(bytes).await()
            Result.success(cloudPath)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("CloudStorage", "Bytes upload deferred ($cloudPath): ${e.localizedMessage}")
            Result.failure(e)
        }
    }
}
