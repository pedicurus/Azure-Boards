package com.example.ui.viewmodel.delegates

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.data.api.AzureDevOpsClient
import com.example.data.api.AzureDevOpsService
import com.example.data.local.WorkItemLocalStore
import com.example.data.model.AppNotificationItem
import com.example.data.model.CachedNotificationsState
import com.example.data.model.NotificationCategory
import com.example.data.model.OrganizationAccount
import com.example.data.model.RawWorkItem
import com.example.data.model.WiqlQueryResult
import com.example.data.model.WiqlWorkItemReference
import com.example.data.model.WorkItem
import com.example.data.model.WorkItemsBatchResponse
import com.example.data.repository.AzureDevOpsRepository
import com.example.di.SessionManager
import com.example.ui.ConnectionStatus
import com.example.ui.components.applyWorkItemDetailEdits
import com.example.ui.viewmodel.NotificationsViewModel
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Regression tests for changing Assigned To on work items opened from Notifications
 * (Assigned To and Mentioned tabs), covering stale email carryover, authoritative server
 * responses, rollback on failure, partial fallback items, and notification sync races.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NotificationAssigneeUpdateTest {

    private lateinit var application: Application
    private lateinit var localStore: WorkItemLocalStore
    private lateinit var repository: AzureDevOpsRepository
    private lateinit var sessionManager: SessionManager
    private lateinit var scope: CoroutineScope

    private val moshi = Moshi.Builder().build()
    private val patchListAdapter = moshi.adapter<List<Map<String, Any?>>>(
        Types.newParameterizedType(List::class.java, Map::class.java)
    )

    private data class RecordedPatch(
        val workItemId: Int,
        val operations: List<Map<String, Any?>>
    )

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

    private fun readRequestBody(body: RequestBody): String {
        val buffer = Buffer()
        body.writeTo(buffer)
        return buffer.readUtf8()
    }

    private fun installFakeService(
        pat: String,
        onPatch: (workItemId: Int, ops: List<Map<String, Any?>>) -> Response<RawWorkItem>,
        onQueryWiql: ((String) -> Response<WiqlQueryResult>)? = null,
        onGetWorkItems: ((String) -> Response<WorkItemsBatchResponse>)? = null
    ): CopyOnWriteArrayList<RecordedPatch> {
        val recordedPatches = CopyOnWriteArrayList<RecordedPatch>()
        val service = Proxy.newProxyInstance(
            AzureDevOpsService::class.java.classLoader,
            arrayOf(AzureDevOpsService::class.java)
        ) { _, method, args ->
            when (method.name) {
                "updateWorkItem" -> {
                    val id = args[1] as Int
                    val body = args[3] as RequestBody
                    val ops = patchListAdapter.fromJson(readRequestBody(body)).orEmpty()
                    recordedPatches.add(RecordedPatch(id, ops))
                    onPatch(id, ops)
                }
                "queryWorkItems" -> {
                    if (onQueryWiql != null) {
                        val req = args[2] as com.example.data.model.WiqlQueryRequest
                        onQueryWiql(req.query)
                    } else {
                        Response.success(WiqlQueryResult(emptyList()))
                    }
                }
                "getWorkItems" -> {
                    if (onGetWorkItems != null) {
                        val ids = args[1] as String
                        onGetWorkItems(ids)
                    } else {
                        Response.success(WorkItemsBatchResponse(0, emptyList()))
                    }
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
        return recordedPatches
    }

    private fun configureAccount(org: String, pat: String) {
        val account = OrganizationAccount(org, pat, isRemembered = true)
        sessionManager.updateOrganizations(listOf(account))
        sessionManager.updateDefaultOrganization(org)
        sessionManager.updateConnectionStatus(ConnectionStatus.Connected(org))
    }

    private fun buildRawWorkItem(
        id: Int,
        title: String,
        state: String = "Active",
        assignedToName: String? = null,
        assignedToEmail: String? = null,
        assignedToId: String? = null,
        description: String? = null,
        areaPath: String? = "Core",
        iterationPath: String? = "Core\\Sprint 1",
        tags: String? = null,
        changedDate: String = "2026-12-19T12:00:00Z"
    ): RawWorkItem {
        val fields = mutableMapOf<String, Any?>(
            "System.Title" to title,
            "System.WorkItemType" to "Task",
            "System.State" to state,
            "System.TeamProject" to "Core",
            "System.ChangedDate" to changedDate
        )
        if (assignedToName != null) {
            fields["System.AssignedTo"] = mapOf(
                "id" to assignedToId,
                "displayName" to assignedToName,
                "uniqueName" to assignedToEmail
            )
        }
        if (description != null) fields["System.Description"] = description
        if (areaPath != null) fields["System.AreaPath"] = areaPath
        if (iterationPath != null) fields["System.IterationPath"] = iterationPath
        if (tags != null) fields["System.Tags"] = tags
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
    fun `reassigning assigned work item clears stale email and sends new assignee to Azure DevOps`() = runBlocking {
        val org = "contoso"
        val pat = "pat-reassign-stale-email"
        configureAccount(org, pat)

        AzureDevOpsRepository.registerKnownIdentity(
            id = "uid-bob",
            displayName = "Bob Jones",
            email = "bob@contoso.com"
        )

        val aliceItem = WorkItem(
            id = 101,
            title = "Fix payment retry",
            workItemType = "Bug",
            state = "Active",
            teamProject = "Core",
            assignedToId = "uid-alice",
            assignedToName = "Alice Smith",
            assignedToEmail = "alice@contoso.com",
            parentId = 10,
            childIds = listOf(102)
        )

        val initialNotif = AppNotificationItem(
            id = "assigned_contoso_101",
            organization = org,
            workItemId = 101,
            workItemTitle = aliceItem.title,
            workItemType = aliceItem.workItemType,
            workItemState = aliceItem.state,
            teamProject = "Core",
            category = NotificationCategory.ASSIGNED,
            actorName = "Alice Smith",
            epochMs = System.currentTimeMillis(),
            isRead = false
        )
        val initialNotifState = CachedNotificationsState(
            organization = org,
            detectedDisplayName = "Alice Smith",
            detectedEmail = "alice@contoso.com",
            detectedUserId = "uid-alice",
            notifications = listOf(initialNotif),
            knownAssignedItemStates = mapOf("101" to "alice smith")
        )
        localStore.saveNotificationsState(initialNotifState)
        sessionManager.updateNotificationsState(initialNotifState)

        val patches = installFakeService(
            pat = pat,
            onPatch = { id, _ ->
                Response.success(
                    buildRawWorkItem(
                        id = id,
                        title = aliceItem.title,
                        assignedToName = "Bob Jones",
                        assignedToEmail = "bob@contoso.com",
                        assignedToId = "uid-bob",
                        changedDate = "2026-12-19T18:30:00Z"
                    )
                )
            }
        )

        val allItems = MutableStateFlow(listOf(aliceItem))
        val selectedItem = MutableStateFlow<WorkItem?>(aliceItem)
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
        crudDelegate.recordServerSyncedItem(aliceItem)

        // Reproduce WorkItemDetailSheet passing updated assignedToName while still carrying Alice's stale email
        crudDelegate.updateWorkItem(aliceItem.copy(assignedToName = "Bob Jones"))

        waitUntil { patches.isNotEmpty() && !crudDelegate.isPendingDirty(101) }

        assertEquals("Expected one PATCH request", 1, patches.size)
        val assignedOp = patches.first().operations.firstOrNull { it["path"] == "/fields/System.AssignedTo" }
        assertNotNull("Expected /fields/System.AssignedTo patch op", assignedOp)
        assertEquals(
            "PATCH must send Bob's email, never Alice's stale email",
            "bob@contoso.com",
            assignedOp?.get("value")
        )

        val updated = allItems.value.first { it.id == 101 }
        assertEquals("Bob Jones", updated.assignedToName)
        assertEquals("bob@contoso.com", updated.assignedToEmail)
        assertEquals("uid-bob", updated.assignedToId)
        assertEquals("2026-12-19T18:30:00Z", updated.changedDate)
        assertEquals("Relations must be preserved when PATCH omits them", 10, updated.parentId)
        assertEquals(listOf(102), updated.childIds)

        assertTrue(
            "Assigned To tab must remain unchanged until the next server pull",
            sessionManager.notificationsState.value.notifications.any {
                it.category == NotificationCategory.ASSIGNED && it.workItemId == 101
            }
        )
    }

    @Test
    fun `reassigning to teammate without cached email sends display name instead of old assignee email`() = runBlocking {
        val org = "contoso"
        val pat = "pat-reassign-unknown-email"
        configureAccount(org, pat)

        val aliceItem = WorkItem(
            id = 102,
            title = "Migrate auth token",
            workItemType = "Task",
            state = "Active",
            teamProject = "Core",
            assignedToId = "uid-alice",
            assignedToName = "Alice Smith",
            assignedToEmail = "alice@contoso.com"
        )

        val patches = installFakeService(
            pat = pat,
            onPatch = { id, _ ->
                Response.success(
                    buildRawWorkItem(
                        id = id,
                        title = aliceItem.title,
                        assignedToName = "Charlie New",
                        assignedToEmail = "charlie@contoso.com",
                        assignedToId = "uid-charlie"
                    )
                )
            }
        )

        val allItems = MutableStateFlow(listOf(aliceItem))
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
        crudDelegate.recordServerSyncedItem(aliceItem)

        crudDelegate.updateWorkItem(aliceItem.copy(assignedToName = "Charlie New"))

        waitUntil { patches.isNotEmpty() && !crudDelegate.isPendingDirty(102) }

        val assignedOp = patches.first().operations.firstOrNull { it["path"] == "/fields/System.AssignedTo" }
        assertEquals("Charlie New", assignedOp?.get("value"))
        val updated = allItems.value.first { it.id == 102 }
        assertEquals("charlie@contoso.com", updated.assignedToEmail)
        assertEquals("uid-charlie", updated.assignedToId)
    }

    @Test
    fun `assigning a Mentioned item to current user patches server and waits for next server pull to add to Assigned To tab`() = runBlocking {
        val org = "contoso"
        val pat = "pat-self-assign-mentioned"
        configureAccount(org, pat)

        val nowIso = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }.format(java.util.Date())

        val mentionedNotif = AppNotificationItem(
            id = "mention_contoso_201_9",
            organization = org,
            workItemId = 201,
            workItemTitle = "Review API design",
            workItemType = "User Story",
            workItemState = "Active",
            teamProject = "Core",
            category = NotificationCategory.MENTIONED,
            actorName = "Bob Jones",
            messageSnippet = "@Alice Smith please take this",
            epochMs = System.currentTimeMillis() - 60_000L,
            isRead = true
        )
        val initialNotifState = CachedNotificationsState(
            organization = org,
            detectedDisplayName = "Alice Smith",
            detectedEmail = "alice@contoso.com",
            detectedUserId = "uid-alice",
            notifications = listOf(mentionedNotif),
            baselineAssignedInitialized = true,
            baselineMentionsInitialized = true
        )
        localStore.saveNotificationsState(initialNotifState)
        sessionManager.updateNotificationsState(initialNotifState)

        val bobItem = WorkItem(
            id = 201,
            title = "Review API design",
            workItemType = "User Story",
            state = "Active",
            teamProject = "Core",
            assignedToId = "uid-bob",
            assignedToName = "Bob Jones",
            assignedToEmail = "bob@contoso.com",
            changedDate = "2025-01-15T10:00:00Z"
        )

        val patches = installFakeService(
            pat = pat,
            onPatch = { id, _ ->
                Response.success(
                    buildRawWorkItem(
                        id = id,
                        title = bobItem.title,
                        assignedToName = "Alice Smith",
                        assignedToEmail = "alice@contoso.com",
                        assignedToId = "uid-alice",
                        changedDate = nowIso
                    )
                )
            },
            onQueryWiql = { query ->
                if (query.contains("@Me")) {
                    Response.success(WiqlQueryResult(listOf(WiqlWorkItemReference(201))))
                } else {
                    Response.success(WiqlQueryResult(emptyList()))
                }
            },
            onGetWorkItems = {
                Response.success(
                    WorkItemsBatchResponse(
                        1,
                        listOf(
                            buildRawWorkItem(
                                id = 201,
                                title = bobItem.title,
                                assignedToName = "Alice Smith",
                                assignedToEmail = "alice@contoso.com",
                                assignedToId = "uid-alice",
                                changedDate = nowIso
                            )
                        )
                    )
                )
            }
        )

        val allItems = MutableStateFlow(listOf(bobItem))
        sessionManager.currentWorkItemsProvider = { org to allItems.value }
        val notificationsViewModel = NotificationsViewModel(application, sessionManager)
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
        crudDelegate.recordServerSyncedItem(bobItem)

        crudDelegate.updateWorkItem(bobItem.copy(assignedToName = "Alice Smith"))
        waitUntil { patches.isNotEmpty() && !crudDelegate.isPendingDirty(201) }

        val assignedOp = patches.first().operations.firstOrNull { it["path"] == "/fields/System.AssignedTo" }
        assertEquals("alice@contoso.com", assignedOp?.get("value"))
        assertEquals("Alice Smith", allItems.value.first { it.id == 201 }.assignedToName)

        assertTrue(
            "Self-assigned Mentioned item must NOT appear in Assigned To tab before next server pull",
            sessionManager.notificationsState.value.notifications.none {
                it.category == NotificationCategory.ASSIGNED && it.workItemId == 201
            }
        )

        // Next server pull confirms @Me assignment
        notificationsViewModel.syncNotificationsForActiveOrganization(postDeviceNotifications = false)
        waitUntil {
            sessionManager.notificationsState.value.notifications.any {
                it.category == NotificationCategory.ASSIGNED && it.workItemId == 201
            }
        }

        val addedNotif = sessionManager.notificationsState.value.notifications.firstOrNull {
            it.category == NotificationCategory.ASSIGNED && it.workItemId == 201
        }
        assertNotNull("Server pull must add confirmed self-assigned item to Assigned To tab", addedNotif)
        assertTrue(
            "Server-pulled notification should appear in current month",
            addedNotif!!.epochMs >= repository.getStartOfCurrentMonthEpochMs()
        )
    }

    @Test
    fun `when server automation prevents Mentioned self-assignment, next server pull keeps it out of Assigned To`() = runBlocking {
        val org = "contoso"
        val pat = "pat-automation-prevents-assign"
        configureAccount(org, pat)

        val initialNotifState = CachedNotificationsState(
            organization = org,
            detectedDisplayName = "Alice Smith",
            detectedEmail = "alice@contoso.com",
            detectedUserId = "uid-alice",
            notifications = listOf(
                AppNotificationItem(
                    id = "mention_contoso_202_1",
                    organization = org,
                    workItemId = 202,
                    workItemTitle = "Rule-protected task",
                    workItemType = "Task",
                    workItemState = "Active",
                    teamProject = "Core",
                    category = NotificationCategory.MENTIONED,
                    actorName = "Bob Jones",
                    epochMs = System.currentTimeMillis(),
                    isRead = true
                )
            ),
            baselineAssignedInitialized = true,
            baselineMentionsInitialized = true
        )
        localStore.saveNotificationsState(initialNotifState)
        sessionManager.updateNotificationsState(initialNotifState)

        val bobItem = WorkItem(
            id = 202,
            title = "Rule-protected task",
            workItemType = "Task",
            state = "Active",
            teamProject = "Core",
            assignedToId = "uid-bob",
            assignedToName = "Bob Jones",
            assignedToEmail = "bob@contoso.com"
        )

        installFakeService(
            pat = pat,
            onPatch = { id, _ ->
                // Synchronous Azure DevOps rule overrides assignee back to Bob
                Response.success(
                    buildRawWorkItem(
                        id = id,
                        title = bobItem.title,
                        assignedToName = "Bob Jones",
                        assignedToEmail = "bob@contoso.com",
                        assignedToId = "uid-bob"
                    )
                )
            },
            onQueryWiql = { Response.success(WiqlQueryResult(emptyList())) }
        )

        val allItems = MutableStateFlow(listOf(bobItem))
        sessionManager.currentWorkItemsProvider = { org to allItems.value }
        val notificationsViewModel = NotificationsViewModel(application, sessionManager)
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
        crudDelegate.recordServerSyncedItem(bobItem)

        crudDelegate.updateWorkItem(bobItem.copy(assignedToName = "Alice Smith"))
        waitUntil { !crudDelegate.isPendingDirty(202) }

        // Authoritative PATCH response overrides optimistic assignee back to Bob
        assertEquals("Bob Jones", allItems.value.first { it.id == 202 }.assignedToName)

        notificationsViewModel.syncNotificationsForActiveOrganization(postDeviceNotifications = false)
        waitUntil { !notificationsViewModel.isSyncingNotifications.value }
        delay(50L)

        assertTrue(
            "Rule-blocked assignment must never appear in Assigned To tab",
            sessionManager.notificationsState.value.notifications.none {
                it.category == NotificationCategory.ASSIGNED && it.workItemId == 202
            }
        )
    }

    @Test
    fun `server PATCH failure reverts assignee, preserves Notifications state, and emits error`() = runBlocking {
        val org = "contoso"
        val pat = "pat-patch-failure-rollback"
        configureAccount(org, pat)

        val aliceItem = WorkItem(
            id = 301,
            title = "Lock screen badge",
            workItemType = "Bug",
            state = "Active",
            teamProject = "Core",
            assignedToId = "uid-alice",
            assignedToName = "Alice Smith",
            assignedToEmail = "alice@contoso.com"
        )
        val originalNotif = AppNotificationItem(
            id = "assigned_contoso_301",
            organization = org,
            workItemId = 301,
            workItemTitle = aliceItem.title,
            workItemType = aliceItem.workItemType,
            workItemState = aliceItem.state,
            teamProject = "Core",
            category = NotificationCategory.ASSIGNED,
            actorName = "Alice Smith",
            epochMs = System.currentTimeMillis(),
            isRead = false
        )
        val initialNotifState = CachedNotificationsState(
            organization = org,
            detectedDisplayName = "Alice Smith",
            detectedEmail = "alice@contoso.com",
            notifications = listOf(originalNotif),
            knownAssignedItemStates = mapOf("301" to "alice smith")
        )
        localStore.saveNotificationsState(initialNotifState)
        sessionManager.updateNotificationsState(initialNotifState)

        installFakeService(
            pat = pat,
            onPatch = { _, _ ->
                Response.error(
                    403,
                    """{"message":"TF401289: The current user does not have permissions."}"""
                        .toResponseBody("application/json".toMediaType())
                )
            }
        )

        val allItems = MutableStateFlow(listOf(aliceItem))
        val selectedItem = MutableStateFlow<WorkItem?>(aliceItem)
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
        crudDelegate.recordServerSyncedItem(aliceItem)

        crudDelegate.updateWorkItem(aliceItem.copy(assignedToName = "Bob Jones"))

        waitUntil { sessionManager.errorMessage.value != null && !crudDelegate.isPendingDirty(301) }

        assertNotNull("Server rejection must show an error message", sessionManager.errorMessage.value)
        assertFalse("Failed edit must clear pending dirty flag after rollback", crudDelegate.isPendingDirty(301))
        assertEquals("Alice Smith", allItems.value.first { it.id == 301 }.assignedToName)
        assertEquals("alice@contoso.com", allItems.value.first { it.id == 301 }.assignedToEmail)
        assertEquals("Alice Smith", selectedItem.value?.assignedToName)

        waitUntil {
            sessionManager.notificationsState.value.notifications.any {
                it.category == NotificationCategory.ASSIGNED && it.workItemId == 301
            }
        }
        val restoredNotif = sessionManager.notificationsState.value.notifications.firstOrNull {
            it.category == NotificationCategory.ASSIGNED && it.workItemId == 301
        }
        assertNotNull("Assigned To notification must be restored on PATCH failure", restoredNotif)
        assertEquals(originalNotif.isRead, restoredNotif!!.isRead)
    }

    @Test
    fun `editing Assigned To on unhydrated fallback notification item patches only AssignedTo and survives hydration`() = runBlocking {
        val org = "contoso"
        val pat = "pat-fallback-hydration"
        configureAccount(org, pat)

        AzureDevOpsRepository.registerKnownIdentity(
            id = "uid-bob",
            displayName = "Bob Jones",
            email = "bob@contoso.com"
        )

        val fallbackItem = WorkItem(
            id = 401,
            title = "Legacy migration",
            workItemType = "Task",
            state = "Active",
            teamProject = "Core",
            assignedToName = "Alice Smith",
            description = null,
            areaPath = null,
            iterationPath = null,
            tags = emptyList()
        )

        val patchGate = CompletableDeferred<Unit>()
        val patches = installFakeService(
            pat = pat,
            onPatch = { id, _ ->
                runBlocking { patchGate.await() }
                Response.success(
                    buildRawWorkItem(
                        id = id,
                        title = fallbackItem.title,
                        assignedToName = "Bob Jones",
                        assignedToEmail = "bob@contoso.com",
                        assignedToId = "uid-bob",
                        description = "Important server description",
                        areaPath = "Core\\Payments",
                        iterationPath = "Core\\Sprint 12",
                        tags = "P1; Backend"
                    )
                )
            }
        )

        // Note: allItems is initially empty (fallback notification item is NOT in board list)
        val allItems = MutableStateFlow<List<WorkItem>>(emptyList())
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

        // Simulate opening fallback notification item
        hierarchyDelegate.setSelectedWorkItem(fallbackItem)

        // User reassigns #401 while PATCH is in flight
        crudDelegate.updateWorkItem(fallbackItem.copy(assignedToName = "Bob Jones"))

        assertEquals(
            "Fallback notification item must be upserted into allWorkItems",
            "Bob Jones",
            allItems.value.firstOrNull { it.id == 401 }?.assignedToName
        )

        // While PATCH is still pending, background hydration returns full server details with stale Alice assignee
        val hydratedServerItem = WorkItem(
            id = 401,
            title = "Legacy migration",
            workItemType = "Task",
            state = "Active",
            teamProject = "Core",
            assignedToId = "uid-alice",
            assignedToName = "Alice Smith",
            assignedToEmail = "alice@contoso.com",
            description = "Important server description",
            areaPath = "Core\\Payments",
            iterationPath = "Core\\Sprint 12",
            tags = listOf("P1", "Backend")
        )
        streamDelegate.mergeHydratedWorkItemsSuspend(listOf(hydratedServerItem))

        // Pending assignee edit must survive hydration while missing server fields are merged in
        assertEquals("Bob Jones", hierarchyDelegate.selectedWorkItem.value?.assignedToName)
        assertEquals("Important server description", hierarchyDelegate.selectedWorkItem.value?.description)
        assertEquals("Core\\Payments", hierarchyDelegate.selectedWorkItem.value?.areaPath)

        // Release PATCH response
        patchGate.complete(Unit)
        waitUntil { patches.isNotEmpty() && !crudDelegate.isPendingDirty(401) }

        val paths = patches.first().operations.map { it["path"] as String }
        assertEquals(
            "Fallback item edit must patch ONLY System.AssignedTo and never wipe Description/Tags/Area/Iteration",
            listOf("/fields/System.AssignedTo"),
            paths
        )
        assertEquals("bob@contoso.com", patches.first().operations.first()["value"])
    }

    @Test
    fun `unassigning Assigned To item waits for server pull and reflects server automation restoring @Me`() = runBlocking {
        val org = "contoso"
        val pat = "pat-server-pull-unassign-and-automation"
        configureAccount(org, pat)

        val nowIso = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }.format(java.util.Date())

        val itemRemoved = WorkItem(
            id = 501,
            title = "Unassigned cleanly",
            workItemType = "Task",
            state = "Active",
            teamProject = "Core",
            assignedToId = "uid-alice",
            assignedToName = "Alice Smith",
            assignedToEmail = "alice@contoso.com"
        )
        val itemRestoredByAutomation = WorkItem(
            id = 502,
            title = "Automation restores assignee",
            workItemType = "Task",
            state = "Active",
            teamProject = "Core",
            assignedToId = "uid-alice",
            assignedToName = "Alice Smith",
            assignedToEmail = "alice@contoso.com"
        )
        val initialNotifState = CachedNotificationsState(
            organization = org,
            detectedDisplayName = "Alice Smith",
            detectedEmail = "alice@contoso.com",
            detectedUserId = "uid-alice",
            notifications = listOf(
                AppNotificationItem(
                    id = "assigned_contoso_501",
                    organization = org,
                    workItemId = 501,
                    workItemTitle = itemRemoved.title,
                    workItemType = "Task",
                    workItemState = "Active",
                    teamProject = "Core",
                    category = NotificationCategory.ASSIGNED,
                    actorName = "Alice Smith",
                    epochMs = System.currentTimeMillis(),
                    isRead = false
                ),
                AppNotificationItem(
                    id = "assigned_contoso_502",
                    organization = org,
                    workItemId = 502,
                    workItemTitle = itemRestoredByAutomation.title,
                    workItemType = "Task",
                    workItemState = "Active",
                    teamProject = "Core",
                    category = NotificationCategory.ASSIGNED,
                    actorName = "Alice Smith",
                    epochMs = System.currentTimeMillis(),
                    isRead = false
                )
            ),
            baselineAssignedInitialized = true,
            baselineMentionsInitialized = true,
            knownAssignedItemStates = mapOf("501" to "alice smith", "502" to "alice smith")
        )
        localStore.saveNotificationsState(initialNotifState)
        sessionManager.updateNotificationsState(initialNotifState)

        installFakeService(
            pat = pat,
            onPatch = { id, _ ->
                // Both PATCHes initially succeed with Unassigned
                Response.success(
                    buildRawWorkItem(
                        id = id,
                        title = if (id == 501) itemRemoved.title else itemRestoredByAutomation.title,
                        assignedToName = null,
                        assignedToEmail = null,
                        assignedToId = null
                    )
                )
            },
            onQueryWiql = { query ->
                if (query.contains("@Me")) {
                    // Server automation reassigned #502 back to @Me while #501 stayed unassigned
                    Response.success(WiqlQueryResult(listOf(WiqlWorkItemReference(502))))
                } else {
                    Response.success(WiqlQueryResult(emptyList()))
                }
            },
            onGetWorkItems = {
                Response.success(
                    WorkItemsBatchResponse(
                        1,
                        listOf(
                            buildRawWorkItem(
                                id = 502,
                                title = itemRestoredByAutomation.title,
                                assignedToName = "Alice Smith",
                                assignedToEmail = "alice@contoso.com",
                                assignedToId = "uid-alice",
                                changedDate = nowIso
                            )
                        )
                    )
                )
            }
        )

        val allItems = MutableStateFlow(listOf(itemRemoved, itemRestoredByAutomation))
        sessionManager.currentWorkItemsProvider = { org to allItems.value }
        val notificationsViewModel = NotificationsViewModel(application, sessionManager)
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
        val hierarchyDelegate = WorkItemHierarchyDelegate(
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
        sessionManager.onMergeHydratedWorkItemsRequested = { hydrated ->
            streamDelegate.mergeHydratedWorkItemsSuspend(hydrated)
        }
        crudDelegate.recordServerSyncedItem(itemRemoved)
        crudDelegate.recordServerSyncedItem(itemRestoredByAutomation)

        crudDelegate.updateWorkItem(itemRemoved.copy(assignedToName = null))
        crudDelegate.updateWorkItem(itemRestoredByAutomation.copy(assignedToName = null))
        waitUntil { !crudDelegate.isPendingDirty(501) && !crudDelegate.isPendingDirty(502) }

        // Before server pull, both remain in Assigned To tab
        assertEquals(
            setOf(501, 502),
            sessionManager.notificationsState.value.notifications
                .filter { it.category == NotificationCategory.ASSIGNED }
                .map { it.workItemId }
                .toSet()
        )

        // Next server pull reflects true server state: #501 removed, #502 kept & board item refreshed
        notificationsViewModel.syncNotificationsForActiveOrganization(postDeviceNotifications = false)
        waitUntil {
            sessionManager.notificationsState.value.notifications.none {
                it.category == NotificationCategory.ASSIGNED && it.workItemId == 501
            }
        }

        val remainingAssignedIds = sessionManager.notificationsState.value.notifications
            .filter { it.category == NotificationCategory.ASSIGNED }
            .map { it.workItemId }
            .toSet()
        assertEquals("Server pull must remove #501 and retain automation-restored #502", setOf(502), remainingAssignedIds)
        assertEquals(
            "Server pull must refresh #502's assignee back into the board list",
            "Alice Smith",
            allItems.value.first { it.id == 502 }.assignedToName
        )
        assertNull(
            "Persisted notifications must reflect #501 removal",
            repository.getCachedNotificationsStateSync(org).notifications.firstOrNull {
                it.category == NotificationCategory.ASSIGNED && it.workItemId == 501
            }
        )
    }

    @Test
    fun `unassigning Assigned To item sends empty string and leaves Assigned To tab until next server pull`() = runBlocking {
        val org = "contoso"
        val pat = "pat-unassign-item"
        configureAccount(org, pat)

        val aliceItem = WorkItem(
            id = 601,
            title = "Clear assignment",
            workItemType = "Task",
            state = "Active",
            teamProject = "Core",
            assignedToId = "uid-alice",
            assignedToName = "Alice Smith",
            assignedToEmail = "alice@contoso.com"
        )
        val notifState = CachedNotificationsState(
            organization = org,
            detectedDisplayName = "Alice Smith",
            detectedEmail = "alice@contoso.com",
            notifications = listOf(
                AppNotificationItem(
                    id = "assigned_contoso_601",
                    organization = org,
                    workItemId = 601,
                    workItemTitle = aliceItem.title,
                    workItemType = "Task",
                    workItemState = "Active",
                    category = NotificationCategory.ASSIGNED,
                    epochMs = System.currentTimeMillis(),
                    isRead = false
                )
            ),
            knownAssignedItemStates = mapOf("601" to "alice smith")
        )
        localStore.saveNotificationsState(notifState)
        sessionManager.updateNotificationsState(notifState)

        val patches = installFakeService(
            pat = pat,
            onPatch = { id, _ ->
                Response.success(buildRawWorkItem(id = id, title = aliceItem.title))
            }
        )

        val allItems = MutableStateFlow(listOf(aliceItem))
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
        crudDelegate.recordServerSyncedItem(aliceItem)

        crudDelegate.updateWorkItem(aliceItem.copy(assignedToName = "Unassigned"))
        waitUntil { patches.isNotEmpty() && !crudDelegate.isPendingDirty(601) }

        val assignedOp = patches.first().operations.firstOrNull { it["path"] == "/fields/System.AssignedTo" }
        assertEquals("", assignedOp?.get("value"))
        val updated = allItems.value.first { it.id == 601 }
        assertNull(updated.assignedToName)
        assertNull(updated.assignedToEmail)
        assertNull(updated.assignedToId)
        assertTrue(
            "Assigned To notification must remain until next server pull",
            sessionManager.notificationsState.value.notifications.any {
                it.category == NotificationCategory.ASSIGNED && it.workItemId == 601
            }
        )
    }

    @Test
    fun `server PATCH failure on Mentioned self-assignment reverts work item and leaves Notifications untouched`() = runBlocking {
        val org = "contoso"
        val pat = "pat-mentioned-fail-rollback"
        configureAccount(org, pat)

        val bobItem = WorkItem(
            id = 602,
            title = "Mentioned task",
            workItemType = "Task",
            state = "Active",
            teamProject = "Core",
            assignedToId = "uid-bob",
            assignedToName = "Bob Jones",
            assignedToEmail = "bob@contoso.com"
        )
        val initialNotifState = CachedNotificationsState(
            organization = org,
            detectedDisplayName = "Alice Smith",
            detectedEmail = "alice@contoso.com",
            notifications = listOf(
                AppNotificationItem(
                    id = "mention_contoso_602_1",
                    organization = org,
                    workItemId = 602,
                    workItemTitle = bobItem.title,
                    workItemType = "Task",
                    workItemState = "Active",
                    category = NotificationCategory.MENTIONED,
                    actorName = "Bob Jones",
                    epochMs = System.currentTimeMillis(),
                    isRead = true
                )
            )
        )
        localStore.saveNotificationsState(initialNotifState)
        sessionManager.updateNotificationsState(initialNotifState)

        installFakeService(
            pat = pat,
            onPatch = { _, _ ->
                Response.error(500, "{}".toResponseBody("application/json".toMediaType()))
            }
        )

        val allItems = MutableStateFlow(listOf(bobItem))
        val selected = MutableStateFlow<WorkItem?>(bobItem)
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
            onSyncSelectedWorkItem = { selected.value = it },
            onPersistSnapshot = {}
        )
        crudDelegate.recordServerSyncedItem(bobItem)

        crudDelegate.updateWorkItem(bobItem.copy(assignedToName = "Alice Smith"))
        waitUntil { sessionManager.errorMessage.value != null && !crudDelegate.isPendingDirty(602) }

        assertEquals("Bob Jones", allItems.value.first { it.id == 602 }.assignedToName)
        assertEquals("Bob Jones", selected.value?.assignedToName)
        assertTrue(
            "Mentioned self-assignment failure must leave Assigned To tab untouched",
            sessionManager.notificationsState.value.notifications.none {
                it.category == NotificationCategory.ASSIGNED && it.workItemId == 602
            }
        )
        assertNotNull(sessionManager.errorMessage.value)
    }

    @Test
    fun `applyWorkItemDetailEdits clears stale assignee metadata and preserves null fallback paths`() {
        val base = WorkItem(
            id = 701,
            title = "Fallback notification item",
            workItemType = "Task",
            state = "Active",
            teamProject = "Core",
            assignedToId = "uid-alice",
            assignedToName = "Alice Smith",
            assignedToEmail = "alice@contoso.com",
            assignedToAvatar = "https://dev.azure.com/avatar/alice",
            description = null,
            areaPath = null,
            iterationPath = null,
            tags = emptyList()
        )

        val edited = applyWorkItemDetailEdits(
            base = base,
            title = base.title,
            state = base.state,
            assignee = "Bob Jones",
            areaPath = base.areaPath,
            iterationPath = base.iterationPath,
            tags = base.tags,
            description = ""
        )

        assertEquals("Bob Jones", edited.assignedToName)
        assertNull(edited.assignedToEmail)
        assertNull(edited.assignedToId)
        assertNull(edited.assignedToAvatar)
        assertNull(edited.areaPath)
        assertNull(edited.iterationPath)
        assertNull(edited.description)
    }

    @Test
    fun `fetchWorkItemsByIds hydrates requested item directly even if previously marked hydrated`() = runBlocking {
        val org = "contoso"
        val pat = "pat-direct-hydrate"
        var getCalls = 0
        installFakeService(
            pat = pat,
            onPatch = { id, _ -> Response.success(buildRawWorkItem(id = id, title = "Unused")) },
            onGetWorkItems = {
                getCalls++
                Response.success(
                    WorkItemsBatchResponse(
                        1,
                        listOf(
                            buildRawWorkItem(
                                id = 801,
                                title = "Hydrated Item",
                                assignedToName = "Bob Jones",
                                assignedToEmail = "bob@contoso.com",
                                description = "Server description"
                            )
                        )
                    )
                )
            }
        )

        val first = repository.fetchWorkItemsByIds(org, pat, listOf(801))
        val second = repository.fetchWorkItemsByIds(org, pat, listOf(801))

        assertTrue(first.isSuccess)
        assertTrue(second.isSuccess)
        assertEquals(2, getCalls)
        assertEquals("Bob Jones", second.getOrNull()?.firstOrNull()?.assignedToName)
        assertEquals("Server description", second.getOrNull()?.firstOrNull()?.description)
    }
}
