# Security Summary

**Reviewed Files**: 22
**Issues Resolved**: 11

### Issues Resolved
| Area | File | Line | What Was Happening | Impact | Status | How It Was Fixed |
|---|---|---|---|---|---|---|
| Role-Based Access Control (Master Workbook) | `ReportsSyncTab.kt`, `DashboardScreen.kt`, `MainActivity.kt`, `OpsViewModel.kt`, `FirestoreSyncRepository.kt`, `GoogleWorkspaceService.kt`, `firestore.rules` | `ReportsSyncTab.kt:351`, `DashboardScreen.kt:273`, `OpsViewModel.kt:671`, `firestore.rules:705` | Operators and viewers could see the Shared Google Drive Master `.xlsx` link card, Dashboard update banner, and Firestore metadata, and operators could trigger Drive checks/mirrors while uploads shared the file with all staff emails. | High | Fixed | Restricted UI visibility, ViewModel actions, background auto-mirroring, Drive sharing permissions, and Firestore `driveSync/master` read/update rules strictly to the two primary owner accounts. |
| Spreadsheet Formula Injection (CSV Export) | `WorkbookSyncManager.kt` | 1450 | Key register, maintenance, sports, visitor, and Kahramaa CSV exports quoted commas/newlines but wrote leading `=`, `+`, `-`, `@`, tab, or carriage-return characters verbatim into spreadsheet cells. | Medium | Fixed | Added `sanitizeCsvCell` to prefix dangerous formula trigger characters with `'` for text values while keeping numeric values intact. |
| Encryption Key Storage Fallback | `DbKeyManager.kt` | 45, 128 | If Android Keystore wrapping failed on a real device, the SQLCipher database passphrase could fall back to unencrypted `SharedPreferences`. | High | Fixed | Restricted the fallback key path strictly to local JVM test environments, raised an explicit failure if Android Keystore fails on a device, and removed any legacy fallback entries on device runs. |
| App Lock Persistence Across Restart | `AppLockManager.kt`, `MainActivity.kt` | `AppLockManager.kt:25`, `MainActivity.kt:646` | Manual or inactivity locks were held only in memory, so force-closing and relaunching the app cleared the lock overlay without requiring biometric, PIN, or Google verification. | High | Fixed | Persisted `PREF_IS_LOCKED` in lock preferences, engaged it on `lockNow` and inactivity timeout, restored it during `prewarm` and `onAppForegrounded`, and cleared it only on explicit unlock or sign-out. |
| External URL & Email Intent Validation | `GoogleWorkspaceService.kt`, `ReportsSyncTab.kt` | `GoogleWorkspaceService.kt:94`, `ReportsSyncTab.kt:518` | Opening a Drive `webViewLink` or launching the mail chooser accepted unvalidated links, arbitrary file/foreign-provider attachment URIs, and unsanitized recipient headers. | High | Fixed | Enforced `isSafeDriveWebUrl` (HTTPS only, no userinfo, allowed Google Drive/Docs/Sheets hosts), filtered recipients with `sanitizeEmailAddress`, required app `FileProvider` `content://` URIs, and stripped control characters from email subjects. |
| Local File Path Confinement | `LocalFolderArchiveManager.kt`, `BackupRestoreManager.kt`, `KahramaaPdfGenerator.kt`, `CloudAttachmentStorage.kt`, `BookingParserService.kt`, `InspectionAiService.kt`, `KahramaaMeterAiService.kt`, `OpsViewModel.kt` | `LocalFolderArchiveManager.kt:302` | File decoders, backup share/restore handlers, PDF photo embedding, and cloud attachment uploads opened caller-supplied paths without verifying canonical containment inside app storage. | Medium | Fixed | Added `LocalFolderArchiveManager.isWithinAppStorage(context, file)` and enforced it across all archive, backup, PDF, AI photo decode, ViewModel reopen/resend, and cloud upload entry points, plus a 25 MB size cap on backup JSON restores. |
| Debug Token Format Validation | `AppCheckConfig.kt` | 20, 35 | Debug builds accepted arbitrary `DEBUG_TOKEN_EXTRA` strings into App Check debug preferences without checking format. | Low | Fixed | Added `UUID_TOKEN_REGEX` validation before writing the App Check debug token. |
| Log Redaction | `MainActivity.kt`, `FirestoreSyncRepository.kt` | `MainActivity.kt:511`, `FirestoreSyncRepository.kt:587` | Startup and workspace role-check diagnostics wrote user UIDs and email addresses directly to Logcat. | Low | Fixed | Redacted user emails and UIDs from startup and workspace sync Logcat statements. |
| Cloud Schema Length Alignment | `FirestoreSyncRepository.kt` | 2888 | Spare key inventory sync truncated `lastMovementType` to 60 characters while Firestore security rules enforce a 40-character limit, risking rejected writes. | Low | Fixed | Aligned client truncation for `lastMovementType` to 40 characters to match `firestore.rules`. |
| Kahramaa PDF Footer & EXIF Orientation | `KahramaaPdfGenerator.kt` | 577, 633 | The two-page Kahramaa Meter Change form footer displayed `1 | 1` instead of `1 | 2` on page 1, and camera meter photos lacked EXIF orientation rotation. | Low | Fixed | Fixed the page footer total to `2` via `formatFooterPageLabel` and applied EXIF orientation rotation when decoding meter photos inside `decodePhotoForPdf`. |
| Soft-Deleted Reminder Alarm Hygiene | `OpsReminderScheduler.kt`, `OpsReminderReceiver.kt` | `OpsReminderScheduler.kt` | Soft-deleted operational reminders could still remain scheduled or re-trigger alarms on snooze/mark-done actions. | Low | Fixed | Canceled and suppressed alarms whenever `reminder.isDeleted` is true across scheduling, trigger, snooze, and completion receivers. |

