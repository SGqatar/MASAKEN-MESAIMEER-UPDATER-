package com.example.data.ai

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.remoteconfig.remoteConfig
import com.google.firebase.remoteconfig.remoteConfigSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

/**
 * Centralizes Gemini model selection with Firebase Remote Config override (`gemini_model_name`)
 * so model upgrades never require hardcoding changes across services.
 */
object AiModelConfig {
    private const val TAG = "AiModelConfig"
    const val KEY_GEMINI_MODEL_NAME = "gemini_model_name"
    const val DEFAULT_GEMINI_MODEL = "gemini-4-hydrogen"

    @Volatile
    private var configured = false

    fun currentModelName(): String {
        return try {
            val rc = Firebase.remoteConfig
            if (!configured) {
                rc.setDefaultsAsync(mapOf(KEY_GEMINI_MODEL_NAME to DEFAULT_GEMINI_MODEL))
                rc.setConfigSettingsAsync(
                    remoteConfigSettings {
                        minimumFetchIntervalInSeconds = 3600L
                    }
                )
                configured = true
            }
            rc.getString(KEY_GEMINI_MODEL_NAME).trim().ifBlank { DEFAULT_GEMINI_MODEL }
        } catch (_: Exception) {
            DEFAULT_GEMINI_MODEL
        }
    }

    suspend fun refreshAsync(): String {
        return try {
            val rc = Firebase.remoteConfig
            rc.setDefaultsAsync(mapOf(KEY_GEMINI_MODEL_NAME to DEFAULT_GEMINI_MODEL)).await()
            rc.fetchAndActivate().await()
            currentModelName()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Remote Config fetch skipped; using $DEFAULT_GEMINI_MODEL", e)
            currentModelName()
        }
    }
}
