package com.example.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.api.AzureDevOpsClient
import com.example.data.api.AzureDevOpsService
import com.example.data.model.RawWorkItem
import com.example.data.model.WorkItem
import com.example.ui.components.ChildFilterCategory
import com.example.ui.components.matchesChildFilter
import com.example.ui.theme.AzureStateActive
import com.example.ui.theme.AzureStateClosed
import com.example.ui.theme.AzureStateProposed
import com.example.ui.theme.getAzureStateColor
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DynamicProcessMetadataTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        AzureProcessMetadataRepository.clearStateCategoryCacheForTesting()
    }

    @After
    fun tearDown() {
        AzureProcessMetadataRepository.clearStateCategoryCacheForTesting()
    }

    @Test
    fun `unregistered states default neutrally without guessing or polluting cache`() {
        val repo = AzureProcessMetadataRepository(context)

        // Even standard English names are not guessed before server metadata registers them.
        assertEquals(
            AzureProcessMetadataRepository.CATEGORY_PROPOSED,
            repo.resolveStateCategory("Active")
        )
        assertTrue(
            AzureProcessMetadataRepository.getKnownStateNamesForCategory(
                AzureProcessMetadataRepository.CATEGORY_IN_PROGRESS
            ).isEmpty()
        )
        assertTrue(
            AzureProcessMetadataRepository.getKnownStateNamesForCategory(
                AzureProcessMetadataRepository.CATEGORY_PROPOSED
            ).isEmpty()
        )

        // Once server metadata registers a custom or localized state, lookups immediately reflect it.
        AzureProcessMetadataRepository.registerStateCategory(
            stateName = "In Review",
            rawCategory = "InProgress",
            project = "CustomProj",
            workItemType = "Change Request"
        )
        assertEquals(
            AzureProcessMetadataRepository.CATEGORY_IN_PROGRESS,
            repo.resolveStateCategory("In Review", "CustomProj", "Change Request")
        )
        assertEquals(
            listOf("In Review"),
            AzureProcessMetadataRepository.getKnownStateNamesForCategory(
                AzureProcessMetadataRepository.CATEGORY_IN_PROGRESS
            )
        )
    }

    @Test
    fun `dynamic WIQL builder returns null for empty input and safely escapes quotes and newlines`() {
        val repo = AzureWorkItemRepository(context)

        assertNull(repo.buildStateCategoryWiqlQuery(emptyList()))
        assertNull(repo.buildStateCategoryWiqlQuery(listOf("   ", "\n")))

        val wiql = repo.buildStateCategoryWiqlQuery(
            listOf("QA's Review", "In\nProgress", "qa's review")
        )
        assertEquals(
            "SELECT [System.Id] FROM WorkItems WHERE [System.State] IN ('QA''s Review', 'In Progress') ORDER BY [System.ChangedDate] DESC",
            wiql
        )
    }

    @Test
    fun `backlog ordering relies on server metadata and observed links without hardcoded type names`() {
        val repo = AzureProcessMetadataRepository(context)

        // Without metadata or links, custom or standard types are not grouped by name guesses.
        assertTrue(
            repo.resolveOrderedBacklogLevels(activeTypes = listOf("Task", "Epic", "Feature")).isEmpty()
        )

        // With observed parent/child links on arbitrary custom types, hierarchy is inferred dynamically.
        val items = listOf(
            WorkItem(id = 1, title = "Root", workItemType = "Initiative Alpha", state = "Draft", childIds = listOf(2)),
            WorkItem(id = 2, title = "Child", workItemType = "Deliverable Beta", state = "Draft", parentId = 1)
        )
        val levels = repo.resolveOrderedBacklogLevels(
            activeTypes = listOf("Deliverable Beta", "Initiative Alpha"),
            projectWorkItems = items
        )
        assertEquals(listOf(listOf("Initiative Alpha"), listOf("Deliverable Beta")), levels)
    }

    @Test
    fun `parser does not invent Task or New when server omits type or state`() {
        val parsed = AzureWorkItemParser.parseAndLinkRawWorkItems(
            listOf(
                RawWorkItem(
                    id = 42,
                    fields = mapOf("System.Title" to "Server item")
                )
            )
        )
        assertEquals(1, parsed.size)
        assertEquals("", parsed.first().workItemType)
        assertEquals("", parsed.first().state)
    }

    @Test
    fun `createWorkItemOnServer omits state patch when desiredState is null and adopts Azure starting state`() = runBlocking {
        val updateCalls = AtomicInteger(0)
        val pat = "pat-dynamic-create-default-state"
        val service = Proxy.newProxyInstance(
            AzureDevOpsService::class.java.classLoader,
            arrayOf(AzureDevOpsService::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "createWorkItem" -> Response.success(
                    RawWorkItem(
                        id = 777,
                        fields = mapOf(
                            "System.Title" to "Custom item",
                            "System.WorkItemType" to "Change Request",
                            "System.State" to "Intake",
                            "System.TeamProject" to "CustomProj"
                        )
                    )
                )
                "updateWorkItem" -> {
                    updateCalls.incrementAndGet()
                    Response.error<Any>(500, "{}".toResponseBody("application/json".toMediaType()))
                }
                else -> Response.error<Any>(404, "{}".toResponseBody("application/json".toMediaType()))
            }
        } as AzureDevOpsService

        val cacheKey = java.security.MessageDigest.getInstance("SHA-256")
            .digest(pat.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val serviceCacheField = AzureDevOpsClient::class.java.getDeclaredField("serviceCache")
        serviceCacheField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val cache = serviceCacheField.get(AzureDevOpsClient) as ConcurrentHashMap<String, AzureDevOpsService>
        cache[cacheKey] = service

        val crudRepo = AzureWorkItemCrudRepository()
        val result = crudRepo.createWorkItemOnServer(
            organization = "contoso",
            pat = pat,
            project = "CustomProj",
            workItemType = "Change Request",
            title = "Custom item",
            desiredState = null
        )

        assertTrue(result.isSuccess)
        assertEquals("Intake", result.getOrThrow().state)
        assertEquals(0, updateCalls.get())
    }

    @Test
    fun `child filter and state colors follow registered server categories dynamically`() {
        // Before registration, custom states default neutrally.
        assertEquals(AzureStateProposed, getAzureStateColor("Ready For QA"))
        assertTrue(matchesChildFilter("Ready For QA", ChildFilterCategory.NOT_STARTED))
        assertFalse(matchesChildFilter("Ready For QA", ChildFilterCategory.IN_PROGRESS))

        AzureProcessMetadataRepository.registerStateCategory("Ready For QA", "InProgress")
        AzureProcessMetadataRepository.registerStateCategory("Shipped", "Completed")

        assertEquals(AzureStateActive, getAzureStateColor("Ready For QA"))
        assertEquals(AzureStateClosed, getAzureStateColor("Shipped"))
        assertTrue(matchesChildFilter("Ready For QA", ChildFilterCategory.IN_PROGRESS))
        assertTrue(matchesChildFilter("Shipped", ChildFilterCategory.DONE))
    }
}
