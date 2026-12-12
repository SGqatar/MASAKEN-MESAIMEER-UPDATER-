package com.example

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.SportsSoccer
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.OpsDateTime
import com.example.data.ai.AiModelConfig
import com.example.data.ai.configureAppCheck
import com.example.data.cloud.WorkspaceAccessStatus
import com.example.data.db.WorkOrderStage
import com.example.data.sync.IngestTarget
import com.example.notifications.OpsNotificationHelper
import com.example.security.AppLockManager
import com.example.security.SessionWipeManager
import com.example.ui.OpsViewModel
import com.example.ui.components.DailyDigestPreviewSheet
import com.example.ui.components.DriveDiffPreviewSheet
import com.example.ui.components.LocalDrawableBitmapCache
import com.example.ui.components.OpsStatusPill
import com.example.ui.components.RealTimeIngestSheet
import com.example.ui.components.SpringButton
import com.example.ui.components.SpringOutlinedButton
import com.example.ui.components.StaffAccessSheet
import com.example.ui.components.opsScreenEnterTransition
import com.example.ui.components.opsScreenExitTransition
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.KeyRegisterScreen
import com.example.ui.screens.ReportsScreen
import com.example.ui.screens.SportsBookingScreen
import com.example.ui.screens.VisitorsMaintenanceScreen
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.MasakenOpsTheme
import com.example.ui.theme.OpsAmber
import com.example.ui.theme.OpsBorder
import com.example.ui.theme.OpsCrimson
import com.example.ui.theme.OpsCyan
import com.example.ui.theme.OpsCyanDeep
import com.example.ui.theme.OpsObsidian
import com.example.ui.theme.OpsSlate
import com.example.ui.theme.OpsSteel
import com.example.ui.theme.OpsWhite
import com.example.ui.theme.OpsAmberDeep
import com.example.ui.theme.OpsConsole
import com.example.ui.theme.OpsCrimsonBorder
import com.example.ui.theme.OpsCrimsonSurface
import com.example.ui.theme.OpsCrimsonText
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

private tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}

const val ROUTE_DASHBOARD = "dashboard"
const val ROUTE_KEYS = "keys"
const val ROUTE_VISITORS = "visitors"
const val ROUTE_SPORTS = "sports"
const val ROUTE_REPORTS = "reports"

private data class OpsDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val opsDestinations = listOf(
    OpsDestination(ROUTE_KEYS, "Keys", Icons.Filled.Key, Icons.Outlined.Key),
    OpsDestination(ROUTE_VISITORS, "PM Log", Icons.Filled.Groups, Icons.Outlined.Groups),
    OpsDestination(ROUTE_DASHBOARD, "Home", Icons.Filled.Dashboard, Icons.Outlined.Dashboard),
    OpsDestination(ROUTE_SPORTS, "Sports", Icons.Filled.SportsSoccer, Icons.Outlined.SportsSoccer),
    OpsDestination(ROUTE_REPORTS, "Reports", Icons.Filled.Assessment, Icons.Outlined.Assessment)
)

