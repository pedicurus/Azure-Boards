package com.example.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.example.domain.WorkItemFilterModels.BooleanFilterOption
import com.example.domain.WorkItemFilterModels.DateFilterPreset
import com.example.domain.WorkItemFilterModels.FieldFilterValue
import com.example.domain.WorkItemFilterModels.FilterFieldDefinition
import com.example.domain.WorkItemFilterModels.FilterFieldKind
import com.example.domain.WorkItemFilterModels.FilterFieldValueOptions
import com.example.domain.WorkItemFilterPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CustomizableFiltersUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val assignedToField = WorkItemFilterPolicy.CORE_BUILT_IN_DEFINITIONS.first {
        it.referenceName == WorkItemFilterPolicy.FIELD_ASSIGNED_TO
    }
    private val createdDateField = WorkItemFilterPolicy.CORE_BUILT_IN_DEFINITIONS.first {
        it.referenceName == WorkItemFilterPolicy.FIELD_CREATED_DATE
    }
    private val customPicklistField = FilterFieldDefinition(
        referenceName = "Custom.Region",
        displayName = "Region",
        isCustom = true,
        kind = FilterFieldKind.PICKLIST
    )
    private val customBooleanField = FilterFieldDefinition(
        referenceName = "Custom.IsEscalated",
        displayName = "Is Escalated",
        isCustom = true,
        kind = FilterFieldKind.BOOLEAN
    )
    private val effortNumberField = FilterFieldDefinition(
        referenceName = "Microsoft.VSTS.Scheduling.Effort",
        displayName = "Effort",
        isCustom = false,
        kind = FilterFieldKind.NUMBER
    )

    @Test
    fun `filters bar starts hidden by default while type and state stay visible and customize adds custom picklist`() {
        val availableFields = WorkItemFilterPolicy.CORE_BUILT_IN_DEFINITIONS + customPicklistField + customBooleanField
        var activeFields by mutableStateOf(WorkItemFilterPolicy.DEFAULT_BUILT_IN_DEFINITIONS)

        composeTestRule.setContent {
            Column(modifier = Modifier.fillMaxSize()) {
                HomeFiltersAndCapsulesSection(
                    selectedProject = "Mobile",
                    availableProjects = listOf("Mobile"),
                    selectedArea = null,
                    availableAreas = listOf("Mobile"),
                    selectedIteration = null,
                    availableIterations = listOf("Mobile\\Sprint 1"),
                    selectedType = "Feature",
                    availableTypes = listOf("Epic", "Feature"),
                    selectedState = "All",
                    availableStates = listOf("All", "Active"),
                    activeFilterFields = activeFields,
                    availableFilterFields = availableFields,
                    onProjectSelect = {},
                    onAreaSelect = {},
                    onIterationSelect = {},
                    onToggleActiveFilterField = { ref ->
                        val nextRefs = WorkItemFilterPolicy.toggleFilterRef(
                            activeFields.map { it.referenceName },
                            ref
                        ).first
                        activeFields = WorkItemFilterPolicy.resolveActiveFilterFields(availableFields, nextRefs)
                    },
                    onTypeSelect = {},
                    onStateSelect = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        // Filters start collapsed by default while Type and State rows stay visible.
        composeTestRule.onNodeWithTag("home_combined_filters_section").assertDoesNotExist()
        composeTestRule.onNodeWithText("Show Filters").assertIsDisplayed()
        composeTestRule.onNodeWithTag("type_filter_Feature").assertIsDisplayed()
        composeTestRule.onNodeWithTag("state_filter_Active").assertIsDisplayed()

        // Tap Show Filters to reveal the customizable filter bar.
        composeTestRule.onNodeWithTag("toggle_filters_visibility_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("home_combined_filters_section").assertIsDisplayed()

        composeTestRule.onNodeWithTag("customize_filters_button").assertIsDisplayed()
        val customizeLeft = composeTestRule.onNodeWithTag("customize_filters_button")
            .fetchSemanticsNode().boundsInRoot.left
        val firstFilterLeft = composeTestRule.onNodeWithTag("home_filter_button_System.AssignedTo")
            .fetchSemanticsNode().boundsInRoot.left
        assertTrue(
            "+ Filters button should appear before the first active filter chip",
            customizeLeft < firstFilterLeft
        )

        composeTestRule.onNodeWithTag("customize_filters_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("customize_filters_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag(
            "customize_filter_type_badge_System.AssignedTo",
            useUnmergedTree = true
        ).assertIsDisplayed()
        composeTestRule.onNodeWithTag("customize_filters_list")
            .performScrollToNode(hasTestTag("customize_filter_row_Custom.Region"))
        composeTestRule.onNodeWithTag(
            "customize_filter_type_badge_Custom.Region",
            useUnmergedTree = true
        ).assertIsDisplayed()
        composeTestRule.onNodeWithTag("customize_filter_row_Custom.Region").performClick()
        composeTestRule.onNodeWithTag("customize_filters_done_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("home_filter_button_Custom.Region")
            .performScrollTo()
            .assertIsDisplayed()
        assertTrue(activeFields.any { it.referenceName == "Custom.Region" })
    }

    @Test
    fun `identity multi-select filter allows picking multiple people including Unassigned`() {
        var appliedFilters by mutableStateOf<Map<String, FieldFilterValue>>(emptyMap())

        composeTestRule.setContent {
            Column(modifier = Modifier.fillMaxSize()) {
                HomeFiltersAndCapsulesSection(
                    selectedProject = "Mobile",
                    availableProjects = listOf("Mobile"),
                    selectedArea = null,
                    availableAreas = emptyList(),
                    selectedIteration = null,
                    availableIterations = emptyList(),
                    selectedType = "Feature",
                    availableTypes = listOf("Feature"),
                    selectedState = "All",
                    availableStates = listOf("All"),
                    activeFilterFields = listOf(assignedToField),
                    availableFilterFields = listOf(assignedToField),
                    selectedFieldFilters = appliedFilters,
                    filterOptionsByField = mapOf(
                        WorkItemFilterPolicy.FIELD_ASSIGNED_TO to FilterFieldValueOptions(
                            values = listOf("Alice", "Bob"),
                            hasUnsetItems = true
                        )
                    ),
                    onProjectSelect = {},
                    onAreaSelect = {},
                    onIterationSelect = {},
                    onFieldFilterChange = { ref, value ->
                        appliedFilters = if (value == null) appliedFilters - ref else appliedFilters + (ref to value)
                    },
                    onTypeSelect = {},
                    onStateSelect = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("toggle_filters_visibility_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("home_filter_button_System.AssignedTo").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("multi_filter_option_Alice").performClick()
        composeTestRule.onNodeWithTag("multi_filter_option_not_set").performClick()
        composeTestRule.onNodeWithTag("multi_filter_apply_button").performClick()
        composeTestRule.waitForIdle()

        assertEquals(
            FieldFilterValue.MultiSelect(setOf("Alice", WorkItemFilterPolicy.VALUE_NOT_SET)),
            appliedFilters[WorkItemFilterPolicy.FIELD_ASSIGNED_TO]
        )
        composeTestRule.onNodeWithText("Assigned To (2)").assertIsDisplayed()
    }

    @Test
    fun `picklist boolean number and date filters each open their type-specific controls`() {
        var appliedFilters by mutableStateOf<Map<String, FieldFilterValue>>(emptyMap())
        val activeFields = listOf(customPicklistField, customBooleanField, effortNumberField, createdDateField)

        composeTestRule.setContent {
            Column(modifier = Modifier.fillMaxSize()) {
                HomeFiltersAndCapsulesSection(
                    selectedProject = "Mobile",
                    availableProjects = listOf("Mobile"),
                    selectedArea = null,
                    availableAreas = emptyList(),
                    selectedIteration = null,
                    availableIterations = emptyList(),
                    selectedType = "Feature",
                    availableTypes = listOf("Feature"),
                    selectedState = "All",
                    availableStates = listOf("All"),
                    activeFilterFields = activeFields,
                    availableFilterFields = activeFields,
                    selectedFieldFilters = appliedFilters,
                    filterOptionsByField = mapOf(
                        "Custom.Region" to FilterFieldValueOptions(
                            values = listOf("EMEA", "APAC"),
                            hasUnsetItems = true
                        )
                    ),
                    onProjectSelect = {},
                    onAreaSelect = {},
                    onIterationSelect = {},
                    onFieldFilterChange = { ref, value ->
                        appliedFilters = if (value == null) appliedFilters - ref else appliedFilters + (ref to value)
                    },
                    onTypeSelect = {},
                    onStateSelect = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("toggle_filters_visibility_button").performClick()
        composeTestRule.waitForIdle()

        // 1. Custom dropdown picklist multi-select dialog.
        composeTestRule.onNodeWithTag("home_filter_button_Custom.Region").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("multi_filter_option_EMEA").performClick()
        composeTestRule.onNodeWithTag("multi_filter_apply_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(
            FieldFilterValue.MultiSelect(setOf("EMEA")),
            appliedFilters["Custom.Region"]
        )
        composeTestRule.onNodeWithText("Region: EMEA").assertIsDisplayed()

        // 2. Boolean single-select dialog applies on one tap.
        composeTestRule.onNodeWithTag("home_filter_button_Custom.IsEscalated").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("boolean_filter_option_yes").performClick()
        composeTestRule.waitForIdle()
        assertEquals(
            FieldFilterValue.BooleanChoice(BooleanFilterOption.YES),
            appliedFilters["Custom.IsEscalated"]
        )
        composeTestRule.onNodeWithText("Is Escalated: Yes").assertIsDisplayed()

        // 3. Number filter Range mode (Min 3 to Max 8).
        composeTestRule.onNodeWithTag("home_filter_button_Microsoft.VSTS.Scheduling.Effort")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("number_filter_min_input").performTextInput("3")
        composeTestRule.onNodeWithTag("number_filter_max_input").performTextInput("8")
        composeTestRule.onNodeWithTag("number_filter_apply_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(
            FieldFilterValue.NumberFilter(minValue = 3.0, maxValue = 8.0),
            appliedFilters["Microsoft.VSTS.Scheduling.Effort"]
        )
        composeTestRule.onNodeWithText("Effort: 3–8").assertIsDisplayed()

        // 4. Date filter with quick preset Last 7 days.
        composeTestRule.onNodeWithTag("home_filter_button_System.CreatedDate").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("date_filter_preset_last_7").performClick()
        composeTestRule.onNodeWithTag("date_filter_apply_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(
            FieldFilterValue.DateFilter(preset = DateFilterPreset.LAST_7_DAYS),
            appliedFilters["System.CreatedDate"]
        )
        composeTestRule.onNodeWithText("Created Date: Last 7d").assertIsDisplayed()
    }
}
