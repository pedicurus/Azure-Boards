package com.example.ui.screens

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import com.example.data.model.OrganizationAccount
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AzureBoardsSettingsDialogTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `settings dialog omits active organization subtitle and item count`() {
        composeTestRule.setContent {
            MyApplicationTheme {
                AzureBoardsSettingsDialog(
                    activeOrganization = "Contoso",
                    organizations = listOf(
                        OrganizationAccount(
                            organization = "Contoso",
                            pat = "",
                            isRemembered = true
                        )
                    ),
                    defaultOrganization = "Contoso",
                    defaultOrgProjects = listOf("Core"),
                    availableProjects = listOf("Core"),
                    projectsByOrg = mapOf("Contoso" to listOf("Core")),
                    defaultProjectsByOrg = mapOf("Contoso" to "Core"),
                    defaultProject = "Core",
                    selectedProject = "Core",
                    onDismiss = {},
                    onSwitchOrganization = {},
                    onDefaultOrganizationSelect = {},
                    onDefaultProjectSelect = {},
                    onDefaultProjectForOrgSelect = { _, _ -> },
                    onSaveOrganizationAccount = { _, _, _, _, _ -> },
                    onRemoveOrganization = {},
                    onRefresh = {},
                    onDisconnect = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Azure Boards Settings").assertIsDisplayed()
        composeTestRule.onNodeWithText("Organizations").assertIsDisplayed()
        composeTestRule.onNodeWithText("Contoso").assertIsDisplayed()
        composeTestRule.onNodeWithText("Active Organization", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("items", substring = true, ignoreCase = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Saved on device", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Session only", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Active", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Default Project").assertIsDisplayed()
    }

    @Test
    fun `multi-org settings dialog omits org status lines and uses Default Project heading`() {
        composeTestRule.setContent {
            MyApplicationTheme {
                AzureBoardsSettingsDialog(
                    activeOrganization = "Contoso",
                    organizations = listOf(
                        OrganizationAccount(
                            organization = "Contoso",
                            pat = "",
                            isRemembered = true
                        ),
                        OrganizationAccount(
                            organization = "Fabrikam",
                            pat = "",
                            isRemembered = false
                        )
                    ),
                    defaultOrganization = "Contoso",
                    defaultOrgProjects = listOf("Core"),
                    availableProjects = listOf("Core"),
                    projectsByOrg = mapOf(
                        "Contoso" to listOf("Core"),
                        "Fabrikam" to listOf("Mobile")
                    ),
                    defaultProjectsByOrg = mapOf(
                        "Contoso" to "Core",
                        "Fabrikam" to "Mobile"
                    ),
                    defaultProject = "Core",
                    selectedProject = "Core",
                    onDismiss = {},
                    onSwitchOrganization = {},
                    onDefaultOrganizationSelect = {},
                    onDefaultProjectSelect = {},
                    onDefaultProjectForOrgSelect = { _, _ -> },
                    onSaveOrganizationAccount = { _, _, _, _, _ -> },
                    onRemoveOrganization = {},
                    onRefresh = {},
                    onDisconnect = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        assertTrue(
            composeTestRule.onAllNodesWithText("Contoso").fetchSemanticsNodes().isNotEmpty()
        )
        assertTrue(
            composeTestRule.onAllNodesWithText("Fabrikam").fetchSemanticsNodes().isNotEmpty()
        )
        composeTestRule.onNodeWithText("Saved on device", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Session only", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Active", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Default: ", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Default Project per Organization").assertDoesNotExist()
        composeTestRule.onAllNodesWithText("Contoso").onFirst().assertIsDisplayed()
        composeTestRule.onNodeWithText("Default Project").performScrollTo().assertIsDisplayed()
        composeTestRule
            .onNodeWithText("Choose the default project for each organization:")
            .performScrollTo()
            .assertIsDisplayed()
    }
}
