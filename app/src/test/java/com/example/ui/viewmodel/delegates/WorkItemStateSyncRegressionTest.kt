package com.example.ui.viewmodel.delegates

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.data.api.AzureDevOpsClient
import com.example.data.api.AzureDevOpsService
import com.example.data.local.WorkItemLocalStore
import com.example.data.model.OrganizationAccount
import com.example.data.model.RawWorkItem
import com.example.data.model.WiqlQueryRequest
import com.example.data.model.WiqlQueryResult
import com.example.data.model.WiqlWorkItemReference
import com.example.data.model.WorkItem
import com.example.data.model.WorkItemsBatchResponse
import com.example.data.repository.AzureDevOpsRepository
import com.example.di.SessionManager
import com.example.ui.ConnectionStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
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
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import retrofit2.Response
import java.lang.reflect.Proxy
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Regression tests reproducing board state desynchronization bugs:
 * 1. Stale background hydration overwriting a freshly saved state change.
 * 2. Delta refresh dropping cached updates past the 60-item cap and missing midnight timezone edges.
 * 3. Save request timeout reverting the board even when the server applied the state change.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkItemStateSyncRegressionTest {

    private lateinit var application: Application
    private lateinit var localStore: WorkItemLocalStore
    private lateinit var repository: AzureDevOpsRepository
    private lateinit var sessionManager: SessionManager
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        AzureDevOpsClient.clearServiceCache()
        AzureDevOpsRepository.clearKnownIdentitiesForTesting()
        localStore = WorkItemLocalStore(application)
        localStore.clearAllCaches()
        repository = AzureDevOpsRepository(application)
        repository.clearCredentials()
        sessionManager = SessionManager(repository)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        scope.cancel()
        repository.clearCredentials()
        localStore.clearAllCaches()
        AzureDevOpsClient.clearServiceCache()
        AzureDevOpsRepository.clearKnownIdentitiesForTesting()
    }

    private fun configureAccount(org: String, pat: String) {
        val account = OrganizationAccount(org, pat, isRemembered = true)
        sessionManager.updateOrganizations(listOf(account))
        sessionManager.updateDefaultOrganization(org)
        sessionManager.updateConnectionStatus(ConnectionStatus.Connected(org))
    }

    private fun installFakeService(
        pat: String,
        onPatch: ((workItemId: Int) -> Response<RawWorkItem>)? = null,
        onQueryWiql: ((String) -> Response<WiqlQueryResult>)? = null,
        onGetWorkItems: ((String) -> Response<WorkItemsBatchResponse>)? = null
    ) {
        val service = Proxy.newProxyInstance(
            AzureDevOpsService::class.java.classLoader,
            arrayOf(AzureDevOpsService::class.java)
        ) { _, method, args ->
            when (method.name) {
                "updateWorkItem" -> {
                    val id = args[1] as Int
                    onPatch?.invoke(id)
                        ?: Response.error(500, "{}".toResponseBody("application/json".toMediaType()))
                }
                "queryWorkItems" -> {
                    val req = args[2] as WiqlQueryRequest
                    onQueryWiql?.invoke(req.query) ?: Response.success(WiqlQueryResult(emptyList()))
                }
                "getWorkItems" -> {
                    val ids = args[1] as String
                    onGetWorkItems?.invoke(ids) ?: Response.success(WorkItemsBatchResponse(0, emptyList()))
                }
                else -> Response.error<Any>(404, "{}".toResponseBody("application/json".toMediaType()))
            }
        } as AzureDevOpsService

        val cacheKey = java.security.MessageDigest.getInstance("SHA-256")
            .digest(pat.trim().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val serviceCacheField = AzureDevOpsClient::class.java.getDeclaredField("serviceCache")
        serviceCacheField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val cache = serviceCacheField.get(AzureDevOpsClient) as ConcurrentHashMap<String, AzureDevOpsService>
        cache[cacheKey] = service
    }

    private fun buildRawWorkItem(
        id: Int,
        title: String = "Task #$id",
        state: String = "Active",
        changedDate: String = "2026-12-19T10:00:00Z",
        rev: Int? = null
    ): RawWorkItem {
        val fields = mutableMapOf<String, Any?>(
            "System.Title" to title,
            "System.WorkItemType" to "Task",
            "System.State" to state,
            "System.TeamProject" to "Core",
            "System.ChangedDate" to changedDate
        )
        if (rev != null) {
            fields["System.Rev"] = rev
        }
        return RawWorkItem(id = id, fields = fields)
    }

    private suspend fun waitUntil(timeoutMs: Long = 3000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            delay(20L)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `stale background sync arriving after successful state PATCH must not revert board UI`() = runBlocking {
        val org = "contoso"
        val pat = "pat-stale-merge-regression"
        configureAccount(org, pat)

        val originalItem = WorkItem(
            id = 701,
            title = "Ship state sync fix",
            workItemType = "Task",
            state = "Active",
            teamProject = "Core",
            changedDate = "2026-12-19T10:00:00Z"
        )

        installFakeService(
            pat = pat,
            onPatch = { id ->
                Response.success(
                    buildRawWorkItem(
                        id = id,
                        title = originalItem.title,
                        state = "Done",
                        changedDate = "2026-12-20T00:05:00Z",
                        rev = 6
                    )
                )
            }
        )

        val allItems = MutableStateFlow(listOf(originalItem))
        val processDelegate = WorkItemProcessDelegate(repository)
        val filterDelegate = WorkItemFilterDelegate(
            scope = scope,
            sessionManager = sessionManager,
            repository = repository,
            processDelegate = processDelegate,
            allWorkItems = allItems,
            workItemsOrg = MutableStateFlow(org),
            onEnsureProjectProcessLoaded = {}
        )
        lateinit var hierarchyDelegate: WorkItemHierarchyDelegate
        val crudDelegate = WorkItemCrudDelegate(
            scope = scope,
            sessionManager = sessionManager,
            repository = repository,
            allWorkItems = allItems,
            filterDelegate = filterDelegate,
            onSyncSelectedWorkItem = { hierarchyDelegate.syncSelectedIfMatches(it) },
            onPersistSnapshot = {},
            getCurrentSelectedWorkItem = { hierarchyDelegate.selectedWorkItem.value }
        )
        hierarchyDelegate = WorkItemHierarchyDelegate(
            application = application,
            scope = scope,
            sessionManager = sessionManager,
            repository = repository,
            allWorkItems = allItems,
            filterDelegate = filterDelegate,
            processDelegate = processDelegate,
            crudDelegate = crudDelegate,
            onPersistSnapshot = {}
        )
        val streamDelegate = WorkItemStreamDelegate(
            scope = scope,
            sessionManager = sessionManager,
            repository = repository,
            allWorkItems = allItems,
            workItemsOrg = MutableStateFlow(org),
            filterDelegate = filterDelegate,
            processDelegate = processDelegate,
            crudDelegate = crudDelegate,
            hierarchyDelegate = hierarchyDelegate
        )
        crudDelegate.recordServerSyncedItem(originalItem)
        hierarchyDelegate.setSelectedWorkItem(originalItem)

        // User changes state to Done and server PATCH completes, clearing pendingDirty.
        crudDelegate.updateWorkItem(originalItem.copy(state = "Done"))
        waitUntil { !crudDelegate.isPendingDirty(701) }
        assertEquals("Done", allItems.value.first { it.id == 701 }.state)

        // An in-flight background sync (e.g. notifications or startup delta) returns the pre-PATCH snapshot.
        val staleBackgroundSnapshot = originalItem.copy(
            state = "Active",
            changedDate = "2026-12-19T10:00:00Z"
        )
        streamDelegate.mergeHydratedWorkItemsSuspend(listOf(staleBackgroundSnapshot))

        assertEquals(
            "Stale background snapshot must not revert confirmed state on the board",
            "Done",
            allItems.value.first { it.id == 701 }.state
        )
        assertEquals(
            "Stale background snapshot must not revert confirmed state in detail sheet",
            "Done",
            hierarchyDelegate.selectedWorkItem.value?.state
        )
    }

    @Test
    fun `delta refresh hydrates more than 60 changed items and applies 1-day timezone buffer`() = runBlocking {
        val org = "contoso"
        val pat = "pat-delta-cap-regression"
        configureAccount(org, pat)

        val cachedItems = (1..75).map { id ->
            WorkItem(
                id = id,
                title = "Cached #$id",
                workItemType = "Task",
                state = "Active",
                teamProject = "Core",
                changedDate = "2026-12-20T00:10:00Z"
            )
        }
        val recordedQueries = CopyOnWriteArrayList<String>()

        installFakeService(
            pat = pat,
            onQueryWiql = { query ->
                recordedQueries.add(query)
                Response.success(
                    WiqlQueryResult(
                        workItems = (1..75).map { WiqlWorkItemReference(id = it) }
                    )
                )
            },
            onGetWorkItems = { idsParam ->
                val ids = idsParam.split(",").mapNotNull { it.trim().toIntOrNull() }
                val rawItems = ids.map { id ->
                    buildRawWorkItem(
                        id = id,
                        title = "Cached #$id",
                        state = "Done",
                        changedDate = "2026-12-20T01:00:00Z",
                        rev = 2
                    )
                }
                Response.success(WorkItemsBatchResponse(rawItems.size, rawItems))
            }
        )

        val result = repository.syncDeltaAndQueueRemaining(
            organization = org,
            pat = pat,
            cachedItems = cachedItems
        )

        assertTrue("Delta sync should succeed", result.isSuccess)
        val delta = result.getOrThrow()
        assertEquals(
            "All 75 modified cached items must be hydrated, not capped at 60",
            75,
            delta.updatedOrNewItems.size
        )
        assertTrue(
            "Item #75 must reflect updated server state Done",
            delta.updatedOrNewItems.any { it.id == 75 && it.state == "Done" }
        )

        val changedDateQuery = recordedQueries.firstOrNull { it.contains("[System.ChangedDate] >=") }
        assertNotNull("Expected delta ChangedDate WIQL query", changedDateQuery)
        assertTrue(
            "Delta watermark must subtract 1 UTC day (2026-12-19) for WIQL timezone safety, got: $changedDateQuery",
            changedDateQuery!!.contains("2026-12-19")
        )
    }

    @Test
    fun `PATCH timeout keeps new state when server verification confirms the change landed`() = runBlocking {
        val org = "contoso"
        val pat = "pat-timeout-verify-landed"
        configureAccount(org, pat)

        val originalItem = WorkItem(
            id = 801,
            title = "Flaky network state update",
            workItemType = "Task",
            state = "Active",
            teamProject = "Core",
            changedDate = "2026-12-19T10:00:00Z"
        )

        installFakeService(
            pat = pat,
            onPatch = {
                throw SocketTimeoutException("Read timed out after server committed PATCH")
            },
            onGetWorkItems = {
                Response.success(
                    WorkItemsBatchResponse(
                        count = 1,
                        value = listOf(
                            buildRawWorkItem(
                                id = 801,
                                title = originalItem.title,
                                state = "Done",
                                changedDate = "2026-12-20T00:20:00Z",
                                rev = 4
                            )
                        )
                    )
                )
            }
        )

        val allItems = MutableStateFlow(listOf(originalItem))
        val selectedItem = MutableStateFlow<WorkItem?>(originalItem)
        val processDelegate = WorkItemProcessDelegate(repository)
        val filterDelegate = WorkItemFilterDelegate(
            scope = scope,
            sessionManager = sessionManager,
            repository = repository,
            processDelegate = processDelegate,
            allWorkItems = allItems,
            workItemsOrg = MutableStateFlow(org),
            onEnsureProjectProcessLoaded = {}
        )
        val crudDelegate = WorkItemCrudDelegate(
            scope = scope,
            sessionManager = sessionManager,
            repository = repository,
            allWorkItems = allItems,
            filterDelegate = filterDelegate,
            onSyncSelectedWorkItem = { selectedItem.value = it },
            onPersistSnapshot = {}
        )
        crudDelegate.recordServerSyncedItem(originalItem)

        crudDelegate.updateWorkItem(originalItem.copy(state = "Done"))
        waitUntil { !crudDelegate.isPendingDirty(801) }

        assertEquals(
            "Board must keep Done when server verification confirms the timed-out PATCH landed",
            "Done",
            allItems.value.first { it.id == 801 }.state
        )
        assertEquals("Done", selectedItem.value?.state)
        assertNull("No error banner should appear when server confirms the change", sessionManager.errorMessage.value)
        assertFalse(crudDelegate.isPendingDirty(801))
    }

    @Test
    fun `PATCH timeout reverts UI and shows error when server still has old state`() = runBlocking {
        val org = "contoso"
        val pat = "pat-timeout-verify-not-landed"
        configureAccount(org, pat)

        val originalItem = WorkItem(
            id = 802,
            title = "Dropped request never reached server",
            workItemType = "Task",
            state = "Active",
            teamProject = "Core",
            rev = 3,
            changedDate = "2026-12-19T10:00:00Z"
        )

        installFakeService(
            pat = pat,
            onPatch = {
                throw SocketTimeoutException("Connect timed out")
            },
            onGetWorkItems = {
                Response.success(
                    WorkItemsBatchResponse(
                        count = 1,
                        value = listOf(
                            buildRawWorkItem(
                                id = 802,
                                title = originalItem.title,
                                state = "Active",
                                changedDate = "2026-12-19T10:00:00Z",
                                rev = 3
                            )
                        )
                    )
                )
            }
        )

        val allItems = MutableStateFlow(listOf(originalItem))
        val selectedItem = MutableStateFlow<WorkItem?>(originalItem)
        val processDelegate = WorkItemProcessDelegate(repository)
        val filterDelegate = WorkItemFilterDelegate(
            scope = scope,
            sessionManager = sessionManager,
            repository = repository,
            processDelegate = processDelegate,
            allWorkItems = allItems,
            workItemsOrg = MutableStateFlow(org),
            onEnsureProjectProcessLoaded = {}
        )
        val crudDelegate = WorkItemCrudDelegate(
            scope = scope,
            sessionManager = sessionManager,
            repository = repository,
            allWorkItems = allItems,
            filterDelegate = filterDelegate,
            onSyncSelectedWorkItem = { selectedItem.value = it },
            onPersistSnapshot = {}
        )
        crudDelegate.recordServerSyncedItem(originalItem)

        crudDelegate.updateWorkItem(originalItem.copy(state = "Done"))
        waitUntil { !crudDelegate.isPendingDirty(802) }

        assertEquals("Active", allItems.value.first { it.id == 802 }.state)
        assertEquals("Active", selectedItem.value?.state)
        assertNotNull("Error banner should be shown when server confirms edit did not land", sessionManager.errorMessage.value)
    }

    @Test
    fun `PATCH HTTP 403 reverts immediately without extra server verification GET`() = runBlocking {
        val org = "contoso"
        val pat = "pat-http-403-no-verify"
        configureAccount(org, pat)

        val originalItem = WorkItem(
            id = 803,
            title = "Permission denied update",
            workItemType = "Task",
            state = "Active",
            teamProject = "Core",
            rev = 2,
            changedDate = "2026-12-19T10:00:00Z"
        )
        var getCallCount = 0

        installFakeService(
            pat = pat,
            onPatch = {
                Response.error(403, "{\"message\":\"Forbidden\"}".toResponseBody("application/json".toMediaType()))
            },
            onGetWorkItems = {
                getCallCount++
                Response.success(WorkItemsBatchResponse(0, emptyList()))
            }
        )

        val allItems = MutableStateFlow(listOf(originalItem))
        val processDelegate = WorkItemProcessDelegate(repository)
        val filterDelegate = WorkItemFilterDelegate(
            scope = scope,
            sessionManager = sessionManager,
            repository = repository,
            processDelegate = processDelegate,
            allWorkItems = allItems,
            workItemsOrg = MutableStateFlow(org),
            onEnsureProjectProcessLoaded = {}
        )
        val crudDelegate = WorkItemCrudDelegate(
            scope = scope,
            sessionManager = sessionManager,
            repository = repository,
            allWorkItems = allItems,
            filterDelegate = filterDelegate,
            onSyncSelectedWorkItem = {},
            onPersistSnapshot = {}
        )
        crudDelegate.recordServerSyncedItem(originalItem)

        crudDelegate.updateWorkItem(originalItem.copy(state = "Done"))
        waitUntil { !crudDelegate.isPendingDirty(803) }

        assertEquals("Active", allItems.value.first { it.id == 803 }.state)
        assertEquals("HTTP 403 rejection should not issue a verification GET", 0, getCallCount)
        assertNotNull(sessionManager.errorMessage.value)
    }

    @Test
    fun `quiet foreground resume sync updates state after cooldown and throttles repeat calls`() = runBlocking {
        val org = "contoso"
        val pat = "pat-quiet-resume-sync"
        configureAccount(org, pat)

        val cachedItem = WorkItem(
            id = 901,
            title = "Updated from web portal",
            workItemType = "Task",
            state = "Active",
            teamProject = "Core",
            rev = 4,
            changedDate = "2026-12-20T00:00:00Z"
        )
        var wiqlQueryCount = 0
        var serverState = "Done"
        var serverRev = 5

        installFakeService(
            pat = pat,
            onQueryWiql = {
                wiqlQueryCount++
                Response.success(WiqlQueryResult(listOf(WiqlWorkItemReference(id = 901))))
            },
            onGetWorkItems = {
                Response.success(
                    WorkItemsBatchResponse(
                        count = 1,
                        value = listOf(
                            buildRawWorkItem(
                                id = 901,
                                title = cachedItem.title,
                                state = serverState,
                                changedDate = "2026-12-20T01:00:00Z",
                                rev = serverRev
                            )
                        )
                    )
                )
            }
        )

        var fakeClockMs = 60_000L
        val allItems = MutableStateFlow(listOf(cachedItem))
        val workItemsOrg = MutableStateFlow<String?>(org)
        val processDelegate = WorkItemProcessDelegate(repository)
        val filterDelegate = WorkItemFilterDelegate(
            scope = scope,
            sessionManager = sessionManager,
            repository = repository,
            processDelegate = processDelegate,
            allWorkItems = allItems,
            workItemsOrg = workItemsOrg,
            onEnsureProjectProcessLoaded = {}
        )
        lateinit var hierarchyDelegate: WorkItemHierarchyDelegate
        val crudDelegate = WorkItemCrudDelegate(
            scope = scope,
            sessionManager = sessionManager,
            repository = repository,
            allWorkItems = allItems,
            filterDelegate = filterDelegate,
            onSyncSelectedWorkItem = { hierarchyDelegate.syncSelectedIfMatches(it) },
            onPersistSnapshot = {}
        )
        hierarchyDelegate = WorkItemHierarchyDelegate(
            application = application,
            scope = scope,
            sessionManager = sessionManager,
            repository = repository,
            allWorkItems = allItems,
            filterDelegate = filterDelegate,
            processDelegate = processDelegate,
            crudDelegate = crudDelegate,
            onPersistSnapshot = {}
        )
        val streamDelegate = WorkItemStreamDelegate(
            scope = scope,
            sessionManager = sessionManager,
            repository = repository,
            allWorkItems = allItems,
            workItemsOrg = workItemsOrg,
            filterDelegate = filterDelegate,
            processDelegate = processDelegate,
            crudDelegate = crudDelegate,
            hierarchyDelegate = hierarchyDelegate,
            elapsedRealtimeProvider = { fakeClockMs },
            resumeSyncCooldownMs = 30_000L
        )
        crudDelegate.recordServerSyncedItem(cachedItem)

        // First foreground resume triggers a quiet delta sync without showing pull-to-refresh spinner.
        streamDelegate.refreshOnForegroundResume()
        waitUntil { allItems.value.first { it.id == 901 }.state == "Done" }
        assertEquals("Done", allItems.value.first { it.id == 901 }.state)
        assertFalse("Quiet resume sync must not trigger pull-to-refresh spinner", streamDelegate.isPullRefreshing.value)
        assertNull(sessionManager.errorMessage.value)
        val queriesAfterFirstResume = wiqlQueryCount

        // Calling again within the 30s cooldown must be throttled.
        fakeClockMs += 10_000L
        serverState = "Closed"
        serverRev = 6
        streamDelegate.refreshOnForegroundResume()
        delay(50L)
        assertEquals("Calls within cooldown must not query server again", queriesAfterFirstResume, wiqlQueryCount)
        assertEquals("Done", allItems.value.first { it.id == 901 }.state)

        // After the 30s cooldown elapses, foreground resume syncs the latest server state.
        fakeClockMs += 25_000L
        streamDelegate.refreshOnForegroundResume()
        waitUntil { allItems.value.first { it.id == 901 }.state == "Closed" }
        assertEquals("Closed", allItems.value.first { it.id == 901 }.state)
    }
}