### Safeguards Verified
| Area | File | How It's Protected |
|---|---|---|
| Google Sign-In & Role Boundaries | `OpsAuthHelpers.kt`, `FirestoreSyncRepository.kt`, `firestore.rules` | Authentication uses Google Sign-In via Credential Manager; verified Gmail addresses are required, and owner actions (`allowedStaff`, member roles, soft deletes, rollback, and Master `.xlsx`) are gated both client-side and in Firestore rules to the two primary owner emails. |
| Local Database Encryption | `MasakenDatabase.kt`, `DbKeyManager.kt` | Room runs with SQLCipher `SupportOpenHelperFactory` using a 256-bit key encrypted via `AndroidKeyStore` AES-GCM; sign-out wipes the encrypted database, cached exports, photos, backups, and session preferences via `SessionWipeManager`. |
| Spreadsheet XML & ZIP Parsing | `XlsxEngine.kt` | Disables XML external entities (`DOCTYPE` and external parameter entities) and enforces entry count, entry size, and total uncompressed size bounds to stop ZIP-slip and ZIP-bomb payloads. |
| Drive API Query & ID Safety | `GoogleWorkspaceService.kt` | Validates Drive file and permission IDs against strict character allowlists and escapes Drive query string literals before building API requests. |
| PII Masking & Reveal Auditing | `SensitiveMasking.kt`, `OperationsRepository.kt`, `DashboardScreen.kt` | Sensitive fields (QID, phone, parent meter numbers) are masked by default in operational screens and log `REVEAL_PII` entries in the audit trail when unmasked. |

## PoC Verification

### Unauthenticated / Non-Owner Access to Shared Google Drive Master `.xlsx`
#### Summary
| Field | Value |
|---|---|
| Issue Type | Insufficient Access Control |
| Impact | High |
| Affected File | `ReportsSyncTab.kt:351`, `DashboardScreen.kt:273`, `OpsViewModel.kt:671`, `firestore.rules:705` |
| Test Scenario | Sign in as an Operator (`operator@gmail.com`) or Viewer (`viewer@gmail.com`) when a Master `.xlsx` workbook is linked (`DriveSyncUiState.UpToDate` / `DriveSyncUiState.UpdateAvailable`) and attempt to view UI controls, invoke Drive sync functions, or read/update `workspaces/{ws}/driveSync/master`. |

#### How It Was Fixed
Removed the Shared Google Drive Master `.xlsx` card, Dashboard update banner, and Drive Diff sheet for all non-owners, removed non-owner background listeners and auto-mirror loops, restricted `shareDriveFileWithStaffEmails` calls to primary owner emails (revoking unlisted user permissions on upload/replace), and updated `firestore.rules` `driveSync/master` `get` and `update` rules to `isOwnerEmail()`.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | Non-owner (`operator` or `viewer`) opens `DashboardScreen` or `Reports -> Sync` | `isOwnerAdmin` is `false`; `DashboardScreen.kt:273` and `ReportsSyncTab.kt:351` skip rendering `drive_update_available_banner` and `drive_master_sync_card`. |
| 2 | Non-owner session initializes `FirestoreSyncRepository` or calls `OpsViewModel` Drive helpers | `identity.isOwner` is `false`, so no `driveSync/master` listener is attached; `OpsViewModel` guards (`guardOwnerOnly` and `isOwnerAdmin.value`) reject check, mirror, diff apply, and banner dismiss calls. |
| 3 | Operator or Viewer attempts direct Firestore `get` or `update` on `workspaces/{ws}/driveSync/master` | `firestore.rules:705` and `712` evaluate `isOwnerEmail()`, which returns `false`. |

