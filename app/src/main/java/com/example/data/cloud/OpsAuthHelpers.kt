package com.example.data.cloud

import java.util.Locale

data class ParsedEmailValidationResult(
    val validEmails: List<String>,
    val invalidTokens: List<String>
)

object OpsAuthPolicy {
    val OWNER_ADMIN_EMAILS: Set<String> = setOf(
        "mukuriac1@gmail.com",
        "charlesmacharia9999@gmail.com"
    )

    const val PREF_PENDING_EMAIL_LINK = "pending_email_link_address"
    const val EMAIL_LINK_CONTINUE_URL = "https://gen-lang-client-0761239501.firebaseapp.com"

    fun normalizeEmail(email: String?): String =
        email.orEmpty().trim().lowercase(Locale.US)

    fun isOwnerAdminEmail(email: String?): Boolean =
        normalizeEmail(email) in OWNER_ADMIN_EMAILS

    fun isAllowedGmailAddress(email: String): Boolean {
        val clean = GoogleWorkspaceService.sanitizeEmailAddress(email) ?: return false
        val domain = clean.substringAfter('@').lowercase(Locale.US)
        return domain == "gmail.com" || domain == "googlemail.com"
    }

    fun parseEmailListStrict(raw: String): ParsedEmailValidationResult {
        val tokens = raw.split(',', ';', '\n', '\r')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val valid = mutableListOf<String>()
        val invalid = mutableListOf<String>()
        tokens.forEach { token ->
            val sanitized = GoogleWorkspaceService.sanitizeEmailAddress(token)
            if (sanitized != null) {
                valid += sanitized
            } else {
                invalid += token
            }
        }
        return ParsedEmailValidationResult(
            validEmails = valid.distinctBy { it.lowercase(Locale.US) },
            invalidTokens = invalid
        )
    }
}
