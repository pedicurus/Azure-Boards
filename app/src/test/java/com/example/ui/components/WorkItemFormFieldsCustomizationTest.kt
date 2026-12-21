package com.example.ui.components

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.EncryptedTokenStore
import com.example.data.local.WorkItemLocalStore
import com.example.data.model.CachedFilterPreferences
import com.example.data.model.WorkItem
import com.example.di.AppContainer
import com.example.domain.WorkItemFormFieldPolicy
import com.example.domain.WorkItemFormFieldPolicy.FormFieldDefinition
import com.example.domain.WorkItemFormFieldPolicy.FormFieldKind
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkItemFormFieldsCustomizationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    private val sampleFields = listOf(
        FormFieldDefinition("Microsoft.VSTS.Common.Priority", "Priority", false, FormFieldKind.PICKLIST, isInteger = true),
        FormFieldDefinition("Microsoft.VSTS.Scheduling.StoryPoints", "Story Points", false, FormFieldKind.NUMBER, isInteger = false),
        FormFieldDefinition("Custom.IsEscalated", "Is Escalated", true, FormFieldKind.BOOLEAN),
        FormFieldDefinition("Custom.Notes", "Customer Notes", true, FormFieldKind.TEXT)
    )

    @Before
    fun setUp() {
        AppContainer.resetForTesting()
        context = ApplicationProvider.getApplicationContext()
        WorkItemLocalStore(context).clearAllCaches()
    }

    @After
    fun tearDown() {
        WorkItemLocalStore(context).clearAllCaches()
        EncryptedTokenStore(context).clearFallbackKey()
        AppContainer.resetForTesting()
    }

    @Test
    fun `create form pins custom fields, validates number input, and submits extraFields`() {
        var submittedExtraFields: Map<String, String>? = null

        composeTestRule.setContent {
            MyApplicationTheme {
                var pinnedRefs by remember {
                    mutableStateOf(listOf("Microsoft.VSTS.Scheduling.StoryPoints", "Custom.IsEscalated"))
                }
                FigmaCreateWorkItemView(
                    project = "CorePlatform",
                    availableTypes = listOf("Bug"),
                    initialType = "Bug",
                    availableAssignees = listOf("Ada Lovelace"),
                    availableTags = emptyList(),
                    allWorkItems = emptyList(),
                    getStatesForType = { _, _ -> listOf("New", "Active") },
                    getAllowedChildTypesForType = { _, _ -> emptyList() },
                    getChildStates = { emptyList() },
                    onCreateWorkItem = { _, _, _, _, _, _, _, _, _, extraFields, onResult ->
                        submittedExtraFields = extraFields
                        onResult(Result.failure(Exception("keep open")))
                    },
                    onAddChildWorkItem = { _, _, _, _ -> },
                    onUpdateWorkItem = {},
                    onDismiss = {},
                    availableFormFields = sampleFields,
                    pinnedFormFieldRefs = pinnedRefs,
                    onTogglePinnedFormField = { ref ->
                        pinnedRefs = WorkItemFormFieldPolicy.toggleFormFieldRef(pinnedRefs, ref).first
                    },
                    onClearPinnedFormFields = { pinnedRefs = emptyList() }
                )
            }
        }
        composeTestRule.waitForIdle()

        // Open Customize Fields sheet, scroll/search to Customer Notes, and pin it
        composeTestRule.onNodeWithTag("create_customize_fields_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("customize_form_fields_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("customize_form_fields_list")
            .performScrollToNode(hasTestTag("customize_form_field_row_Custom.Notes"))
        composeTestRule.onNodeWithTag("customize_form_field_row_Custom.Notes").performClick()
        composeTestRule.onNodeWithTag("customize_form_fields_done_button").performClick()
        composeTestRule.waitForIdle()

        // Enter title and invalid number first -> Create must block submission
        composeTestRule.onNodeWithTag("create_work_item_title_input")
            .performScrollTo()
            .performTextInput("Fix login flow")
        composeTestRule.onNodeWithTag("create_field_control_Microsoft.VSTS.Scheduling.StoryPoints")
            .performScrollTo()
            .performTextInput("abc")
        composeTestRule.onNodeWithTag("create_work_item_save_button").performClick()
        composeTestRule.waitForIdle()

        assertNull("Invalid number must block submission", submittedExtraFields)
        composeTestRule.onNodeWithTag("create_save_error_text")
            .performScrollTo()
            .assertIsDisplayed()

        // Clear invalid number, enter valid value, select Yes on boolean, enter text note
        composeTestRule.onNodeWithContentDescription("Clear Story Points")
            .performScrollTo()
            .performClick()
        composeTestRule.onNodeWithTag("create_field_control_Microsoft.VSTS.Scheduling.StoryPoints")
            .performScrollTo()
            .performTextInput("5.5")
        composeTestRule.onNodeWithTag("create_field_bool_yes_Custom.IsEscalated")
            .performScrollTo()
            .performClick()
        composeTestRule.onNodeWithTag("create_field_control_Custom.Notes")
            .performScrollTo()
            .performTextInput("Priority customer")

        composeTestRule.onNodeWithTag("create_work_item_save_button").performClick()
        composeTestRule.waitForIdle()

        val submitted = submittedExtraFields
        assertNotNull(submitted)
        assertEquals("5.5", submitted?.get("Microsoft.VSTS.Scheduling.StoryPoints"))
        assertEquals("True", submitted?.get("Custom.IsEscalated"))
        assertEquals("Priority customer", submitted?.get("Custom.Notes"))
    }

    @Test
    fun `detail form auto-shows populated extra fields alongside pinned fields and commits updates`() {
        val initialItem = WorkItem(
            id = 501,
            title = "Crash on startup",
            workItemType = "Bug",
            state = "Active",
            teamProject = "CorePlatform",
            priority = 2,
            customFields = mapOf(
                "Custom.Notes" to "Reported by QA",
                "System.CreatedBy" to "Ada Lovelace"
            )
        )
        var latestUpdatedItem: WorkItem? = null

        composeTestRule.setContent {
            MyApplicationTheme {
                FigmaItemDetailView(
                    workItem = initialItem,
                    onBack = {},
                    availableStates = listOf("New", "Active", "Resolved"),
                    availableAssignees = listOf("Ada Lovelace"),
                    availableFormFields = sampleFields,
                    pinnedFormFieldRefs = listOf("Custom.IsEscalated"),
                    onUpdateWorkItem = { updated -> latestUpdatedItem = updated }
                )
            }
        }
        composeTestRule.waitForIdle()

        // Pinned boolean field and auto-shown populated Priority + Custom.Notes should all be visible
        composeTestRule.onNodeWithTag("detail_field_item_Custom.IsEscalated")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("detail_field_item_Microsoft.VSTS.Common.Priority")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("detail_field_from_item_badge_Microsoft.VSTS.Common.Priority")
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("detail_field_item_Custom.Notes")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Reported by QA").assertIsDisplayed()

        // Tapping Yes on pinned boolean commits immediately while preserving Priority, Custom.Notes, and read-only CreatedBy
        composeTestRule.onNodeWithTag("detail_field_bool_yes_Custom.IsEscalated")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        val updated = latestUpdatedItem
        assertNotNull(updated)
        assertEquals(2, updated?.priority)
        assertEquals("True", updated?.customFields?.get("Custom.IsEscalated"))
        assertEquals("Reported by QA", updated?.customFields?.get("Custom.Notes"))
        assertEquals("Ada Lovelace", updated?.customFields?.get("System.CreatedBy"))
    }

    @Test
    fun `form field preferences persist encrypted per project without clobbering filter prefs and clear on removal`() = runTest {
        val store = WorkItemLocalStore(context)
        val prefs = CachedFilterPreferences(
            organization = "contoso-org",
            activeFiltersByProject = mapOf("CorePlatform" to listOf("System.AssignedTo", "System.Tags")),
            activeFormFieldsByProject = mapOf("CorePlatform" to listOf("Microsoft.VSTS.Common.Priority", "Custom.SecretNote"))
        )

        store.saveFilterPreferences(prefs)

        val prefsFile = File(File(context.filesDir, "azure_work_items_cache"), "filters_contoso-org.json")
        assertTrue(prefsFile.exists())
        val rawDiskContent = String(prefsFile.readBytes(), Charsets.ISO_8859_1)
        assertFalse("Pinned form field names must be encrypted at rest", rawDiskContent.contains("Custom.SecretNote"))
        assertFalse("Filter preferences JSON keys must not be plaintext", rawDiskContent.contains("activeFormFieldsByProject"))

        val reloaded = WorkItemLocalStore(context).loadFilterPreferences("contoso-org")
        assertNotNull(reloaded)
        assertEquals(listOf("System.AssignedTo", "System.Tags"), reloaded?.activeFiltersByProject?.get("CorePlatform"))
        assertEquals(
            listOf("Microsoft.VSTS.Common.Priority", "Custom.SecretNote"),
            reloaded?.activeFormFieldsByProject?.get("CorePlatform")
        )

        // Removing the organization must wipe persisted preferences
        store.clearOrganizationCache("contoso-org")
        assertNull(store.loadFilterPreferences("contoso-org"))
    }
}
