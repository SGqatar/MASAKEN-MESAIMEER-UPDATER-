package com.example.ui.screens

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.example.data.cloud.GoogleWorkspaceService
import com.example.data.cloud.OpsAuthPolicy
import com.example.ui.components.CachedDrawableBannerImage
import com.example.ui.components.OpsStatusPill
import com.example.ui.components.SpringButton
import com.example.ui.components.SpringOutlinedButton
import com.example.ui.components.StaggeredMotionReveal
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.OpsAmber
import com.example.ui.theme.OpsAmberDeep
import com.example.ui.theme.OpsBorder
import com.example.ui.theme.OpsConsole
import com.example.ui.theme.OpsConsoleElevated
import com.example.ui.theme.OpsCrimson
import com.example.ui.theme.OpsCrimsonBorder
import com.example.ui.theme.OpsCrimsonSurface
import com.example.ui.theme.OpsCrimsonText
import com.example.ui.theme.OpsCyan
import com.example.ui.theme.OpsCyanDeep
import com.example.ui.theme.OpsEmerald
import com.example.ui.theme.OpsEmeraldDeep
import com.example.ui.theme.OpsObsidian
import com.example.ui.theme.OpsSlate
import com.example.ui.theme.OpsSteel
import com.example.ui.theme.OpsWhite
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.Firebase
import com.google.firebase.auth.ActionCodeSettings
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun formatGmailLinkError(e: Exception): String {
    val authErr = e as? FirebaseAuthException
    val code = authErr?.errorCode.orEmpty()
    val raw = e.localizedMessage.orEmpty()
    return when {
        code == "ERROR_OPERATION_NOT_ALLOWED" ||
            raw.contains("operation is not allowed", ignoreCase = true) ||
            raw.contains("sign-in provider is disabled", ignoreCase = true) ->
            "Email-link sign-in isn't enabled on Firebase Console yet. Tap 'Continue with Google' above to sign in directly with your verified Gmail account."
        raw.contains("Recaptcha", ignoreCase = true) ||
            code == "ERROR_CAPTCHA_CHECK_FAILED" ||
            code == "ERROR_MISSING_CLIENT_IDENTIFIER" ->
            "Security verification couldn't complete for email links on this build. Use 'Continue with Google' above instead."
        else -> raw.ifBlank { "Unable to verify Gmail link. Tap 'Continue with Google' above instead." }
    }
}