#### Conclusion
**Fix Verified** — Operators and viewers cannot see, trigger, read, or modify the Shared Google Drive Master `.xlsx` file in the UI, ViewModel, Drive sharing metadata, or Firestore security rules.

### Bypassing Manual App Lock via Process Restart
#### Summary
| Field | Value |
|---|---|
| Issue Type | Client-Side Lock Bypass |
| Impact | High |
| Affected File | `AppLockManager.kt:25`, `MainActivity.kt:646` |
| Test Scenario | Tap `Lock` in `Reports -> Sync`, force-stop the application to clear in-memory `MutableStateFlow` state, and relaunch `MainActivity`. |

#### How It Was Fixed
Persisted `PREF_IS_LOCKED` in `PREFS_LOCK` inside `AppLockManager.lockNow(context)` and background inactivity lock, restored it during `AppLockManager.prewarm(context)` and `onAppForegrounded`, and cleared it only inside `markUnlocked` or `resetOnSignOut`.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | User taps `Lock` (`MainActivity.kt:646`) | Calls `AppLockManager.lockNow(context)`, setting `_isLocked.value = true` and committing `PREF_IS_LOCKED = true`. |
| 2 | Process restarts (`AppLockManager.prewarm(context)`) | Reads `PREF_IS_LOCKED` from `PREFS_LOCK` and sets `_isLocked.value = true` immediately before main screens render. |
| 3 | User explicitly unlocks or signs out | `markUnlocked(context)` / `resetOnSignOut(context)` removes `PREF_IS_LOCKED` and sets `_isLocked.value = false`. |

#### Conclusion
**Fix Verified** — Process restarts preserve the locked state until the signed-in user passes biometric, device PIN, or Google re-verification.

### CSV Formula Injection & External Path/URL Handling
#### Summary
| Field | Value |
|---|---|
| Issue Type | Formula Injection, Unsafe URL/Intent URI, and Path Traversal |
| Impact | High |
| Affected File | `WorkbookSyncManager.kt:1450`, `GoogleWorkspaceService.kt:94`, `LocalFolderArchiveManager.kt:302` |
| Test Scenario | Export a cell containing `=cmd|' /C calc'!A0`, open a `javascript:alert(1)` Drive link, or pass `../../outside.json` / `file:///etc/passwd` to share, backup restore, or PDF/AI photo helpers. |

#### How It Was Fixed
Added `sanitizeCsvCell` to escape leading formula characters with `'`, enforced HTTPS-only Google Drive/Docs/Sheets URL validation via `isSafeDriveWebUrl`, enforced app `FileProvider` authority on email attachments, and enforced canonical path containment inside `filesDir` / `cacheDir` via `isWithinAppStorage`.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | Formula string `=cmd|' /C calc'!A0` enters CSV exporter | `WorkbookSyncManager.sanitizeCsvCell` prefixes `'` (`'=cmd|' /C calc'!A0`), preventing spreadsheet formula execution. |
| 2 | Malicious URL `javascript:alert(1)` reaches `ReportsSyncTab.kt:518` | `GoogleWorkspaceService.isSafeDriveWebUrl` returns `false`; the Drive link button is not shown or launched. |
| 3 | External file path reaches `BackupRestoreManager.restoreFromJsonFile`, `KahramaaPdfGenerator.decodePhotoForPdf`, or `GoogleWorkspaceService.launchShareEmailChooser` | `isWithinAppStorage` returns `false` and `launchShareEmailChooser` rejects non-app-FileProvider URIs before opening or sharing. |

#### Conclusion
**Fix Verified** — Automated regression tests in `SecurityAndDebuggingAuditTest.kt` and `RolePermissionsAndAccessTest.kt` verify formula neutralization, persistent app lock, path confinement, safe URL/email chooser validation, and owner-only Master `.xlsx` isolation.