class MainActivity : FragmentActivity() {
    private val latestNavTarget = MutableStateFlow<String?>(null)
    private val latestDeepLinkUrl = MutableStateFlow<String?>(null)
    private val latestDigestAction = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        // Prevent screenshots/recents thumbnails in release builds without blacking out debug streaming previews
        if (!BuildConfig.DEBUG) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
        }
        val launchIntent = intent
        latestNavTarget.value = intent?.getStringExtra(OpsNotificationHelper.EXTRA_NAV_TARGET)
        latestDeepLinkUrl.value = intent?.dataString
        latestDigestAction.value = intent?.getStringExtra(OpsNotificationHelper.EXTRA_DIGEST_ACTION)

        setContent {
            MasakenOpsTheme {
                val incomingNavTarget by latestNavTarget.collectAsStateWithLifecycle()
                val incomingLink by latestDeepLinkUrl.collectAsStateWithLifecycle()
                val incomingDigest by latestDigestAction.collectAsStateWithLifecycle()
                MasakenAuthGate(
                    appCheckIntent = launchIntent,
                    incomingNavTarget = incomingNavTarget,
                    onConsumeNavTarget = { latestNavTarget.value = null },
                    incomingDeepLinkUrl = incomingLink,
                    onConsumeDeepLinkUrl = { latestDeepLinkUrl.value = null },
                    incomingDigestAction = incomingDigest,
                    onConsumeDigestAction = { latestDigestAction.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(OpsNotificationHelper.EXTRA_NAV_TARGET)?.let {
            latestNavTarget.value = it
        }
        latestDeepLinkUrl.value = intent.dataString
        intent.getStringExtra(OpsNotificationHelper.EXTRA_DIGEST_ACTION)?.let {
            latestDigestAction.value = it
        }
    }
}

private sealed interface AuthBootstrapState {
    data object Loading : AuthBootstrapState
    data class MissingConfig(val detailMessage: String? = null) : AuthBootstrapState
    data class Ready(val auth: FirebaseAuth, val initialPreparedUid: String? = null) : AuthBootstrapState
}

@Composable
private fun MasakenAuthGate(
    appCheckIntent: Intent?,
    incomingNavTarget: String?,
    onConsumeNavTarget: () -> Unit,
    incomingDeepLinkUrl: String?,
    onConsumeDeepLinkUrl: () -> Unit,
    incomingDigestAction: String?,
    onConsumeDigestAction: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findFragmentActivity() }
    val app = remember(context) { context.applicationContext as MasakenOpsApp }
    var bootstrapRetryNonce by remember(app) { mutableStateOf(0) }
    var bootstrapState by remember(app) { mutableStateOf<AuthBootstrapState>(AuthBootstrapState.Loading) }

    LaunchedEffect(app, bootstrapRetryNonce) {
        bootstrapState = AuthBootstrapState.Loading
        bootstrapState = withContext(Dispatchers.IO) {
            try {
                app.getSharedPreferences("masaken_session", Context.MODE_PRIVATE)
                runCatching { ResourcesCompat.getFont(app, R.font.open_sans) }
                runCatching { OpsDateTime.todayIso() }
                AppLockManager.prewarm(app)
                configureAppCheck(app, appCheckIntent)
                if (app.ensureFirebaseInitialized()) {
                    val auth = app.firebaseAuth
                    val signedInUser = auth.currentUser
                    var preparedUid: String? = null
                    if (signedInUser == null) {
                        runCatching {
                            LocalDrawableBitmapCache.preload(R.drawable.img_masaken_night_hero_1796095603777, app)
                        }
                    } else {
                        runCatching {
                            val prevUid = SessionWipeManager.getLastActiveUid(app)
                            if (prevUid != null && prevUid != signedInUser.uid) {
                                app.googleWorkspaceService.clearCachedToken()
                                SessionWipeManager.wipeAllLocalSessionData(
                                    context = app,
                                    database = app.database,
                                    firestoreSync = app.firestoreSyncRepository,
                                    backupManager = app.backupRestoreManager,
                                    rtdbMirror = app.realtimeDbMirrorService,
                                    clearLastUid = false
                                )
                            }
                            SessionWipeManager.setLastActiveUid(app, signedInUser.uid)
                            app.database.openHelper.writableDatabase
                            app.repository.ensureSeeded()
                            app.firestore
                            app.firestoreSyncRepository
                            app.realtimeDbMirrorService
                            AppLockManager.canUseBiometricOrDeviceCredential(app)
                            preparedUid = signedInUser.uid
                        }.onFailure { err ->
                            Log.w("MasakenAuthGate", "Warmup warning for active session", err)
                        }
                    }
                    AuthBootstrapState.Ready(auth, initialPreparedUid = preparedUid)
                } else {
                    AuthBootstrapState.MissingConfig(
                        "Firebase configuration (app/google-services.json) is missing in this build. Complete Firebase setup to enable cloud sync and sign-in."
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.e("MasakenAuthGate", "Firebase bootstrap failed", t)
                AuthBootstrapState.MissingConfig(
                    t.localizedMessage?.takeIf { it.isNotBlank() }
                        ?: "Unable to initialize Firebase services. Please retry or verify Firebase setup."
                )
            }
        }
    }

    when (val state = bootstrapState) {
        AuthBootstrapState.Loading -> {
            var showSpinner by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                delay(350L)
                showSpinner = true
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(OpsObsidian),
                contentAlignment = Alignment.Center
            ) {
                if (showSpinner) {
                    CircularProgressIndicator(color = OpsCyan)
                }
            }
            return
        }
        is AuthBootstrapState.MissingConfig -> {
            Surface(modifier = Modifier.fillMaxSize(), color = OpsObsidian) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = OpsConsole),
                        border = androidx.compose.foundation.BorderStroke(1.dp, OpsBorder),
                        modifier = Modifier.widthIn(max = 440.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Shield,
                                contentDescription = "Firebase configuration missing",
                                tint = OpsAmber,
                                modifier = Modifier.size(44.dp)
                            )
                            Text(
                                text = "Firebase Setup Required",
                                style = MaterialTheme.typography.titleLarge,
                                color = OpsWhite,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = state.detailMessage
                                    ?: "Firebase configuration (app/google-services.json) is missing in this build. Complete Firebase setup to enable cloud sync and sign-in.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = OpsSteel,
                                textAlign = TextAlign.Center
                            )
                            SpringButton(
                                onClick = { bootstrapRetryNonce += 1 },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = OpsCyan,
                                    contentColor = OpsObsidian
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("firebase_retry_init_button")
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Retry Initialization", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
            return
        }
        is AuthBootstrapState.Ready -> Unit
    }

    val readyState = bootstrapState as AuthBootstrapState.Ready
    val auth = readyState.auth
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    var currentUser by remember(auth) { mutableStateOf(auth.currentUser) }
    val isLocked by AppLockManager.isLocked.collectAsStateWithLifecycle()
    val lockMessage by AppLockManager.lastLockMessage.collectAsStateWithLifecycle()

    DisposableEffect(auth) {
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            currentUser = firebaseAuth.currentUser
        }
        auth.addAuthStateListener(listener)
        onDispose {
            auth.removeAuthStateListener(listener)
        }
    }

    DisposableEffect(lifecycleOwner, context, auth) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> AppLockManager.onAppBackgrounded(context)
                Lifecycle.Event.ON_START -> AppLockManager.onAppForegrounded(context, auth.currentUser != null)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val performSignOut: () -> Unit = {
        scope.launch {
            withContext(NonCancellable) {
                AppLockManager.resetOnSignOut(context)
                app.googleWorkspaceService.clearCachedToken()
                app.firestoreSyncRepository.detachListeners()
                try {
                    CredentialManager.create(context)
                        .clearCredentialState(ClearCredentialStateRequest())
                } catch (e: Exception) {
                    Log.w("Auth", "Clear credential state skipped", e)
                }
                SessionWipeManager.wipeAllLocalSessionData(
                    context = context,
                    database = app.database,
                    firestoreSync = app.firestoreSyncRepository,
                    backupManager = app.backupRestoreManager,
                    rtdbMirror = app.realtimeDbMirrorService,
                    clearLastUid = true
                )
                Firebase.auth.signOut()
            }
        }
    }

    val user = currentUser
    val verifiedEmailLink = remember(incomingDeepLinkUrl, auth) {
        val raw = incomingDeepLinkUrl?.trim().orEmpty()
        if (raw.isNotEmpty() && auth.isSignInWithEmailLink(raw)) raw else null
    }
    if (user == null) {
        AuthScreen(
            incomingEmailLink = verifiedEmailLink,
            onClearIncomingEmailLink = onConsumeDeepLinkUrl
        )
    } else {
        var uidPrepared by remember(user.uid) { mutableStateOf(readyState.initialPreparedUid == user.uid) }
        LaunchedEffect(user.uid) {
            if (!uidPrepared) {
                withContext(Dispatchers.IO) {
                    try {
                        val prevUid = SessionWipeManager.getLastActiveUid(context)
                        if (prevUid != null && prevUid != user.uid) {
                            app.googleWorkspaceService.clearCachedToken()
                            SessionWipeManager.wipeAllLocalSessionData(
                                context = context,
                                database = app.database,
                                firestoreSync = app.firestoreSyncRepository,
                                backupManager = app.backupRestoreManager,
                                rtdbMirror = app.realtimeDbMirrorService,
                                clearLastUid = false
                            )
                        }
                        SessionWipeManager.setLastActiveUid(context, user.uid)
                        app.database.openHelper.writableDatabase
                        app.repository.ensureSeeded()
                        app.firestore
                        app.firestoreSyncRepository
                        app.realtimeDbMirrorService
                        AppLockManager.canUseBiometricOrDeviceCredential(app)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        Log.e("MasakenAuthGate", "Session preparation warning for active user", t)
                    }
                }
                uidPrepared = true
            }
            launch { AiModelConfig.refreshAsync() }
        }

        if (!uidPrepared) {
            var showSessionSpinner by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                delay(350L)
                showSessionSpinner = true
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(OpsObsidian),
                contentAlignment = Alignment.Center
            ) {
                if (showSessionSpinner) {
                    CircularProgressIndicator(color = OpsCyan)
                }
            }
        } else {
            key(user.uid) {
                val opsViewModel: OpsViewModel = viewModel(key = user.uid)
                val accessStatus by opsViewModel.accessStatus.collectAsStateWithLifecycle()
                val isOwnerAdmin by opsViewModel.isOwnerAdmin.collectAsStateWithLifecycle()
                val isAdminBusy by opsViewModel.isAdminActionBusy.collectAsStateWithLifecycle()
                var showStaffAccessSheet by remember { mutableStateOf(false) }

                val operatorEmail = remember(user) {
                    user.email?.takeIf { it.isNotBlank() }
                        ?: user.providerData.firstNotNullOfOrNull { it.email?.takeIf { e -> e.isNotBlank() } }
                        ?: ""
                }
                val operatorLabel = remember(user, operatorEmail) {
                    user.displayName?.takeIf { it.isNotBlank() }
                        ?: operatorEmail.takeIf { it.isNotBlank() }
                        ?: "Authenticated Operator"
                }

                when (val access = accessStatus) {
                    WorkspaceAccessStatus.Checking -> {
                        var showCheckingProgress by remember { mutableStateOf(false) }
                        LaunchedEffect(Unit) {
                            delay(350L)
                            showCheckingProgress = true
                        }
                        Surface(modifier = Modifier.fillMaxSize(), color = OpsObsidian) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .windowInsetsPadding(WindowInsets.safeDrawing)
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    if (showCheckingProgress) {
                                        LinearProgressIndicator(
                                            modifier = Modifier.width(180.dp),
                                            color = OpsAmber,
                                            trackColor = OpsBorder
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .width(180.dp)
                                                .height(4.dp)
                                                .background(OpsBorder)
                                        )
                                    }
                                    Text(
                                        text = "Verifying Masaken Mesaimeer Access...",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = OpsWhite,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = if (operatorEmail.isNotBlank() && !operatorEmail.equals(operatorLabel, ignoreCase = true)) {
                                            "$operatorLabel ($operatorEmail)"
                                        } else {
                                            operatorLabel
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = OpsSteel,
                                        textAlign = TextAlign.Center
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        SpringButton(
                                            onClick = opsViewModel::retryWorkspaceAccess,
                                            colors = ButtonDefaults.buttonColors(containerColor = OpsCyan, contentColor = OpsObsidian),
                                            modifier = Modifier.testTag("retry_workspace_access_button")
                                        ) {
                                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Retry Verification", fontWeight = FontWeight.Bold)
                                        }
                                        SpringOutlinedButton(
                                            onClick = performSignOut,
                                            border = androidx.compose.foundation.BorderStroke(1.dp, OpsBorder)
                                        ) {
                                            Text("Sign Out", color = OpsWhite)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    is WorkspaceAccessStatus.AccessDenied -> {
                        AccessRestrictedScreen(
                            identifier = access.identifier.ifBlank { operatorLabel },
                            reason = access.reason,
                            onRetry = opsViewModel::retryWorkspaceAccess,
                            onSignOut = performSignOut
                        )
                    }

                    is WorkspaceAccessStatus.Authorized -> {
                        Box(modifier = Modifier.fillMaxSize()) {
                            MasakenOpsRoot(
                                incomingNavTarget = incomingNavTarget,
                                onConsumeNavTarget = onConsumeNavTarget,
                                incomingDigestAction = incomingDigestAction,
                                onConsumeDigestAction = onConsumeDigestAction,
                                operatorLabel = operatorLabel,
                                operatorEmail = operatorEmail,
                                isOwnerAdmin = isOwnerAdmin,
                                onOpenAdminAccess = { if (isOwnerAdmin) showStaffAccessSheet = true },
                                opsViewModel = opsViewModel,
                                onLockApp = { AppLockManager.lockNow(context) },
                                onSignOut = performSignOut
                            )

                            if (isOwnerAdmin && showStaffAccessSheet) {
                                val allowedStaffList by opsViewModel.allowedStaffList.collectAsStateWithLifecycle()
                                val workspaceMembersList by opsViewModel.workspaceMembersList.collectAsStateWithLifecycle()
                                val auditLogs by opsViewModel.auditLogs.collectAsStateWithLifecycle()
                                StaffAccessSheet(
                                    allowedStaff = allowedStaffList,
                                    members = workspaceMembersList,
                                    auditLogs = auditLogs,
                                    isBusy = isAdminBusy,
                                    onUpsertStaff = opsViewModel::upsertAllowedStaff,
                                    onRemoveStaff = opsViewModel::removeAllowedStaff,
                                    onUpdateMemberRoleOrRevoke = opsViewModel::updateMemberRoleOrRevoke,
                                    onRefreshCloudSync = opsViewModel::triggerManualCloudSync,
                                    onDismiss = { showStaffAccessSheet = false }
                                )
                            }

                            if (isLocked) {
                                var hasDeviceLock by remember { mutableStateOf(false) }
                                var isVerifyingGoogle by remember { mutableStateOf(false) }
                                val supportsGoogleUnlock = operatorEmail.isNotBlank()

                                DisposableEffect(lifecycleOwner, context) {
                                    val observer = LifecycleEventObserver { _, event ->
                                        if (event == Lifecycle.Event.ON_RESUME) {
                                            scope.launch(Dispatchers.IO) {
                                                val lockAvail = AppLockManager.canUseBiometricOrDeviceCredential(context)
                                                withContext(Dispatchers.Main) {
                                                    hasDeviceLock = lockAvail
                                                }
                                            }
                                        }
                                    }
                                    lifecycleOwner.lifecycle.addObserver(observer)
                                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                                }

                                val deviceCredentialLauncher = rememberLauncherForActivityResult(
                                    contract = ActivityResultContracts.StartActivityForResult()
                                ) { result ->
                                    if (result.resultCode == Activity.RESULT_OK) {
                                        AppLockManager.markUnlocked(context)
                                    } else {
                                        AppLockManager.setLockMessage("Device PIN verification canceled. Try again.")
                                    }
                                }

                                fun launchBiometricOrPin() {
                                    val targetActivity = activity
                                    if (targetActivity != null) {
                                        AppLockManager.promptUnlock(
                                            activity = targetActivity,
                                            onLaunchDeviceCredentialIntent = { intent ->
                                                deviceCredentialLauncher.launch(intent)
                                            }
                                        )
                                    } else {
                                        AppLockManager.setLockMessage("Unable to attach biometric dialog to activity.")
                                    }
                                }

                                @SuppressLint("DiscouragedApi")
                                fun verifyWithGoogleToUnlock() {
                                    if (isVerifyingGoogle) return
                                    scope.launch {
                                        isVerifyingGoogle = true
                                        AppLockManager.setLockMessage(null)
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
                                                AppLockManager.setLockMessage("Google verification unavailable: missing local google-services.json.")
                                                return@launch
                                            }
                                            val option = GetSignInWithGoogleOption.Builder(serverClientId = webClientId).build()
                                            val request = GetCredentialRequest.Builder()
                                                .addCredentialOption(option)
                                                .build()
                                            val hostActivity = activity ?: context
                                            val response = CredentialManager.create(context).getCredential(
                                                context = hostActivity,
                                                request = request
                                            )
                                            val cred = response.credential
                                            if (cred is CustomCredential &&
                                                cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                                            ) {
                                                val googleCred = GoogleIdTokenCredential.createFrom(cred.data)
                                                val expectedEmail = operatorEmail.trim()
                                                val returnedEmail = googleCred.id.trim()
                                                if (expectedEmail.isNotBlank() &&
                                                    !returnedEmail.equals(expectedEmail, ignoreCase = true)
                                                ) {
                                                    AppLockManager.setLockMessage(
                                                        "Selected Google account ($returnedEmail) does not match signed-in operator ($expectedEmail)."
                                                    )
                                                    return@launch
                                                }
                                                val firebaseCred = GoogleAuthProvider.getCredential(googleCred.idToken, null)
                                                user.reauthenticate(firebaseCred).await()
                                                AppLockManager.markUnlocked(context)
                                            } else {
                                                AppLockManager.setLockMessage("Unsupported credential selected. Choose your Google account.")
                                            }
                                        } catch (_: GetCredentialCancellationException) {
                                            AppLockManager.setLockMessage("Google verification canceled.")
                                        } catch (_: NoCredentialException) {
                                            AppLockManager.setLockMessage("No Google account found on device. Add your account in Settings or sign out.")
                                        } catch (e: GetCredentialException) {
                                            AppLockManager.setLockMessage(
                                                e.localizedMessage ?: "Google verification failed. Please retry."
                                            )
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            AppLockManager.setLockMessage(
                                                e.localizedMessage ?: "Unable to verify Google account."
                                            )
                                        } finally {
                                            isVerifyingGoogle = false
                                        }
                                    }
                                }

                                var autoPrompted by remember { mutableStateOf(false) }
                                LaunchedEffect(isLocked, activity, lifecycleOwner) {
                                    val lockAvail = withContext(Dispatchers.IO) {
                                        AppLockManager.canUseBiometricOrDeviceCredential(context)
                                    }
                                    hasDeviceLock = lockAvail
                                    if (!autoPrompted && activity != null && lockAvail) {
                                        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                                            if (!autoPrompted) {
                                                // Let initial window SurfaceSyncGroup complete rendered frames before attaching BiometricPrompt dialog
                                                withFrameNanos { }
                                                withFrameNanos { }
                                                delay(650L)
                                                autoPrompted = true
                                                launchBiometricOrPin()
                                            }
                                        }
                                    }
                                }

                                AppLockOverlay(
                                    operatorLabel = operatorLabel,
                                    message = lockMessage,
                                    hasDeviceLock = hasDeviceLock,
                                    supportsGoogleUnlock = supportsGoogleUnlock,
                                    isVerifyingGoogle = isVerifyingGoogle,
                                    onUnlockClick = ::launchBiometricOrPin,
                                    onVerifyGoogleClick = ::verifyWithGoogleToUnlock,
                                    onOpenSecuritySettingsClick = {
                                        val intent = Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        runCatching { context.startActivity(intent) }.onFailure {
                                            AppLockManager.setLockMessage("Open Android Settings -> Security to set a PIN or biometric.")
                                        }
                                    },
                                    onSignOutClick = performSignOut
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccessRestrictedScreen(
    identifier: String,
    reason: String,
    onRetry: () -> Unit,
    onSignOut: () -> Unit
) {
    Surface(
        color = OpsObsidian,
        modifier = Modifier
            .fillMaxSize()
            .testTag("access_restricted_screen")
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = OpsConsole),
                border = androidx.compose.foundation.BorderStroke(1.dp, OpsCrimsonBorder),
                modifier = Modifier.widthIn(max = 460.dp)
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Shield,
                        contentDescription = "Access restricted",
                        tint = OpsCrimson,
                        modifier = Modifier.size(52.dp)
                    )
                    OpsStatusPill(
                        label = "ACCESS RESTRICTED",
                        containerColor = OpsCrimsonSurface,
                        contentColor = OpsCrimsonText
                    )
                    Text(
                        text = "Private Workspace",
                        style = MaterialTheme.typography.headlineSmall,
                        color = OpsWhite,
                        textAlign = TextAlign.Center
                    )
                    if (identifier.isNotBlank()) {
                        OpsStatusPill(
                            label = identifier,
                            containerColor = OpsAmberDeep,
                            contentColor = OpsAmber
                        )
                    }
                    Text(
                        text = reason,
                        style = MaterialTheme.typography.bodyMedium,
                        color = OpsCrimsonText,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "Authorized owners: mukuriac1@gmail.com or charlesmacharia9999@gmail.com must add your Gmail address before you can sign in.",
                        style = MaterialTheme.typography.bodySmall,
                        color = OpsSteel,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    SpringButton(
                        onClick = onRetry,
                        colors = ButtonDefaults.buttonColors(containerColor = OpsCyan, contentColor = OpsObsidian),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("access_restricted_retry_button")
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Retry Access Check", fontWeight = FontWeight.Bold)
                    }
                    SpringOutlinedButton(
                        onClick = onSignOut,
                        border = androidx.compose.foundation.BorderStroke(1.dp, OpsBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("access_restricted_signout_button")
                    ) {
                        Text("Sign Out & Switch Account", color = OpsWhite)
                    }
                }
            }
        }
    }
}

@Composable
private fun AppLockOverlay(
    operatorLabel: String,
    message: String?,
    hasDeviceLock: Boolean,
    supportsGoogleUnlock: Boolean,
    isVerifyingGoogle: Boolean,
    onUnlockClick: () -> Unit,
    onVerifyGoogleClick: () -> Unit,
    onOpenSecuritySettingsClick: () -> Unit,
    onSignOutClick: () -> Unit
) {
    Surface(
        color = OpsObsidian.copy(alpha = 0.98f),
        modifier = Modifier
            .fillMaxSize()
            .testTag("app_lock_overlay")
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.widthIn(max = 420.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = "App locked",
                    tint = OpsAmber,
                    modifier = Modifier.size(56.dp)
                )
                Text(
                    text = "Masaken Mesaimeer Locked",
                    style = MaterialTheme.typography.headlineSmall,
                    color = OpsWhite,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Verify identity for $operatorLabel to resume access to operational logs.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = OpsSteel,
                    textAlign = TextAlign.Center
                )
                if (!message.isNullOrBlank()) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = OpsAmber,
                        textAlign = TextAlign.Center
                    )
                }
                Spacer(Modifier.height(4.dp))
                if (hasDeviceLock) {
                    SpringButton(
                        onClick = onUnlockClick,
                        enabled = !isVerifyingGoogle,
                        colors = ButtonDefaults.buttonColors(containerColor = OpsCyan, contentColor = OpsObsidian),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("app_lock_unlock_button")
                    ) {
                        Text("Unlock with Biometric / PIN")
                    }
                    if (supportsGoogleUnlock) {
                        SpringOutlinedButton(
                            onClick = onVerifyGoogleClick,
                            enabled = !isVerifyingGoogle,
                            border = androidx.compose.foundation.BorderStroke(1.dp, OpsBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("app_lock_verify_google_button")
                        ) {
                            if (isVerifyingGoogle) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), color = OpsCyan, strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Verifying...", color = OpsWhite)
                            } else {
                                Text("Verify with Google Instead", color = OpsWhite)
                            }
                        }
                    }
                } else {
                    if (supportsGoogleUnlock) {
                        SpringButton(
                            onClick = onVerifyGoogleClick,
                            enabled = !isVerifyingGoogle,
                            colors = ButtonDefaults.buttonColors(containerColor = OpsCyan, contentColor = OpsObsidian),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("app_lock_verify_google_button")
                        ) {
                            if (isVerifyingGoogle) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), color = OpsObsidian, strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Verifying Google Account...")
                            } else {
                                Text("Verify with Google to Unlock")
                            }
                        }
                    }
                    SpringOutlinedButton(
                        onClick = onOpenSecuritySettingsClick,
                        enabled = !isVerifyingGoogle,
                        border = androidx.compose.foundation.BorderStroke(1.dp, OpsBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("app_lock_settings_button")
                    ) {
                        Text("Set Device PIN / Biometric in Settings", color = OpsWhite)
                    }
                }
                SpringOutlinedButton(
                    onClick = onSignOutClick,
                    enabled = !isVerifyingGoogle,
                    border = androidx.compose.foundation.BorderStroke(1.dp, OpsBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("app_lock_signout_button")
                ) {
                    Text("Sign Out", color = OpsWhite)
                }
            }
        }
    }
}

@Composable
private fun MasakenOpsRoot(
    incomingNavTarget: String?,
    onConsumeNavTarget: () -> Unit,
    incomingDigestAction: String?,
    onConsumeDigestAction: () -> Unit,
    operatorLabel: String,
    operatorEmail: String,
    isOwnerAdmin: Boolean,
    onOpenAdminAccess: () -> Unit,
    opsViewModel: OpsViewModel,
    onLockApp: () -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findFragmentActivity() ?: (context as? Activity) }
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val unreturnedCount by opsViewModel.currentMonthUnreturnedCount.collectAsStateWithLifecycle()
    val lastPreImportSnapshotPath by opsViewModel.lastPreImportSnapshotPath.collectAsStateWithLifecycle()
    val ingestState by opsViewModel.ingestState.collectAsStateWithLifecycle()
    val driveDiffPreview by opsViewModel.driveDiffPreview.collectAsStateWithLifecycle()
    val dailyDigestPreview by opsViewModel.dailyDigestPreview.collectAsStateWithLifecycle()
    val digestConfig by opsViewModel.digestConfig.collectAsStateWithLifecycle()
    val isGeneratingReport by opsViewModel.isGeneratingReport.collectAsStateWithLifecycle()
    val canEditRecords by opsViewModel.canEditRecords.collectAsStateWithLifecycle()

    var ingestSheetTarget by remember { mutableStateOf<IngestTarget?>(null) }
    var pendingVisitorsTab by remember { mutableIntStateOf(0) }

    var hasNotifPermission by remember {
        mutableStateOf(OpsNotificationHelper.hasNotificationPermission(context))
    }
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPermission = granted
    }

    val workspaceAuthLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (activity != null) {
            opsViewModel.onWorkspaceAuthResolutionResult(activity, result.data)
        }
    }

    var pendingCsvTarget by remember { mutableStateOf("keys") }

    val exportXlsxLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    ) { uri ->
        uri?.let { opsViewModel.exportXlsx(it) }
    }

    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        uri?.let { opsViewModel.exportCsv(it, pendingCsvTarget) }
    }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri?.let { opsViewModel.exportJsonBackup(it) }
    }

    LaunchedEffect(Unit) {
        opsViewModel.events.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    LaunchedEffect(Unit) {
        opsViewModel.softDeleteUndoEvent.collect { token ->
            val res = snackbarHostState.showSnackbar(
                message = "Deleted ${token.displayLabel}",
                actionLabel = "Undo",
                duration = SnackbarDuration.Long
            )
            if (res == SnackbarResult.ActionPerformed) {
                opsViewModel.restoreSoftDeleted(token)
            }
        }
    }

    LaunchedEffect(Unit) {
        opsViewModel.workspaceAuthLauncherRequest.collect { request ->
            runCatching {
                workspaceAuthLauncher.launch(request)
            }.onFailure { err ->
                opsViewModel.onWorkspaceAuthLaunchError(
                    err.localizedMessage ?: "Could not open Google Drive authorization prompt."
                )
            }
        }
    }

    LaunchedEffect(incomingNavTarget) {
        val target = incomingNavTarget
        if (target != null) {
            if (target in listOf(ROUTE_DASHBOARD, ROUTE_KEYS, ROUTE_VISITORS, ROUTE_SPORTS, ROUTE_REPORTS)) {
                navController.navigate(target) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
            }
            onConsumeNavTarget()
        }
    }

    LaunchedEffect(incomingDigestAction) {
        if (incomingDigestAction == "send_digest") {
            navController.navigate(ROUTE_REPORTS) {
                launchSingleTop = true
            }
            opsViewModel.consumeDigestNotificationTrigger()
            onConsumeDigestAction()
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: ROUTE_DASHBOARD

    fun navigateTo(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(OpsObsidian)
    ) {
        val isWideScreen = maxWidth >= 600.dp
        Row(modifier = Modifier.fillMaxSize()) {
            if (isWideScreen) {
                NavigationRail(
                    containerColor = OpsSlate,
                    modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.exclude(WindowInsets.ime))
                ) {
                    opsDestinations.forEach { dest ->
                        val selected = currentRoute == dest.route
                        NavigationRailItem(
                            selected = selected,
                            onClick = {
                                if (dest.route == ROUTE_VISITORS) pendingVisitorsTab = 0
                                navigateTo(dest.route)
                            },
                            icon = {
                                NavIconWithOptionalBadge(dest, selected, unreturnedCount)
                            },
                            label = { Text(dest.label) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = OpsCyan,
                                selectedTextColor = OpsCyan,
                                indicatorColor = OpsCyanDeep,
                                unselectedIconColor = OpsSteel,
                                unselectedTextColor = OpsSteel
                            ),
                            modifier = Modifier.testTag("nav_${dest.route}")
                        )
                    }
                }
            }

            Scaffold(
                modifier = Modifier.weight(1f),
                containerColor = OpsObsidian,
                contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime),
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                bottomBar = {
                    if (!isWideScreen) {
                        NavigationBar(
                            containerColor = OpsSlate,
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            opsDestinations.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        if (dest.route == ROUTE_VISITORS) pendingVisitorsTab = 0
                                        navigateTo(dest.route)
                                    },
                                    icon = {
                                        NavIconWithOptionalBadge(dest, selected, unreturnedCount)
                                    },
                                    label = { Text(dest.label) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = OpsCyan,
                                        selectedTextColor = OpsCyan,
                                        indicatorColor = OpsCyanDeep,
                                        unselectedIconColor = OpsSteel,
                                        unselectedTextColor = OpsSteel
                                    ),
                                    modifier = Modifier.testTag("nav_${dest.route}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    val reducedMotion = LocalReducedMotion.current
                    fun routeIndex(route: String?): Int {
                        val idx = opsDestinations.indexOfFirst { it.route == route }
                        return if (idx >= 0) idx else 0
                    }

                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_DASHBOARD,
                        enterTransition = {
                            val forward = routeIndex(targetState.destination.route) >= routeIndex(initialState.destination.route)
                            opsScreenEnterTransition(forward = forward, reducedMotion = reducedMotion)
                        },
                        exitTransition = {
                            val forward = routeIndex(targetState.destination.route) >= routeIndex(initialState.destination.route)
                            opsScreenExitTransition(forward = forward, reducedMotion = reducedMotion)
                        },
                        popEnterTransition = {
                            val forward = routeIndex(targetState.destination.route) >= routeIndex(initialState.destination.route)
                            opsScreenEnterTransition(forward = forward, reducedMotion = reducedMotion)
                        },
                        popExitTransition = {
                            val forward = routeIndex(targetState.destination.route) >= routeIndex(initialState.destination.route)
                            opsScreenExitTransition(forward = forward, reducedMotion = reducedMotion)
                        }
                    ) {
                        composable(ROUTE_DASHBOARD) {
                            DashboardRoute(
                                opsViewModel = opsViewModel,
                                operatorLabel = operatorLabel,
                                isOwnerAdmin = isOwnerAdmin,
                                canEditRecords = canEditRecords,
                                activity = activity,
                                onOpenAdminAccess = onOpenAdminAccess,
                                hasNotifPermission = hasNotifPermission,
                                onRequestNotificationPermission = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                },
                                onNavigateToKeys = { navigateTo(ROUTE_KEYS) },
                                onNavigateToVisitors = { navigateTo(ROUTE_VISITORS) },
                                onNavigateToSports = { navigateTo(ROUTE_SPORTS) },
                                onNavigateToReports = { navigateTo(ROUTE_REPORTS) },
                                onOpenLiveIngest = {
                                    if (canEditRecords) {
                                        opsViewModel.resetIngestState()
                                        ingestSheetTarget = IngestTarget.AUTO
                                    }
                                },
                                onExportXlsx = {
                                    exportXlsxLauncher.launch("Masaken_Mesaimeer_Workbooks.xlsx")
                                },
                                onExportJson = {
                                    exportJsonLauncher.launch("masaken_mesaimeer_backup.json")
                                },
                                onLockApp = onLockApp,
                                onSignOut = onSignOut
                            )
                        }

                        composable(ROUTE_KEYS) {
                            KeyRegisterRoute(
                                opsViewModel = opsViewModel,
                                operatorLabel = operatorLabel,
                                canDeleteRecords = isOwnerAdmin,
                                canEditRecords = canEditRecords,
                                onOpenLiveIngest = {
                                    if (canEditRecords) {
                                        opsViewModel.resetIngestState()
                                        ingestSheetTarget = IngestTarget.KEYS
                                    }
                                },
                                onOpenSpareKeysIngest = {
                                    if (canEditRecords) {
                                        opsViewModel.resetIngestState()
                                        ingestSheetTarget = IngestTarget.SPARE_KEYS
                                    }
                                },
                                onOpenKahramaaIngest = {
                                    if (canEditRecords) {
                                        opsViewModel.resetIngestState()
                                        ingestSheetTarget = IngestTarget.KAHRAMAA
                                    }
                                },
                                onExportCsv = {
                                    pendingCsvTarget = "keys"
                                    exportCsvLauncher.launch("WSF-PMD-F-07_Key_Register.csv")
                                },
                                onExportKahramaaCsv = {
                                    pendingCsvTarget = "kahramaa"
                                    exportCsvLauncher.launch("Kahramaa_Accounts_${OpsDateTime.currentYear()}.csv")
                                },
                                onOpenWorkOrdersTab = { woNumber ->
                                    opsViewModel.setWorkOrderQuery(woNumber)
                                    opsViewModel.setWorkOrderStageFilter(WorkOrderStage.ALL)
                                    pendingVisitorsTab = 2
                                    navigateTo(ROUTE_VISITORS)
                                }
                            )
                        }

                        composable(ROUTE_VISITORS) {
                            VisitorsMaintenanceRoute(
                                opsViewModel = opsViewModel,
                                canDeleteRecords = isOwnerAdmin,
                                canEditRecords = canEditRecords,
                                initialTab = pendingVisitorsTab,
                                onOpenLiveIngest = { target ->
                                    if (canEditRecords) {
                                        opsViewModel.resetIngestState()
                                        ingestSheetTarget = target
                                    }
                                },
                                onExportVisitorsCsv = {
                                    pendingCsvTarget = "visitors"
                                    exportCsvLauncher.launch("PM_Visitors_${OpsDateTime.currentYear()}.csv")
                                },
                                onExportMaintenanceCsv = {
                                    pendingCsvTarget = "maintenance"
                                    exportCsvLauncher.launch("Maintenance_Request_Log_${OpsDateTime.currentYear()}.csv")
                                },
                                onExportWorkOrdersCsv = {
                                    pendingCsvTarget = "work_orders"
                                    exportCsvLauncher.launch("Masaken_Mesaimeer_Work_Orders_${OpsDateTime.currentYear()}.csv")
                                }
                            )
                        }

                        composable(ROUTE_SPORTS) {
                            SportsBookingRoute(
                                opsViewModel = opsViewModel,
                                canDeleteRecords = isOwnerAdmin,
                                canEditRecords = canEditRecords,
                                onOpenLiveIngest = {
                                    if (canEditRecords) {
                                        opsViewModel.resetIngestState()
                                        ingestSheetTarget = IngestTarget.SPORTS
                                    }
                                },
                                onExportCsv = {
                                    pendingCsvTarget = "sports"
                                    exportCsvLauncher.launch("Padel_Football_${OpsDateTime.currentMonthLabel().replace(' ', '_')}.csv")
                                }
                            )
                        }

                        composable(ROUTE_REPORTS) {
                            ReportsRoute(
                                opsViewModel = opsViewModel,
                                operatorLabel = operatorLabel,
                                operatorEmail = operatorEmail,
                                isOwnerAdmin = isOwnerAdmin,
                                canEditRecords = canEditRecords,
                                activity = activity,
                                onOpenAdminAccess = onOpenAdminAccess,
                                onLockApp = onLockApp,
                                onSignOut = onSignOut,
                                onUploadBacklogXlsx = { target ->
                                    if (canEditRecords) {
                                        opsViewModel.resetIngestState()
                                        ingestSheetTarget = target
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (canEditRecords) {
        ingestSheetTarget?.let { target ->
            RealTimeIngestSheet(
                initialTarget = target,
                ingestState = ingestState,
                lastPreImportSnapshotPath = lastPreImportSnapshotPath,
                onPreviewFile = opsViewModel::previewWorkbookFile,
                onOverrideSheetTarget = opsViewModel::overrideIngestSheetTarget,
                onSavePickedPhoto = opsViewModel::savePickedBookingPhoto,
                onExtractFromPhoto = opsViewModel::extractIngestFromPhoto,
                onCreateOfflineDraft = opsViewModel::createOfflineDraftFromNote,
                onCommitBundle = { bundle, sourceLabel ->
                    opsViewModel.commitIngestPreview(bundle, sourceLabel)
                },
                onRollbackLastImport = opsViewModel::rollbackLastImport,
                onReset = opsViewModel::resetIngestState,
                onDismiss = { ingestSheetTarget = null }
            )
        }
    }

    if (isOwnerAdmin) {
        driveDiffPreview?.let { diffState ->
            DriveDiffPreviewSheet(
                state = diffState,
                isBusy = isGeneratingReport,
                onConfirmApply = {
                    activity?.let { opsViewModel.confirmDriveDiffPreview(it) }
                },
                onDismiss = opsViewModel::dismissDriveDiffPreview,
                onApplyAppOnly = opsViewModel::applyDriveDiffToAppOnly
            )
        }
    }

    dailyDigestPreview?.let { report ->
        DailyDigestPreviewSheet(
            report = report,
            recipientEmail = digestConfig?.recipientEmail
                ?.takeIf { it.isNotBlank() }
                ?: com.example.data.sync.DailyChangeDigestManager.DEFAULT_RECIPIENT,
            includeXlsx = digestConfig?.includeXlsxAttachment ?: true,
            isBusy = isGeneratingReport,
            canEditRecords = canEditRecords,
            onSendNow = {
                activity?.let { opsViewModel.sendTodayDigestNow(it) }
            },
            onDismiss = opsViewModel::dismissDigestPreview
        )
    }
}

@Composable
private fun NavIconWithOptionalBadge(
    dest: OpsDestination,
    selected: Boolean,
    unreturnedKeyCount: Int
) {
    val icon = if (selected) dest.selectedIcon else dest.unselectedIcon
    if (dest.route == ROUTE_KEYS && unreturnedKeyCount > 0) {
        BadgedBox(
            badge = {
                Badge(containerColor = OpsCrimson, contentColor = OpsWhite) {
                    Text(unreturnedKeyCount.toString())
                }
            }
        ) {
            Icon(icon, contentDescription = dest.label)
        }
    } else {
        Icon(icon, contentDescription = dest.label)
    }
}

@Composable
private fun DashboardRoute(
    opsViewModel: OpsViewModel,
    operatorLabel: String,
    isOwnerAdmin: Boolean,
    canEditRecords: Boolean,
    activity: Activity?,
    onOpenAdminAccess: () -> Unit,
    hasNotifPermission: Boolean,
    onRequestNotificationPermission: () -> Unit,
    onNavigateToKeys: () -> Unit,
    onNavigateToVisitors: () -> Unit,
    onNavigateToSports: () -> Unit,
    onNavigateToReports: () -> Unit,
    onOpenLiveIngest: () -> Unit,
    onExportXlsx: () -> Unit,
    onExportJson: () -> Unit,
    onLockApp: () -> Unit,
    onSignOut: () -> Unit
) {
    val cloudSyncState by opsViewModel.cloudSyncState.collectAsStateWithLifecycle()
    val workspaceRole by opsViewModel.workspaceRole.collectAsStateWithLifecycle()
    val rejectedSyncErrors by opsViewModel.rejectedSyncErrors.collectAsStateWithLifecycle()
    val rtdbUrl by opsViewModel.rtdbUrl.collectAsStateWithLifecycle()
    val rtdbSyncState by opsViewModel.rtdbSyncState.collectAsStateWithLifecycle()
    val driveSyncUiState by opsViewModel.driveSyncUiState.collectAsStateWithLifecycle()
    val dashboardSummary by opsViewModel.dashboardSummary.collectAsStateWithLifecycle()
    var showTenantDossierSheet by remember { mutableStateOf(false) }

    DashboardScreen(
        hasNotificationPermission = hasNotifPermission,
        onRequestNotificationPermission = onRequestNotificationPermission,
        onNavigateToKeys = onNavigateToKeys,
        onNavigateToVisitors = onNavigateToVisitors,
        onNavigateToSports = onNavigateToSports,
        onNavigateToReports = onNavigateToReports,
        onPlusOneVisitor = opsViewModel::incrementTodayVisitor,
        onPlusOneViewing = opsViewModel::incrementTodayViewing,
        onToggleDailyStep = opsViewModel::toggleChecklistItem,
        onSnoozeReminder = opsViewModel::snoozeReminder,
        onDoneReminder = opsViewModel::markReminderDone,
        onPreviewNotify = opsViewModel::previewNotificationNow,
        onOpenLiveIngest = onOpenLiveIngest,
        onExportXlsx = onExportXlsx,
        onExportJson = onExportJson,
        onRevealPii = opsViewModel::recordPiiReveal,
        operatorLabel = operatorLabel,
        workspaceRole = workspaceRole,
        isOwnerAdmin = isOwnerAdmin,
        onOpenAdminAccess = onOpenAdminAccess,
        cloudSyncState = cloudSyncState,
        rejectedSyncErrors = rejectedSyncErrors,
        onDismissRejectedSyncError = opsViewModel::dismissRejectedSyncError,
        onDismissAllRejectedSyncErrors = opsViewModel::clearRejectedSyncErrors,
        rtdbUrl = rtdbUrl,
        rtdbSyncState = rtdbSyncState,
        onSaveRtdbUrl = opsViewModel::saveRtdbUrl,
        onSyncRtdbNow = opsViewModel::syncAllToRealtimeDb,
        driveSyncUiState = driveSyncUiState,
        onCheckDriveUpdates = {
            activity?.let { opsViewModel.checkDriveForUpdates(it) }
        },
        onDismissDriveUpdate = opsViewModel::dismissDriveUpdateBanner,
        onLockApp = onLockApp,
        onSignOut = onSignOut,
        onOpenTenantSearch = { showTenantDossierSheet = true },
        summary = dashboardSummary,
        canEditRecords = canEditRecords
    )

    if (showTenantDossierSheet) {
        val keys by opsViewModel.keys.collectAsStateWithLifecycle()
        val spareKeys by opsViewModel.spareKeys.collectAsStateWithLifecycle()
        val kahramaaAccounts by opsViewModel.kahramaaAccounts.collectAsStateWithLifecycle()
        val visitors by opsViewModel.visitors.collectAsStateWithLifecycle()
        val maintenance by opsViewModel.maintenanceRequests.collectAsStateWithLifecycle()
        val workOrders by opsViewModel.workOrders.collectAsStateWithLifecycle()
        val sports by opsViewModel.sportsBookings.collectAsStateWithLifecycle()
        val auditLogs by opsViewModel.auditLogs.collectAsStateWithLifecycle()

        com.example.ui.components.TenantDossierSheet(
            keys = keys,
            spareKeys = spareKeys,
            kahramaaAccounts = kahramaaAccounts,
            visitors = visitors,
            maintenanceRequests = maintenance,
            sportsBookings = sports,
            auditLogs = auditLogs,
            onRevealPii = opsViewModel::recordPiiReveal,
            onDismiss = { showTenantDossierSheet = false },
            workOrders = workOrders
        )
    }
}

@Composable
private fun KeyRegisterRoute(
    opsViewModel: OpsViewModel,
    operatorLabel: String,
    canDeleteRecords: Boolean,
    canEditRecords: Boolean,
    onOpenLiveIngest: () -> Unit,
    onOpenSpareKeysIngest: () -> Unit,
    onOpenKahramaaIngest: () -> Unit,
    onExportCsv: () -> Unit,
    onExportKahramaaCsv: () -> Unit,
    onOpenWorkOrdersTab: (String) -> Unit
) {
    val keys by opsViewModel.keys.collectAsStateWithLifecycle()
    val filteredKeys by opsViewModel.filteredKeys.collectAsStateWithLifecycle()
    val spareKeys by opsViewModel.spareKeys.collectAsStateWithLifecycle()
    val kahramaaAccounts by opsViewModel.kahramaaAccounts.collectAsStateWithLifecycle()
    val workOrders by opsViewModel.workOrders.collectAsStateWithLifecycle()
    val keyFilter by opsViewModel.keyFilter.collectAsStateWithLifecycle()
    val keyDateFilter by opsViewModel.keyDateFilter.collectAsStateWithLifecycle()
    val keyQuery by opsViewModel.keyQuery.collectAsStateWithLifecycle()

    KeyRegisterScreen(
        allKeys = keys,
        filteredKeys = filteredKeys,
        spareKeys = spareKeys,
        kahramaaAccounts = kahramaaAccounts,
        selectedFilter = keyFilter,
        selectedDateFilter = keyDateFilter,
        searchQuery = keyQuery,
        operatorLabel = operatorLabel,
        onSelectFilter = opsViewModel::setKeyFilter,
        onJumpToSummaryFilter = opsViewModel::jumpToKeySummaryFilter,
        onResetFilters = opsViewModel::resetAllKeyFilters,
        onSelectDateFilter = opsViewModel::setKeyDateFilter,
        onSearchQueryChange = opsViewModel::setKeyQuery,
        onAllocateNextSi = opsViewModel::allocateNextKeySi,
        onSaveKeyEntry = opsViewModel::saveKeyEntry,
        onMarkKeyReturned = opsViewModel::markKeyReturned,
        onSaveSpareKey = opsViewModel::saveSpareKeyCount,
        onDeleteSpareKey = opsViewModel::deleteSpareKey,
        onResetZeroXlsxSpareKeys = opsViewModel::resetZeroStockXlsxSpareKeys,
        onSaveKahramaa = opsViewModel::saveKahramaaAccount,
        onDeleteKahramaa = opsViewModel::deleteKahramaaAccount,
        onDeleteKey = opsViewModel::deleteKeyEntry,
        canDeleteRecords = canDeleteRecords,
        canEditRecords = canEditRecords,
        onOpenLiveIngest = onOpenLiveIngest,
        onOpenSpareKeysIngest = onOpenSpareKeysIngest,
        onOpenKahramaaIngest = onOpenKahramaaIngest,
        onExportCsv = onExportCsv,
        onExportKahramaaCsv = onExportKahramaaCsv,
        onRevealPii = opsViewModel::recordPiiReveal,
        onRetrySync = opsViewModel::triggerManualCloudSync,
        workOrders = workOrders,
        onOpenWorkOrdersTab = onOpenWorkOrdersTab
    )
}

@Composable
private fun VisitorsMaintenanceRoute(
    opsViewModel: OpsViewModel,
    canDeleteRecords: Boolean,
    canEditRecords: Boolean,
    initialTab: Int = 0,
    onOpenLiveIngest: (IngestTarget) -> Unit,
    onExportVisitorsCsv: () -> Unit,
    onExportMaintenanceCsv: () -> Unit,
    onExportWorkOrdersCsv: () -> Unit
) {
    val visitors by opsViewModel.visitors.collectAsStateWithLifecycle()
    val maintenance by opsViewModel.filteredMaintenance.collectAsStateWithLifecycle()
    val allMaintenance by opsViewModel.maintenanceRequests.collectAsStateWithLifecycle()
    val allKeys by opsViewModel.keys.collectAsStateWithLifecycle()
    val filteredWorkOrders by opsViewModel.filteredWorkOrders.collectAsStateWithLifecycle()
    val allWorkOrders by opsViewModel.workOrders.collectAsStateWithLifecycle()
    val visitorQuery by opsViewModel.visitorQuery.collectAsStateWithLifecycle()
    val maintenanceQuery by opsViewModel.maintenanceQuery.collectAsStateWithLifecycle()
    val workOrderQuery by opsViewModel.workOrderQuery.collectAsStateWithLifecycle()
    val workOrderStageFilter by opsViewModel.workOrderStageFilter.collectAsStateWithLifecycle()

    VisitorsMaintenanceScreen(
        visitors = visitors,
        maintenance = maintenance,
        visitorQuery = visitorQuery,
        maintenanceQuery = maintenanceQuery,
        onVisitorQueryChange = opsViewModel::setVisitorQuery,
        onMaintenanceQueryChange = opsViewModel::setMaintenanceQuery,
        onPlusOneVisitor = opsViewModel::incrementTodayVisitor,
        onPlusOneViewing = opsViewModel::incrementTodayViewing,
        onSaveVisitorDay = opsViewModel::saveVisitorDay,
        onSaveMaintenance = opsViewModel::saveMaintenanceRequest,
        onDeleteMaintenance = opsViewModel::deleteMaintenanceRequest,
        canDeleteRecords = canDeleteRecords,
        canEditRecords = canEditRecords,
        onOpenLiveIngest = onOpenLiveIngest,
        onExportVisitorsCsv = onExportVisitorsCsv,
        onExportMaintenanceCsv = onExportMaintenanceCsv,
        onRevealPii = opsViewModel::recordPiiReveal,
        workOrders = filteredWorkOrders,
        allWorkOrders = allWorkOrders,
        allKeys = allKeys,
        allMaintenanceForLink = allMaintenance,
        workOrderQuery = workOrderQuery,
        workOrderStageFilter = workOrderStageFilter,
        onWorkOrderQueryChange = opsViewModel::setWorkOrderQuery,
        onWorkOrderStageFilterChange = opsViewModel::setWorkOrderStageFilter,
        onAllocateNextWorkOrderSn = opsViewModel::allocateNextWorkOrderSn,
        onSaveWorkOrder = opsViewModel::saveWorkOrder,
        onDeleteWorkOrder = opsViewModel::deleteWorkOrder,
        onExportWorkOrdersCsv = onExportWorkOrdersCsv,
        initialTab = initialTab
    )
}

@Composable
private fun SportsBookingRoute(
    opsViewModel: OpsViewModel,
    canDeleteRecords: Boolean,
    canEditRecords: Boolean,
    onOpenLiveIngest: () -> Unit,
    onExportCsv: () -> Unit
) {
    val sports by opsViewModel.sportsBookings.collectAsStateWithLifecycle()
    val filteredSports by opsViewModel.filteredSports.collectAsStateWithLifecycle()
    val sportFilter by opsViewModel.sportFilter.collectAsStateWithLifecycle()
    val sportDateFilter by opsViewModel.sportDateFilter.collectAsStateWithLifecycle()
    val sportQuery by opsViewModel.sportQuery.collectAsStateWithLifecycle()
    val aiVisionState by opsViewModel.aiVisionState.collectAsStateWithLifecycle()

    SportsBookingScreen(
        allBookings = sports,
        filteredBookings = filteredSports,
        selectedFilter = sportFilter,
        selectedDateFilter = sportDateFilter,
        searchQuery = sportQuery,
        aiVisionState = aiVisionState,
        onSelectFilter = opsViewModel::setSportFilter,
        onSelectDateFilter = opsViewModel::setSportDateFilter,
        onSearchQueryChange = opsViewModel::setSportQuery,
        onParseTextOffline = opsViewModel::parseTextOffline,
        onSavePickedPhoto = opsViewModel::savePickedBookingPhoto,
        onExtractWithGeminiVision = opsViewModel::extractBookingWithGeminiVision,
        onResetAiVision = opsViewModel::resetAiVisionState,
        onSaveBooking = opsViewModel::saveSportsBooking,
        onDeleteBooking = opsViewModel::deleteSportsBooking,
        canDeleteRecords = canDeleteRecords,
        canEditRecords = canEditRecords,
        onOpenLiveIngest = onOpenLiveIngest,
        onExportCsv = onExportCsv
    )
}

@Composable
private fun ReportsRoute(
    opsViewModel: OpsViewModel,
    operatorLabel: String,
    operatorEmail: String,
    isOwnerAdmin: Boolean,
    canEditRecords: Boolean,
    activity: Activity?,
    onOpenAdminAccess: () -> Unit,
    onLockApp: () -> Unit,
    onSignOut: () -> Unit,
    onUploadBacklogXlsx: (IngestTarget) -> Unit
) {
    val keys by opsViewModel.keys.collectAsStateWithLifecycle()
    val visitors by opsViewModel.visitors.collectAsStateWithLifecycle()
    val maintenance by opsViewModel.maintenanceRequests.collectAsStateWithLifecycle()
    val sports by opsViewModel.sportsBookings.collectAsStateWithLifecycle()
    val inspectionDrafts by opsViewModel.inspectionDrafts.collectAsStateWithLifecycle()
    val inspectionReports by opsViewModel.inspectionReports.collectAsStateWithLifecycle()
    val reportDispatches by opsViewModel.reportDispatches.collectAsStateWithLifecycle()
    val localArchiveFiles by opsViewModel.localArchiveFiles.collectAsStateWithLifecycle()
    val isAnalyzingInspection by opsViewModel.isAnalyzingInspection.collectAsStateWithLifecycle()
    val isGeneratingReport by opsViewModel.isGeneratingReport.collectAsStateWithLifecycle()
    val pendingEmailDraft by opsViewModel.pendingEmailDraft.collectAsStateWithLifecycle()
    val auditLogs by opsViewModel.auditLogs.collectAsStateWithLifecycle()
    val backups by opsViewModel.backups.collectAsStateWithLifecycle()
    val lastPreImportSnapshotPath by opsViewModel.lastPreImportSnapshotPath.collectAsStateWithLifecycle()
    val driveSyncUiState by opsViewModel.driveSyncUiState.collectAsStateWithLifecycle()
    val driveMasterConfig by opsViewModel.driveMasterConfig.collectAsStateWithLifecycle()
    val digestConfig by opsViewModel.digestConfig.collectAsStateWithLifecycle()
    val cloudSyncState by opsViewModel.cloudSyncState.collectAsStateWithLifecycle()
    val workspaceRole by opsViewModel.workspaceRole.collectAsStateWithLifecycle()
    val rtdbUrl by opsViewModel.rtdbUrl.collectAsStateWithLifecycle()
    val rtdbSyncState by opsViewModel.rtdbSyncState.collectAsStateWithLifecycle()
    val kahramaaAccounts by opsViewModel.kahramaaAccounts.collectAsStateWithLifecycle()
    val kahramaaReadings by opsViewModel.kahramaaReadings.collectAsStateWithLifecycle()
    val kahramaaAiState by opsViewModel.kahramaaAiState.collectAsStateWithLifecycle()
    val hasCustomKahramaaLogos by opsViewModel.kahramaaCustomLogosAvailable.collectAsStateWithLifecycle()
    val todayAuditCount by opsViewModel.todayAuditCount.collectAsStateWithLifecycle()

    ReportsScreen(
        keys = keys,
        visitors = visitors,
        maintenance = maintenance,
        sports = sports,
        inspectionDrafts = inspectionDrafts,
        inspectionReports = inspectionReports,
        reportDispatches = reportDispatches,
        localArchives = localArchiveFiles,
        isAnalyzingInspection = isAnalyzingInspection,
        isGeneratingReport = isGeneratingReport,
        pendingEmailDraft = pendingEmailDraft,
        operatorLabel = operatorLabel,
        workspaceRole = workspaceRole,
        cloudSyncState = cloudSyncState,
        rtdbUrl = rtdbUrl,
        rtdbSyncState = rtdbSyncState,
        onSaveRtdbUrl = opsViewModel::saveRtdbUrl,
        onOpenAdminAccess = onOpenAdminAccess,
        onLockApp = onLockApp,
        onSignOut = onSignOut,
        onAddInspectionPhotos = opsViewModel::addInspectionPhotos,
        onAddManualInspectionRow = opsViewModel::addManualInspectionRow,
        onUpdateInspectionDraft = opsViewModel::updateInspectionDraft,
        onRemoveInspectionDraft = opsViewModel::removeInspectionDraft,
        onClearInspectionDrafts = opsViewModel::clearInspectionDrafts,
        onAnalyzeInspectionPhotos = opsViewModel::analyzeInspectionPhotosWithAi,
        onGenerateInspectionXlsx = opsViewModel::generateBuildingInspectionXlsx,
        onPrepareWeeklyReport = opsViewModel::prepareWeeklyReportEmail,
        onPrepareMonthlyReport = opsViewModel::prepareMonthlyReportEmail,
        onOpenBacklogXlsx = opsViewModel::openBacklogWorkbookXlsx,
        onUploadBacklogXlsx = onUploadBacklogXlsx,
        onOpenArchiveEmailComposer = opsViewModel::openArchivedFileEmailComposer,
        onSendDraftViaGmailApi = opsViewModel::sendDraftViaGmailApi,
        onDispatchViaMailApp = opsViewModel::dispatchViaMailAppChooser,
        onUploadDraftToDriveOnly = opsViewModel::uploadDraftToDriveOnly,
        onDismissEmailDraft = opsViewModel::dismissEmailDraft,
        onBackupPhoneAndDrive = opsViewModel::backupFullSnapshotToPhoneAndDrive,
        auditLogs = auditLogs,
        backups = backups,
        lastPreImportSnapshotPath = lastPreImportSnapshotPath,
        onCreateBackupNow = opsViewModel::createManualBackup,
        onRestoreBackup = opsViewModel::restoreBackup,
        onExportBackupToDrive = { b ->
            activity?.let { opsViewModel.exportBackupToDrive(it, b) }
        },
        onShareBackupFile = opsViewModel::shareBackupFile,
        onRollbackLastImport = opsViewModel::rollbackLastImport,
        onDeleteInspectionReport = opsViewModel::deleteInspectionReport,
        canDeleteRecords = isOwnerAdmin,
        canEditRecords = canEditRecords,
        operatorEmail = operatorEmail,
        isOwnerAdmin = isOwnerAdmin,
        driveSyncUiState = driveSyncUiState,
        driveMasterConfig = driveMasterConfig,
        digestConfig = digestConfig,
        todayAuditCount = todayAuditCount,
        onPickMasterWorkbookForDrive = opsViewModel::previewMasterWorkbookForDriveUpload,
        onCheckDriveUpdates = opsViewModel::checkDriveForUpdates,
        onMirrorMasterToDriveNow = opsViewModel::mirrorMasterToDriveNow,
        onUnlinkMasterFromDrive = opsViewModel::unlinkMasterFromDrive,
        onPreviewTodayDigest = opsViewModel::previewTodayDigest,
        onSendTodayDigestNow = opsViewModel::sendTodayDigestNow,
        onSaveDigestSettings = opsViewModel::saveDigestSettings,
        kahramaaAccounts = kahramaaAccounts,
        kahramaaReadings = kahramaaReadings,
        kahramaaAiState = kahramaaAiState,
        hasCustomKahramaaLogos = hasCustomKahramaaLogos,
        onCreateKahramaaCameraTempFile = opsViewModel::createKahramaaCameraTempFile,
        onCopyKahramaaCameraTempPhoto = opsViewModel::copyKahramaaTempPhotoToStorage,
        onImportKahramaaGalleryPhoto = opsViewModel::importKahramaaPhotoUri,
        onScanKahramaaMetersWithAi = opsViewModel::scanKahramaaPhotosWithAi,
        onResetKahramaaAiState = opsViewModel::resetKahramaaAiState,
        onImportKahramaaDocxTemplate = opsViewModel::importKahramaaDocxTemplate,
        onResetKahramaaDocxTemplate = opsViewModel::resetKahramaaDocxTemplate,
        onGenerateSaveKahramaaPdf = { unit, moveType, dateIso, parentNo, elecNo, elecVal, waterNo, waterVal, repName, elecPath, waterPath, overwriteMaster, openGmail ->
            opsViewModel.generateSaveAndComposeKahramaaPdf(
                unitCodeRaw = unit,
                movementType = moveType,
                readingDateIso = dateIso,
                parentMeterNumber = parentNo,
                electricMeterNumber = elecNo,
                electricReadingKwh = elecVal,
                waterMeterNumber = waterNo,
                waterReadingM3 = waterVal,
                representativeName = repName,
                electricPhotoPath = elecPath,
                waterPhotoPath = waterPath,
                updateMasterBlankMeters = true,
                overwriteMasterMeters = overwriteMaster,
                openGmailComposer = openGmail
            )
        },
        onOpenKahramaaPdf = opsViewModel::openKahramaaPdf,
        onResendKahramaaReading = opsViewModel::resendKahramaaReading,
        onDeleteKahramaaReading = opsViewModel::deleteKahramaaReading
    )
}
