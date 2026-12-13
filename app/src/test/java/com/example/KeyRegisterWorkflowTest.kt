package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.example.data.db.KeyRegisterEntity
import com.example.data.db.KeyStatus
import com.example.ui.KeyFilterMode
import com.example.ui.screens.KeyQuickPurpose
import com.example.ui.screens.KeyRegisterScreen
import com.example.ui.screens.KeyWorkflowRules
import com.example.ui.theme.MasakenOpsTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class KeyRegisterWorkflowTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun workflowRules_adaptFieldsAndRequirementsByStatusAndPurpose() {
        assertEquals(
            listOf("not_yet_returned", "returned", "move_in", "move_out"),
            KeyWorkflowRules.STATUS_GRID_OPTIONS.map { it.tagSuffix }
        )
        assertTrue(KeyQuickPurpose.entries.contains(KeyQuickPurpose.REFURBISHMENT))
        assertEquals(
            KeyQuickPurpose.REFURBISHMENT,
            KeyWorkflowRules.matchingQuickPurpose("Refurbishment Cleaning")
        )

        val viewingPolicy = KeyWorkflowRules.buildFieldPolicy(
            status = KeyStatus.NOT_YET_RETURNED,
            purpose = KeyQuickPurpose.VIEWING.purposeValue,
            initialStatus = KeyStatus.NOT_YET_RETURNED
        )
        assertFalse(viewingPolicy.showReturnSection)
        assertFalse(viewingPolicy.highlightQidForPurpose)
        assertEquals(null, viewingPolicy.qidNeededTag)
        assertTrue(viewingPolicy.issuedByLabel.contains("Key Issued By"))
        assertTrue(viewingPolicy.issuedToLabel.contains("Key Issued To"))
        assertFalse(viewingPolicy.showTCodeField)

        assertEquals("T-0066123", KeyWorkflowRules.normalizeTCodeInput("0066123"))
        assertEquals("T-0066123", KeyWorkflowRules.normalizeTCodeInput("t0066123"))
        assertEquals("T-0066123", KeyWorkflowRules.normalizeTCodeInput("T-0066123"))

        val moveInPolicy = KeyWorkflowRules.buildFieldPolicy(
            status = KeyStatus.ISSUED_TO_TENANT,
            purpose = KeyQuickPurpose.MOVE_IN.purposeValue,
            initialStatus = KeyStatus.NOT_YET_RETURNED
        )
        assertFalse(moveInPolicy.showReturnSection)
        assertTrue(moveInPolicy.highlightQidForPurpose)
        assertTrue(moveInPolicy.issuedToLabel.contains("New Tenant"))
        assertTrue(moveInPolicy.showTCodeField)
        assertTrue(moveInPolicy.requireTCode)
        assertTrue(
            moveInPolicy.missingRequiredItems(
                flat = "M-A01-01",
                issuedTo = "MR. ALI",
                dateOutValid = true,
                dateIn = "",
                dateInValid = true,
                timeIn = "",
                timeInValid = true,
                returnedBy = "",
                statusKnown = true,
                tCode = ""
            ).contains("T-Code")
        )

        val moveOutPolicy = KeyWorkflowRules.buildFieldPolicy(
            status = KeyStatus.MOVE_OUT,
            purpose = KeyQuickPurpose.MOVE_OUT.purposeValue,
            initialStatus = KeyStatus.NOT_YET_RETURNED
        )
        assertTrue(moveOutPolicy.showReturnSection)
        assertFalse(moveOutPolicy.requireReturnDetailsToSave)
        assertTrue(moveOutPolicy.modeBadge.contains("TENANT LEAVING"))
        assertTrue(moveOutPolicy.showTCodeField)
        assertTrue(moveOutPolicy.requireTCode)
        assertTrue(
            moveOutPolicy.missingRequiredItems(
                flat = "M-A01-01",
                issuedTo = "MR. ALI",
                dateOutValid = true,
                dateIn = "",
                dateInValid = true,
                timeIn = "",
                timeInValid = true,
                returnedBy = "",
                statusKnown = true,
                tCode = ""
            ).contains("T-Code")
        )

        val refurbPolicy = KeyWorkflowRules.buildFieldPolicy(
            status = KeyStatus.NOT_YET_RETURNED,
            purpose = KeyQuickPurpose.REFURBISHMENT.purposeValue,
            initialStatus = KeyStatus.NOT_YET_RETURNED
        )
        assertFalse(refurbPolicy.showReturnSection)
        assertTrue(refurbPolicy.highlightQidForPurpose)
        assertEquals("Work Order / Contractor ID", refurbPolicy.qidNeededTag)
        assertTrue(refurbPolicy.issuedToLabel.contains("Contractor"))

        val returnPolicy = KeyWorkflowRules.buildFieldPolicy(
            status = KeyStatus.RETURNED,
            purpose = "VIEWING",
            initialStatus = KeyStatus.NOT_YET_RETURNED
        )
        assertTrue(returnPolicy.showReturnSection)
        assertTrue(returnPolicy.requireReturnDetailsToSave)
        val missingOnReturn = returnPolicy.missingRequiredItems(
            flat = "M-D19-38",
            issuedTo = "ALI",
            dateOutValid = true,
            dateIn = "",
            dateInValid = true,
            timeIn = "",
            timeInValid = true,
            returnedBy = "",
            statusKnown = true
        )
        assertTrue(missingOnReturn.contains("Return Date"))
        assertTrue(missingOnReturn.contains("Return Time"))
        assertFalse(missingOnReturn.contains("Returned By"))
    }

    @Test
    fun newKeyFab_shows2x2StatusGrid_adaptsToViewingAndReturn() {
        composeRule.setContent {
            MasakenOpsTheme {
                KeyRegisterScreen(
                    allKeys = emptyList(),
                    filteredKeys = emptyList(),
                    selectedFilter = KeyFilterMode.ALL,
                    selectedDateFilter = "ALL",
                    searchQuery = "",
                    operatorLabel = "Charles",
                    onSelectFilter = {},
                    onJumpToSummaryFilter = { _, _, _ -> },
                    onResetFilters = {},
                    onSelectDateFilter = {},
                    onSearchQueryChange = {},
                    onAllocateNextSi = { 1694 },
                    onSaveKeyEntry = { _, _, _ -> },
                    onMarkKeyReturned = { _, _, _, _, _ -> },
                    canDeleteRecords = false,
                    canEditRecords = true,
                    onOpenLiveIngest = {},
                    onExportCsv = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("fab_issue_key").performClick()
        composeRule.waitForIdle()

        // All 4 status cards in the 2x2 grid should be visible simultaneously in requested order
        composeRule.onNodeWithTag("key_status_grid_2x2").assertIsDisplayed()
        composeRule.onNodeWithTag("key_status_card_not_yet_returned").assertIsDisplayed()
        composeRule.onNodeWithTag("key_status_card_returned").assertIsDisplayed()
        composeRule.onNodeWithTag("key_status_card_move_in").assertIsDisplayed()
        composeRule.onNodeWithTag("key_status_card_move_out").assertIsDisplayed()
        composeRule.onNodeWithText("Not Yet Returned").assertIsDisplayed()
        composeRule.onNodeWithText("Key Returned").assertIsDisplayed()
        composeRule.onNodeWithText("New tenant").assertIsDisplayed()
        composeRule.onNodeWithText("Tenant leaving").assertIsDisplayed()

        // Return section hidden while issuing
        composeRule.onNodeWithTag("key_return_section").assertDoesNotExist()

        // Tap Viewing preset -> uses Key Issued By & Key Issued To with no Visitor Name or QID needed nag
        composeRule.onNodeWithTag("purpose_quick_viewing").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("key_qid_needed_badge").assertDoesNotExist()
        composeRule.onNodeWithText("Key Issued By (MR. NAME in CAPS, max 80)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Key Issued To (required, max 80)").performScrollTo().assertIsDisplayed()

        // Tap Move-In preset -> shows dedicated T-Code field
        composeRule.onNodeWithTag("purpose_quick_move_in").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("key_tcode_input").performScrollTo().assertIsDisplayed()

        // Tap Refurbishment preset -> adapts badge for Contractor / Work Order
        composeRule.onNodeWithTag("purpose_quick_refurbishment").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("key_qid_needed_badge").performScrollTo().assertIsDisplayed()

        // Tap Move Out (Tenant leaving) -> shows T-Code field, Return & Settlement + Office Spare stock
        composeRule.onNodeWithTag("key_status_card_move_out").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("key_tcode_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("key_return_section").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("key_sheet_spare_card").performScrollTo().assertIsDisplayed()

        // Tap Key Returned -> Return & Settlement remains visible
        composeRule.onNodeWithTag("key_status_card_returned").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("key_return_section").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun existingKeyRow_opensSummaryFirst_forOperator_withQuickReturnAndEdit() {
        val sampleKey = KeyRegisterEntity(
            si = 201,
            dateOut = "2026-12-09",
            timeOut = "12:18",
            flatUnitLocation = "M-D19-38",
            keyCardType = "1 ORIGINAL KEY",
            purpose = "VIEWING",
            issuedBy = "MR. CHARLES",
            issuedTo = "OMAR",
            qidOrNote = "55551234",
            dateIn = "",
            timeIn = "",
            returnedBy = "",
            remarks = "",
            status = KeyStatus.ISSUED
        )

        composeRule.setContent {
            MasakenOpsTheme {
                KeyRegisterScreen(
                    allKeys = listOf(sampleKey),
                    filteredKeys = listOf(sampleKey),
                    selectedFilter = KeyFilterMode.ALL,
                    selectedDateFilter = "ALL",
                    searchQuery = "",
                    operatorLabel = "Charles",
                    onSelectFilter = {},
                    onJumpToSummaryFilter = { _, _, _ -> },
                    onResetFilters = {},
                    onSelectDateFilter = {},
                    onSearchQueryChange = {},
                    onAllocateNextSi = { 202 },
                    onSaveKeyEntry = { _, _, _ -> },
                    onMarkKeyReturned = { _, _, _, _, _ -> },
                    canDeleteRecords = false,
                    canEditRecords = true,
                    onOpenLiveIngest = {},
                    onExportCsv = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("key_register_list").performScrollToNode(hasTestTag("edit_key_201"))
        composeRule.onNodeWithTag("edit_key_201").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("key_summary_card").assertIsDisplayed()
        composeRule.onNodeWithTag("key_summary_edit_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("key_summary_quick_return_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Quick Return switches directly to Edit mode with Key Returned & Return drawer visible
        composeRule.onNodeWithTag("key_return_section").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun existingKeyRow_opensSummaryFirst_forViewer_strictlyReadOnly() {
        val sampleKey = KeyRegisterEntity(
            si = 201,
            dateOut = "2026-12-09",
            timeOut = "12:18",
            flatUnitLocation = "M-D19-38",
            keyCardType = "1 ORIGINAL KEY",
            purpose = "VIEWING",
            issuedBy = "MR. CHARLES",
            issuedTo = "OMAR",
            qidOrNote = "55551234",
            dateIn = "",
            timeIn = "",
            returnedBy = "",
            remarks = "",
            status = KeyStatus.ISSUED
        )

        composeRule.setContent {
            MasakenOpsTheme {
                KeyRegisterScreen(
                    allKeys = listOf(sampleKey),
                    filteredKeys = listOf(sampleKey),
                    selectedFilter = KeyFilterMode.ALL,
                    selectedDateFilter = "ALL",
                    searchQuery = "",
                    operatorLabel = "Viewer",
                    onSelectFilter = {},
                    onJumpToSummaryFilter = { _, _, _ -> },
                    onResetFilters = {},
                    onSelectDateFilter = {},
                    onSearchQueryChange = {},
                    onAllocateNextSi = { 202 },
                    onSaveKeyEntry = { _, _, _ -> },
                    onMarkKeyReturned = { _, _, _, _, _ -> },
                    canDeleteRecords = false,
                    canEditRecords = false,
                    onOpenLiveIngest = {},
                    onExportCsv = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("key_register_list").performScrollToNode(hasTestTag("edit_key_201"))
        composeRule.onNodeWithTag("edit_key_201").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("key_summary_card").assertIsDisplayed()
        composeRule.onNodeWithTag("key_summary_close_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("key_summary_edit_button").assertDoesNotExist()
        composeRule.onNodeWithTag("key_summary_quick_return_button").assertDoesNotExist()
    }
}
