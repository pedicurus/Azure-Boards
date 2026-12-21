package com.example.ui.components

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkItemCreateSheetDynamicMetadataTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `empty availableTypes shows retry guard without fake types and disables Create`() {
        var retryClicks = 0

        composeTestRule.setContent {
            MyApplicationTheme {
                FigmaCreateWorkItemView(
                    project = "CustomProj",
                    availableTypes = emptyList(),
                    initialType = null,
                    availableAssignees = emptyList(),
                    availableTags = emptyList(),
                    allWorkItems = emptyList(),
                    getStatesForType = { _, _ -> emptyList() },
                    getAllowedChildTypesForType = { _, _ -> emptyList() },
                    getChildStates = { emptyList() },
                    onCreateWorkItem = { _, _, _, _, _, _, _, _, _, _, _ -> },
                    onAddChildWorkItem = { _, _, _, _ -> },
                    onUpdateWorkItem = {},
                    onDismiss = {},
                    isLoadingMetadata = false,
                    onRetryLoadMetadata = { retryClicks++ }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("create_types_empty_state").assertIsDisplayed()
        composeTestRule.onNodeWithTag("create_work_item_save_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("create_type_option_Epic").assertDoesNotExist()
        composeTestRule.onNodeWithTag("create_type_option_Task").assertDoesNotExist()

        composeTestRule.onNodeWithTag("create_types_retry_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, retryClicks)
    }

    @Test
    fun `custom type with unloaded states shows auto default badge and submits blank state`() {
        var submittedType: String? = null
        var submittedState: String? = null

        composeTestRule.setContent {
            MyApplicationTheme {
                FigmaCreateWorkItemView(
                    project = "CustomProj",
                    availableTypes = listOf("Change Request"),
                    initialType = null,
                    availableAssignees = emptyList(),
                    availableTags = emptyList(),
                    allWorkItems = emptyList(),
                    getStatesForType = { _, _ -> emptyList() },
                    getAllowedChildTypesForType = { _, _ -> emptyList() },
                    getChildStates = { emptyList() },
                    onCreateWorkItem = { _, type, _, state, _, _, _, _, _, _, onResult ->
                        submittedType = type
                        submittedState = state
                        onResult(Result.failure(Exception("stop")))
                    },
                    onAddChildWorkItem = { _, _, _, _ -> },
                    onUpdateWorkItem = {},
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("create_type_option_Change Request").assertIsDisplayed()
        composeTestRule.onNodeWithTag("create_state_auto_badge").assertIsDisplayed()
        composeTestRule.onNodeWithText("New").assertDoesNotExist()

        composeTestRule.onNodeWithTag("create_work_item_title_input").performTextInput("Deploy service")
        composeTestRule.onNodeWithTag("create_work_item_save_button").performClick()
        composeTestRule.waitForIdle()

        assertEquals("Change Request", submittedType)
        assertTrue("State should be blank so Azure DevOps assigns its real default", submittedState == "")
    }
}