@Composable
fun AuthScreen(
    incomingEmailLink: String? = null,
    externalStatusMessage: String? = null,
    onClearIncomingEmailLink: () -> Unit = {},
    onAuthenticated: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val reducedMotion = LocalReducedMotion.current
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember { mutableStateOf<String?>(null) }

    // Optional Gmail email-link verification states
    var showEmailCodeSection by remember { mutableStateOf(false) }
    var emailInput by remember { mutableStateOf("") }
    var emailLinkSentTo by remember { mutableStateOf<String?>(null) }
    var pastedEmailLink by remember { mutableStateOf("") }
    var emailCooldownSec by remember { mutableIntStateOf(0) }

    LaunchedEffect(context) {
        val savedPending = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            context.getSharedPreferences("masaken_session", Context.MODE_PRIVATE)
                .getString(OpsAuthPolicy.PREF_PENDING_EMAIL_LINK, "")
                .orEmpty()
        }
        if (emailInput.isBlank() && savedPending.isNotBlank()) {
            emailInput = savedPending
        }
    }

    LaunchedEffect(externalStatusMessage) {
        if (!externalStatusMessage.isNullOrBlank()) {
            errorMessage = externalStatusMessage
        }
    }

    LaunchedEffect(incomingEmailLink) {
        if (!incomingEmailLink.isNullOrBlank()) {
            showEmailCodeSection = true
            pastedEmailLink = incomingEmailLink
            val savedEmail = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                context.getSharedPreferences("masaken_session", Context.MODE_PRIVATE)
                    .getString(OpsAuthPolicy.PREF_PENDING_EMAIL_LINK, "")
                    .orEmpty()
                    .trim()
            }
            if (savedEmail.isNotBlank() && Firebase.auth.isSignInWithEmailLink(incomingEmailLink)) {
                isLoading = true
                errorMessage = null
                try {
                    Firebase.auth.signInWithEmailLink(savedEmail, incomingEmailLink).await()
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        context.getSharedPreferences("masaken_session", Context.MODE_PRIVATE)
                            .edit()
                            .remove(OpsAuthPolicy.PREF_PENDING_EMAIL_LINK)
                            .apply()
                    }
                    onClearIncomingEmailLink()
                    onAuthenticated()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errorMessage = formatGmailLinkError(e)
                } finally {
                    isLoading = false
                }
            } else {
                infoMessage = "Verification link detected. Confirm your Gmail address below and tap Complete Gmail Verification."
            }
        }
    }

    LaunchedEffect(emailCooldownSec) {
        if (emailCooldownSec > 0) {
            delay(1000L)
            emailCooldownSec -= 1
        }
    }

    val medallionFloat = 0f

    @SuppressLint("DiscouragedApi")
    fun launchGoogleCredentialFlow(useSavedAccountFilter: Boolean) {
        if (isLoading) return
        scope.launch {
            isLoading = true
            errorMessage = null
            infoMessage = null
            try {
                val webClientIdResId = context.resources.getIdentifier(
                    "default_web_client_id",
                    "string",
                    context.packageName
                )
                val webClientId = if (webClientIdResId != 0) {
                    context.getString(webClientIdResId).trim()
                } else {
                    ""
                }
                if (webClientId.isEmpty()) {
                    errorMessage = "Google Sign-In unavailable: local google-services.json not present in app/."
                    return@launch
                }

                val credentialOption = if (useSavedAccountFilter) {
                    GetGoogleIdOption.Builder()
                        .setFilterByAuthorizedAccounts(true)
                        .setServerClientId(webClientId)
                        .setAutoSelectEnabled(false)
                        .build()
                } else {
                    GetSignInWithGoogleOption.Builder(serverClientId = webClientId).build()
                }

                val request = GetCredentialRequest.Builder()
                    .addCredentialOption(credentialOption)
                    .build()

                val activityContext = context.findActivity() ?: context
                val credentialManager = CredentialManager.create(context)
                val response = credentialManager.getCredential(
                    context = activityContext,
                    request = request
                )
                val credential = response.credential
                if (credential is CustomCredential &&
                    credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                ) {
                    val googleCred = GoogleIdTokenCredential.createFrom(credential.data)
                    val firebaseCred = GoogleAuthProvider.getCredential(googleCred.idToken, null)
                    Firebase.auth.signInWithCredential(firebaseCred).await()
                    onAuthenticated()
                } else {
                    errorMessage = "Unsupported credential returned. Please choose a Google account."
                }
            } catch (_: GetCredentialCancellationException) {
                Log.w("Auth", "Google Sign-In flow cancelled or dismissed")
            } catch (_: NoCredentialException) {
                Log.w("Auth", "No matching saved Google credential found")
                errorMessage = if (useSavedAccountFilter) {
                    "No saved Google account found on this device. Tap Continue with Google instead."
                } else {
                    "No Google account is signed in on this device. Add your Gmail account in Android Settings and try again."
                }
            } catch (e: GetCredentialException) {
                Log.w("Auth", "Credential Manager error: ${e.type}")
                errorMessage = e.localizedMessage
                    ?: "Google Sign-In failed. Verify Google Play services and try again."
            } catch (e: FirebaseAuthException) {
                Log.e("Auth", "Firebase authentication rejected credential: ${e.errorCode}")
                errorMessage = e.localizedMessage ?: "Firebase authentication failed (${e.errorCode})."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("Auth", "Unexpected sign-in error: ${e.javaClass.simpleName}")
                errorMessage = e.localizedMessage ?: "Unable to complete authentication."
            } finally {
                isLoading = false
            }
        }
    }

    fun sendGmailVerificationLink() {
        if (isLoading || emailCooldownSec > 0) return
        val cleanEmail = GoogleWorkspaceService.sanitizeEmailAddress(emailInput)?.lowercase()
        if (cleanEmail == null) {
            errorMessage = "Enter a valid Gmail address before requesting a verification link."
            return
        }
        scope.launch {
            isLoading = true
            errorMessage = null
            infoMessage = null
            try {
                val actionCodeSettings = ActionCodeSettings.newBuilder()
                    .setUrl(OpsAuthPolicy.EMAIL_LINK_CONTINUE_URL)
                    .setHandleCodeInApp(true)
                    .setAndroidPackageName(context.packageName, true, null)
                    .build()
                Firebase.auth.sendSignInLinkToEmail(cleanEmail, actionCodeSettings).await()
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    context.getSharedPreferences("masaken_session", Context.MODE_PRIVATE)
                        .edit()
                        .putString(OpsAuthPolicy.PREF_PENDING_EMAIL_LINK, cleanEmail)
                        .apply()
                }
                emailLinkSentTo = cleanEmail
                emailCooldownSec = 30
                infoMessage = "Verification link sent to $cleanEmail. Open Gmail and tap the link to sign in."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorMessage = formatGmailLinkError(e)
            } finally {
                isLoading = false
            }
        }
    }

    fun completePastedEmailLinkSignIn() {
        if (isLoading) return
        val cleanEmail = GoogleWorkspaceService.sanitizeEmailAddress(emailInput)?.lowercase()
        val link = pastedEmailLink.trim()
        if (cleanEmail == null) {
            errorMessage = "Enter your Gmail address first."
            return
        }
        if (!Firebase.auth.isSignInWithEmailLink(link)) {
            errorMessage = "Paste the full verification link URL sent to your Gmail inbox."
            return
        }
        scope.launch {
            isLoading = true
            errorMessage = null
            try {
                Firebase.auth.signInWithEmailLink(cleanEmail, link).await()
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    context.getSharedPreferences("masaken_session", Context.MODE_PRIVATE)
                        .edit()
                        .remove(OpsAuthPolicy.PREF_PENDING_EMAIL_LINK)
                        .apply()
                }
                onClearIncomingEmailLink()
                onAuthenticated()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorMessage = formatGmailLinkError(e)
            } finally {
                isLoading = false
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(OpsObsidian)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 490.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            // Obsidian Architectural Hero Banner + Overlapping Gold/Cyan Key Medallion
            StaggeredMotionReveal(delayMillis = 0) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 28.dp)
                            .height(220.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .background(OpsSlate)
                    ) {
                        CachedDrawableBannerImage(
                            resId = R.drawable.img_masaken_night_hero_1796095603777,
                            contentDescription = "Masaken Mesaimeer obsidian architectural residence",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            OpsObsidian.copy(alpha = 0.28f),
                                            OpsObsidian.copy(alpha = 0.68f),
                                            OpsObsidian.copy(alpha = 0.96f)
                                        )
                                    )
                                )
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 18.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OpsStatusPill(
                                    label = "MASAKEN MESAIMEER",
                                    containerColor = OpsAmberDeep,
                                    contentColor = OpsAmber
                                )
                                OpsStatusPill(
                                    label = "QATAR PRIVATE OPS",
                                    containerColor = OpsCyanDeep,
                                    contentColor = OpsCyan
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "Masaken Mesaimeer",
                                    style = MaterialTheme.typography.displaySmall,
                                    color = OpsWhite,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "Keys · PM Visitors · Maintenance · Sports Courts",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OpsSteel,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }

                    // Overlapping Gold/Cyan Key Medallion
                    Surface(
                        shape = CircleShape,
                        color = OpsConsoleElevated,
                        border = BorderStroke(1.5.dp, OpsCyan),
                        shadowElevation = 0.dp,
                        modifier = Modifier.size(58.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(OpsAmberDeep.copy(alpha = 0.35f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Key,
                                contentDescription = "Masaken Mesaimeer Access Key",
                                tint = OpsAmber,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Animated Inline Error Banner
            AnimatedVisibility(
                visible = !errorMessage.isNullOrBlank(),
                enter = if (reducedMotion) fadeIn(snap()) else fadeIn(tween(180)) + expandVertically(),
                exit = if (reducedMotion) fadeOut(snap()) else fadeOut(tween(150)) + shrinkVertically()
            ) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = OpsCrimsonSurface),
                    border = BorderStroke(1.dp, OpsCrimsonBorder),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                        .testTag("auth_error_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ErrorOutline,
                            contentDescription = "Authentication error",
                            tint = OpsCrimson
                        )
                        Text(
                            text = errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = OpsCrimsonText
                        )
                    }
                }
            }

            // Animated Info Banner
            AnimatedVisibility(
                visible = !infoMessage.isNullOrBlank(),
                enter = if (reducedMotion) fadeIn(snap()) else fadeIn(tween(180)) + expandVertically(),
                exit = if (reducedMotion) fadeOut(snap()) else fadeOut(tween(150)) + shrinkVertically()
            ) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = OpsEmeraldDeep),
                    border = BorderStroke(1.dp, OpsEmerald.copy(alpha = 0.55f)),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                        .testTag("auth_info_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = "Verification notice",
                            tint = OpsEmerald
                        )
                        Text(
                            text = infoMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = OpsWhite
                        )
                    }
                }
            }

            // Primary Gmail-Only Auth Card
            StaggeredMotionReveal(delayMillis = 0) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = OpsConsole),
                    border = BorderStroke(1.dp, OpsCyan.copy(alpha = 0.35f)),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = OpsCyanDeep,
                                modifier = Modifier.size(42.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.AlternateEmail,
                                        contentDescription = null,
                                        tint = OpsCyan,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Column {
                                Text(
                                    text = "Authorized Gmail Access",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = OpsWhite
                                )
                                Text(
                                    text = "Sign in with your pre-approved Google / Gmail account.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OpsSteel
                                )
                            }
                        }

                        SpringButton(
                            onClick = { launchGoogleCredentialFlow(useSavedAccountFilter = false) },
                            enabled = !isLoading,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OpsCyan,
                                contentColor = OpsObsidian
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .minimumInteractiveComponentSize()
                                .testTag("google_signin_button")
                        ) {
                            if (isLoading && !showEmailCodeSection) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = OpsObsidian,
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(10.dp))
                                Text("Verifying Identity...", fontWeight = FontWeight.Bold)
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.AccountCircle,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Continue with Google", fontWeight = FontWeight.Bold)
                                Spacer(Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        SpringOutlinedButton(
                            onClick = { launchGoogleCredentialFlow(useSavedAccountFilter = true) },
                            enabled = !isLoading,
                            border = BorderStroke(1.dp, OpsBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .minimumInteractiveComponentSize()
                                .testTag("google_saved_account_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Key,
                                contentDescription = null,
                                tint = OpsCyan,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Quick Sign-In (Saved Account)",
                                color = OpsWhite,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        HorizontalDivider(color = OpsBorder)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.MarkEmailRead,
                                    contentDescription = null,
                                    tint = OpsAmber,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Verify Gmail via email link",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = OpsAmber
                                )
                            }
                            TextButton(
                                onClick = { showEmailCodeSection = !showEmailCodeSection },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("toggle_email_link_button")
                            ) {
                                Text(
                                    text = if (showEmailCodeSection) "Hide" else "Email Link",
                                    color = OpsCyan
                                )
                            }
                        }

                        AnimatedVisibility(visible = showEmailCodeSection) {
                            val cleanEmailPreview = remember(emailInput) {
                                GoogleWorkspaceService.sanitizeEmailAddress(emailInput)
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = emailInput,
                                    onValueChange = { emailInput = it },
                                    label = { Text("Authorized Gmail Address") },
                                    placeholder = { Text("staffmember@gmail.com") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                    isError = emailInput.isNotBlank() && cleanEmailPreview == null,
                                    supportingText = {
                                        if (emailInput.isNotBlank() && cleanEmailPreview == null) {
                                            Text("Enter a valid Gmail address.", color = OpsCrimsonText)
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("email_link_address_input")
                                )

                                SpringOutlinedButton(
                                    onClick = ::sendGmailVerificationLink,
                                    enabled = !isLoading && emailCooldownSec == 0 && cleanEmailPreview != null,
                                    border = BorderStroke(1.dp, OpsAmber.copy(alpha = 0.7f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                        .testTag("send_email_link_button")
                                ) {
                                    if (isLoading && showEmailCodeSection) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            color = OpsAmber,
                                            strokeWidth = 2.dp
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text("Sending Link...", color = OpsAmber)
                                    } else if (emailCooldownSec > 0) {
                                        Text("Resend Gmail Link in ${emailCooldownSec}s", color = OpsSteel)
                                    } else {
                                        Text("Send Verification Link to Gmail", color = OpsAmber, fontWeight = FontWeight.SemiBold)
                                    }
                                }

                                if (emailLinkSentTo != null || !incomingEmailLink.isNullOrBlank()) {
                                    OutlinedTextField(
                                        value = pastedEmailLink,
                                        onValueChange = { pastedEmailLink = it },
                                        label = { Text("Paste Gmail Verification Link (optional fallback)") },
                                        placeholder = { Text("https://...") },
                                        singleLine = true,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("paste_email_link_input")
                                    )
                                    if (pastedEmailLink.isNotBlank()) {
                                        SpringButton(
                                            onClick = ::completePastedEmailLinkSignIn,
                                            enabled = !isLoading,
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = OpsAmber,
                                                contentColor = OpsObsidian
                                            ),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .minimumInteractiveComponentSize()
                                                .testTag("verify_pasted_email_link_button")
                                        ) {
                                            Text("Complete Gmail Verification", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // Obsidian Private Access Notice
            StaggeredMotionReveal(delayMillis = 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TrustBadgeItem(
                        icon = Icons.Filled.Shield,
                        label = "Invite-Only Gmail List",
                        tint = OpsAmber
                    )
                    TrustBadgeItem(
                        icon = Icons.Filled.CloudDone,
                        label = "Encrypted Cloud Sync",
                        tint = OpsCyan
                    )
                }
            }
        }
    }
}

@Composable
private fun TrustBadgeItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(15.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = OpsSteel
        )
    }
}
