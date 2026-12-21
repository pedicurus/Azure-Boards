package com.example.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.EncryptedTokenStore
import com.example.data.local.WorkItemLocalStore
import com.example.data.model.CachedFilterPreferences
import com.example.data.model.CachedOrganizationMetadata
import com.example.data.model.CachedProjectField
import com.example.data.model.RawWorkItem
import com.example.data.repository.AzureWorkItemParser
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CustomFilterPersistenceAndParsingTest {

    private lateinit var context: Context
    private lateinit var tokenStore: EncryptedTokenStore
    private lateinit var localStore: WorkItemLocalStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        tokenStore = EncryptedTokenStore(context)
        localStore = WorkItemLocalStore(context, tokenStore)
        localStore.clearAllCaches()
    }

    @After
    fun tearDown() {
        localStore.clearAllCaches()
        tokenStore.destroyAllKeys()
    }

    @Test
    fun `parseAndLinkRawWorkItems extracts sanitized built-in extra date and custom fields`() {
        val raw = RawWorkItem(
            id = 101,
            fields = mapOf(
                "System.Title" to "Ship type-aware filters",
                "System.WorkItemType" to "Feature",
                "System.State" to "Active",
                "System.TeamProject" to "Mobile",
                "System.Tags" to "UX; Filters",
                "System.CreatedDate" to "2026-05-01T09:15:00Z",
                "System.ChangedDate" to "2026-05-10T18:30:00Z",
                "Microsoft.VSTS.Common.Priority" to 1,
                "Microsoft.VSTS.Scheduling.DueDate" to "2026-06-01T00:00:00Z",
                "System.CreatedBy" to mapOf("displayName" to "Dana Dev"),
                "System.Reason" to "Approved",
                "Custom.Customer" to "<i>Acme Corp</i>",
                "Custom.ReleaseWave" to 2.0,
                "Custom.IsCustomerFacing" to true,
                "Custom.LaunchDate" to "2026-07-15T12:00:00Z",
                "WEF_12345_Kanban.Column" to "In Progress"
            )
        )

        val parsed = AzureWorkItemParser.parseAndLinkRawWorkItems(listOf(raw)).single()

        assertEquals(listOf("UX", "Filters"), parsed.tags)
        assertEquals(1, parsed.priority)
        assertEquals("2026-05-01T09:15:00Z", parsed.createdDate)
        assertEquals("2026-05-10T18:30:00Z", parsed.changedDate)
        assertEquals("2026-06-01T00:00:00Z", parsed.customFields["Microsoft.VSTS.Scheduling.DueDate"])
        assertEquals("Dana Dev", parsed.customFields["System.CreatedBy"])
        assertEquals("Approved", parsed.customFields["System.Reason"])
        assertEquals("Acme Corp", parsed.customFields["Custom.Customer"])
        assertEquals("2", parsed.customFields["Custom.ReleaseWave"])
        assertEquals("True", parsed.customFields["Custom.IsCustomerFacing"])
        assertEquals("2026-07-15T12:00:00Z", parsed.customFields["Custom.LaunchDate"])
        assertFalse(parsed.customFields.containsKey("WEF_12345_Kanban.Column"))
    }

    @Test
    fun `filter preferences and typed field metadata are encrypted at rest and wiped on org removal`() = runBlocking {
        val prefs = CachedFilterPreferences(
            organization = "contoso",
            activeFiltersByProject = mapOf(
                "projectalpha" to listOf("System.AssignedTo", "System.Tags", "Custom.SecretCustomer"),
                "projectbeta" to listOf("System.AreaPath", "Custom.ReleaseWave")
            )
        )
        val metadata = CachedOrganizationMetadata(
            organization = "contoso",
            fieldsByProject = mapOf(
                "projectalpha" to listOf(
                    CachedProjectField(
                        referenceName = "Custom.Region",
                        displayName = "Region",
                        fieldType = "string",
                        isIdentity = false,
                        isPicklist = true,
                        picklistId = "12345678-1234-1234-1234-1234567890ab"
                    ),
                    CachedProjectField(
                        referenceName = "Custom.Owner",
                        displayName = "Owner",
                        fieldType = "string",
                        isIdentity = true,
                        isPicklist = false,
                        picklistId = null
                    )
                )
            ),
            schemaVersion = CachedOrganizationMetadata.CURRENT_SCHEMA_VERSION
        )

        localStore.saveFilterPreferences(prefs)
        localStore.saveMetadata(metadata)

        val cacheFile = File(File(context.filesDir, "azure_work_items_cache"), "filters_contoso.json")
        assertTrue("Encrypted filter preferences file should exist", cacheFile.exists())
        val rawFileText = cacheFile.readBytes().toString(Charsets.UTF_8)
        assertFalse(
            "Custom field names must be encrypted on disk, not stored in plaintext",
            rawFileText.contains("Custom.SecretCustomer")
        )

        val freshStore = WorkItemLocalStore(context, tokenStore)
        val restored = freshStore.loadFilterPreferences("contoso")
        assertNotNull(restored)
        assertEquals(
            listOf("System.AssignedTo", "System.Tags", "Custom.SecretCustomer"),
            restored?.activeFiltersByProject?.get("projectalpha")
        )
        assertEquals(
            listOf("System.AreaPath", "Custom.ReleaseWave"),
            restored?.activeFiltersByProject?.get("projectbeta")
        )

        val restoredMeta = freshStore.loadMetadata("contoso")
        val restoredFields = restoredMeta?.fieldsByProject?.get("projectalpha").orEmpty()
        assertEquals(2, restoredFields.size)
        assertTrue(restoredFields[0].isPicklist)
        assertEquals("12345678-1234-1234-1234-1234567890ab", restoredFields[0].picklistId)
        assertTrue(restoredFields[1].isIdentity)
        assertEquals(CachedOrganizationMetadata.CURRENT_SCHEMA_VERSION, restoredMeta?.schemaVersion)

        freshStore.clearOrganizationCache("contoso")
        assertFalse("Filter preferences file must be deleted when org is removed", cacheFile.exists())
        assertNull(freshStore.loadFilterPreferences("contoso"))
        assertNull(freshStore.loadMetadata("contoso"))
    }
}
