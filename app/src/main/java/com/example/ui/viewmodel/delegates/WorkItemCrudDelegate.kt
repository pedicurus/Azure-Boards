package com.example.ui.viewmodel.delegates

import com.example.data.model.WorkItem
import com.example.data.repository.AzureDevOpsRepository
import com.example.di.SessionManager
import com.example.domain.WorkItemSyncPolicy
import com.example.ui.viewmodel.WorkItemsFilterAndHierarchyHelper.normalizeClassificationPath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Delegate managing dirty work item states, debounced update jobs, baseline tracking,
 * optimistic CRUD synchronization with Azure DevOps, and rollback on server failure.
 */
class WorkItemCrudDelegate(
    private val scope: CoroutineScope,
    private val sessionManager: SessionManager,
    private val repository: AzureDevOpsRepository,
    private val allWorkItems: MutableStateFlow<List<WorkItem>>,
    private val filterDelegate: WorkItemFilterDelegate,
    private val onSyncSelectedWorkItem: (WorkItem) -> Unit,
    private val onPersistSnapshot: (String?) -> Unit,
    private val getCurrentSelectedWorkItem: () -> WorkItem? = { null }
) {

    private data class ResolvedAssigneeIdentity(
        val id: String? = null,
        val email: String? = null,
        val avatarUrl: String? = null
    )

    private data class PreEditSnapshot(
        val item: WorkItem?,
        val existedInBoardList: Boolean
    )

    private val serverSyncedItems = ConcurrentHashMap<Int, WorkItem>()
    private val pendingDirtyItems = ConcurrentHashMap<Int, WorkItem>()
    private val preEditSnapshots = ConcurrentHashMap<Int, PreEditSnapshot>()
    private val updateJobs = ConcurrentHashMap<Int, Job>()
    private val editVersionCounter = AtomicLong(0L)
    private val latestEditVersionById = ConcurrentHashMap<Int, Long>()

    fun recordServerSyncedItem(item: WorkItem) {
        serverSyncedItems[item.id] = item
    }

    fun recordServerSyncedItems(items: Collection<WorkItem>) {
        items.forEach { serverSyncedItems[it.id] = it }
    }

    fun getPreviousSyncedItem(id: Int): WorkItem? = serverSyncedItems[id]

    fun recordPendingDirty(item: WorkItem) {
        pendingDirtyItems[item.id] = item
    }

    fun clearPendingDirty(id: Int) {
        pendingDirtyItems.remove(id)
        preEditSnapshots.remove(id)
    }

    fun isPendingDirty(id: Int): Boolean = pendingDirtyItems.containsKey(id)

    fun getPendingDirtyItems(): Map<Int, WorkItem> = pendingDirtyItems.toMap()

    fun recordUpdateJob(id: Int, job: Job) {
        updateJobs[id]?.cancel()
        updateJobs[id] = job
    }

    fun cancelUpdateJob(id: Int) {
        updateJobs.remove(id)?.cancel()
    }

    fun clearAll() {
        updateJobs.values.forEach { it.cancel() }
        updateJobs.clear()
        pendingDirtyItems.clear()
        preEditSnapshots.clear()
        latestEditVersionById.clear()
        serverSyncedItems.clear()
    }

    /**
     * Flushes all pending dirty edits to Azure DevOps while preserving their pre-edit baselines.
     */
    suspend fun flushPendingDirtyItems() {
        val snapshotToFlush = pendingDirtyItems.values.toList()
        if (snapshotToFlush.isEmpty()) return
        updateJobs.values.forEach { it.cancel() }
        updateJobs.clear()
        coroutineScope {
            snapshotToFlush.map { dirtyItem ->
                async {
                    val version = latestEditVersionById[dirtyItem.id]
                    syncWorkItemToServer(dirtyItem, editVersion = version)
                }
            }.awaitAll()
        }
    }

    /**
     * Merges a freshly hydrated server [WorkItem] around any pending local edits so missing
     * server fields (Description, Area, Iteration, Tags, Relations) populate without overwriting
     * fields the user just changed.
     */
    fun mergeHydratedItemWithPendingEdit(hydrated: WorkItem): WorkItem {
        val pending = pendingDirtyItems[hydrated.id] ?: return hydrated
        val snapshot = preEditSnapshots[hydrated.id]
        val preEdit = snapshot?.item

        // Refresh the baseline snapshot with authoritative server details so a subsequent rollback
        // restores full server metadata instead of a partial notification stub.
        if (snapshot != null) {
            preEditSnapshots[hydrated.id] = snapshot.copy(item = hydrated)
        }

        if (preEdit == null) return pending

        val titleEdited = preEdit.title != pending.title
        val stateEdited = preEdit.state != pending.state
        val assigneeEdited = !normalizeAssigneeName(preEdit.assignedToName)
            .equals(normalizeAssigneeName(pending.assignedToName), ignoreCase = true)
        val descEdited = (preEdit.description ?: "") != (pending.description ?: "")
        val areaEdited = preEdit.areaPath != pending.areaPath
        val iterationEdited = preEdit.iterationPath != pending.iterationPath
        val tagsEdited = preEdit.tags != pending.tags
        val priorityEdited = preEdit.priority != pending.priority
        val customFieldsEdited = preEdit.customFields != pending.customFields

        val merged = hydrated.copy(
            title = if (titleEdited) pending.title else hydrated.title,
            state = if (stateEdited) pending.state else hydrated.state,
            assignedToId = if (assigneeEdited) pending.assignedToId else hydrated.assignedToId,
            assignedToName = if (assigneeEdited) pending.assignedToName else hydrated.assignedToName,
            assignedToEmail = if (assigneeEdited) pending.assignedToEmail else hydrated.assignedToEmail,
            assignedToAvatar = if (assigneeEdited) pending.assignedToAvatar else hydrated.assignedToAvatar,
            description = if (descEdited) pending.description else hydrated.description,
            areaPath = if (areaEdited) pending.areaPath else hydrated.areaPath,
            iterationPath = if (iterationEdited) pending.iterationPath else hydrated.iterationPath,
            tags = if (tagsEdited) pending.tags else hydrated.tags,
            priority = if (priorityEdited) pending.priority else hydrated.priority,
            customFields = if (customFieldsEdited) pending.customFields else hydrated.customFields
        )
        pendingDirtyItems[hydrated.id] = merged
        return merged
    }

    suspend fun syncWorkItemToServer(
        itemToSync: WorkItem,
        editVersion: Long? = null
    ) {
        val acc = sessionManager.getActiveAccount()
        val org = acc?.organization ?: repository.getConfiguredUrl()
        val pat = acc?.pat ?: repository.getConfiguredPat()
        if (org.isBlank() || pat.isBlank()) return

        val snapshot = preEditSnapshots[itemToSync.id]
        val baseline = getPreviousSyncedItem(itemToSync.id) ?: snapshot?.item
        val result = repository.updateWorkItemOnServer(
            organization = org,
            pat = pat,
            previousItem = baseline,
            updatedItem = itemToSync,
            resolvedAssigneeIdentity = itemToSync.assignedToEmail,
            fieldDefinitions = filterDelegate.getFormFieldDefinitionsMap(itemToSync.teamProject)
        )

        if (editVersion != null && latestEditVersionById[itemToSync.id] != editVersion) {
            return
        }

        if (result.isSuccess) {
            val confirmedItem = result.getOrDefault(itemToSync)
            commitConfirmedUpdate(org, confirmedItem)
            return
        }

        val error = result.exceptionOrNull()
        if (WorkItemSyncPolicy.isTransportOrTimeoutFailure(error)) {
            val verifiedServerItem = fetchServerItemForVerification(org, pat, itemToSync.id)
            if (editVersion != null && latestEditVersionById[itemToSync.id] != editVersion) {
                return
            }
            if (verifiedServerItem != null) {
                val confirmedOnServer = WorkItemSyncPolicy.doesServerItemConfirmAttemptedUpdate(
                    previousItem = baseline?.toSyncFieldSnapshot(),
                    attemptedItem = itemToSync.toSyncFieldSnapshot(),
                    serverItem = verifiedServerItem.toSyncFieldSnapshot()
                )
                if (confirmedOnServer) {
                    val reconciledItem = verifiedServerItem.copy(
                        parentId = verifiedServerItem.parentId ?: itemToSync.parentId,
                        childIds = if (verifiedServerItem.childIds.isNotEmpty()) verifiedServerItem.childIds else itemToSync.childIds,
                        boardOrder = verifiedServerItem.boardOrder ?: itemToSync.boardOrder,
                        commentCount = verifiedServerItem.commentCount ?: itemToSync.commentCount
                    )
                    commitConfirmedUpdate(org, reconciledItem)
                    return
                }
            }
            rollbackFailedUpdate(
                org = org,
                failedItem = itemToSync,
                snapshot = snapshot,
                error = error,
                authoritativeServerItem = verifiedServerItem
            )
            return
        }

        rollbackFailedUpdate(
            org = org,
            failedItem = itemToSync,
            snapshot = snapshot,
            error = error
        )
    }

    private fun commitConfirmedUpdate(org: String, confirmedItem: WorkItem) {
        recordServerSyncedItem(confirmedItem)
        clearPendingDirty(confirmedItem.id)
        upsertWorkItemInMemory(confirmedItem)
        onSyncSelectedWorkItem(confirmedItem)
        // Debounced: a burst of synced edits rewrites the encrypted snapshot once.
        onPersistSnapshot(org)
    }

    private suspend fun fetchServerItemForVerification(
        org: String,
        pat: String,
        workItemId: Int
    ): WorkItem? = repository.fetchWorkItemsByIds(org, pat, listOf(workItemId))
        .getOrNull()
        ?.firstOrNull { it.id == workItemId }

    private fun WorkItem.toSyncFieldSnapshot(): WorkItemSyncPolicy.FieldSnapshot =
        WorkItemSyncPolicy.FieldSnapshot(
            title = title,
            state = state,
            assignedToName = assignedToName,
            description = description,
            areaPath = areaPath,
            iterationPath = iterationPath,
            tags = tags,
            rev = rev,
            changedDate = changedDate,
            priority = priority,
            customFields = customFields
        )

    fun updateWorkItem(updatedItem: WorkItem) {
        val currentList = allWorkItems.value
        val currentInMemory = currentList.firstOrNull { it.id == updatedItem.id }
        val preEditReference = currentInMemory
            ?: getPreviousSyncedItem(updatedItem.id)
            ?: getCurrentSelectedWorkItem()?.takeIf { it.id == updatedItem.id }

        if (preEditReference == updatedItem && currentInMemory != null) return

        val previousAssigneeName = normalizeAssigneeName(preEditReference?.assignedToName)
        val targetAssigneeName = normalizeAssigneeName(updatedItem.assignedToName)
        val assigneeChanged = preEditReference == null ||
            !previousAssigneeName.equals(targetAssigneeName, ignoreCase = true)

        val resolvedIdentity = resolveAssigneeIdentityForUpdate(
            targetAssigneeName = targetAssigneeName,
            assigneeChanged = assigneeChanged,
            preEditReference = preEditReference,
            updatedItem = updatedItem,
            currentList = currentList
        )

        val normalizedUpdated = updatedItem.copy(
            assignedToName = targetAssigneeName,
            assignedToId = resolvedIdentity.id,
            assignedToEmail = resolvedIdentity.email,
            assignedToAvatar = resolvedIdentity.avatarUrl
        )
        if (currentInMemory == normalizedUpdated) return

        preEditSnapshots.putIfAbsent(
            normalizedUpdated.id,
            PreEditSnapshot(
                item = preEditReference,
                existedInBoardList = currentInMemory != null
            )
        )

        val editVersion = editVersionCounter.incrementAndGet()
        latestEditVersionById[normalizedUpdated.id] = editVersion

        upsertWorkItemInMemory(normalizedUpdated)
        onSyncSelectedWorkItem(normalizedUpdated)
        recordPendingDirty(normalizedUpdated)

        val onlyTextChanged = preEditReference != null &&
            preEditReference.state == normalizedUpdated.state &&
            !assigneeChanged &&
            preEditReference.areaPath == normalizedUpdated.areaPath &&
            preEditReference.iterationPath == normalizedUpdated.iterationPath &&
            preEditReference.tags == normalizedUpdated.tags &&
            preEditReference.priority == normalizedUpdated.priority &&
            preEditReference.customFields == normalizedUpdated.customFields &&
            (preEditReference.description != normalizedUpdated.description ||
                preEditReference.title != normalizedUpdated.title)

        if (!onlyTextChanged) {
            onPersistSnapshot(null)
        }

        val job = scope.launch {
            if (onlyTextChanged) {
                delay(400L)
                onPersistSnapshot(null)
            }
            syncWorkItemToServer(normalizedUpdated, editVersion = editVersion)
        }
        recordUpdateJob(normalizedUpdated.id, job)
    }

    private fun resolveAssigneeIdentityForUpdate(
        targetAssigneeName: String?,
        assigneeChanged: Boolean,
        preEditReference: WorkItem?,
        updatedItem: WorkItem,
        currentList: List<WorkItem>
    ): ResolvedAssigneeIdentity {
        if (targetAssigneeName == null) {
            return ResolvedAssigneeIdentity()
        }
        if (!assigneeChanged && preEditReference != null) {
            val resolvedFallback = lookupAssigneeIdentity(targetAssigneeName, currentList)
            return ResolvedAssigneeIdentity(
                id = preEditReference.assignedToId ?: updatedItem.assignedToId ?: resolvedFallback.id,
                email = preEditReference.assignedToEmail ?: updatedItem.assignedToEmail ?: resolvedFallback.email,
                avatarUrl = preEditReference.assignedToAvatar ?: updatedItem.assignedToAvatar ?: resolvedFallback.avatarUrl
            )
        }
        // Assignee changed: discard any carried-over email/id/avatar from the previous assignee
        // and resolve the new teammate's identity fresh.
        val lookedUp = lookupAssigneeIdentity(targetAssigneeName, currentList)
        val callerEmail = updatedItem.assignedToEmail?.trim()?.takeIf { email ->
            email.isNotEmpty() && !email.equals(preEditReference?.assignedToEmail?.trim(), ignoreCase = true)
        }
        val callerId = updatedItem.assignedToId?.trim()?.takeIf { id ->
            id.isNotEmpty() && !id.equals(preEditReference?.assignedToId?.trim(), ignoreCase = true)
        }
        val callerAvatar = updatedItem.assignedToAvatar?.trim()?.takeIf { avatar ->
            avatar.isNotEmpty() && avatar != preEditReference?.assignedToAvatar?.trim()
        }
        return ResolvedAssigneeIdentity(
            id = lookedUp.id ?: callerId,
            email = lookedUp.email ?: callerEmail,
            avatarUrl = lookedUp.avatarUrl ?: callerAvatar
        )
    }

    private fun lookupAssigneeIdentity(
        targetAssigneeName: String,
        currentList: List<WorkItem>
    ): ResolvedAssigneeIdentity {
        AzureDevOpsRepository.resolveIdentityRecord(targetAssigneeName)?.let { record ->
            if (!record.email.isNullOrBlank() || !record.id.isNullOrBlank()) {
                return ResolvedAssigneeIdentity(
                    id = record.id,
                    email = record.email,
                    avatarUrl = record.avatarUrl
                )
            }
        }

        currentList.firstOrNull {
            normalizeAssigneeName(it.assignedToName)?.equals(targetAssigneeName, ignoreCase = true) == true &&
                (!it.assignedToEmail.isNullOrBlank() || !it.assignedToId.isNullOrBlank())
        }?.let { match ->
            return ResolvedAssigneeIdentity(
                id = match.assignedToId,
                email = match.assignedToEmail,
                avatarUrl = match.assignedToAvatar
            )
        }

        val notifState = sessionManager.notificationsState.value
        val matchesCurrentUser = repository.matchesUserIdentity(
            candidateName = targetAssigneeName,
            candidateEmail = null,
            effectiveDisplayName = notifState.detectedDisplayName,
            detectedEmail = notifState.detectedEmail
        )
        if (matchesCurrentUser) {
            return ResolvedAssigneeIdentity(
                id = notifState.detectedUserId,
                email = notifState.detectedEmail,
                avatarUrl = null
            )
        }

        return ResolvedAssigneeIdentity()
    }

    private suspend fun rollbackFailedUpdate(
        org: String,
        failedItem: WorkItem,
        snapshot: PreEditSnapshot?,
        error: Throwable?,
        authoritativeServerItem: WorkItem? = null
    ) {
        clearPendingDirty(failedItem.id)

        val fallbackItem = snapshot?.item ?: getPreviousSyncedItem(failedItem.id)
        val revertItem = if (
            authoritativeServerItem != null &&
            (fallbackItem == null || !WorkItemSyncPolicy.isIncomingSnapshotStale(
                existingRev = fallbackItem.rev,
                existingChangedDate = fallbackItem.changedDate,
                incomingRev = authoritativeServerItem.rev,
                incomingChangedDate = authoritativeServerItem.changedDate
            ))
        ) {
            recordServerSyncedItem(authoritativeServerItem)
            authoritativeServerItem
        } else {
            fallbackItem
        }

        if (revertItem != null) {
            if (snapshot == null || snapshot.existedInBoardList) {
                upsertWorkItemInMemory(revertItem)
            } else {
                allWorkItems.value = allWorkItems.value.filterNot { it.id == failedItem.id }
            }
            onSyncSelectedWorkItem(revertItem)
        }

        onPersistSnapshot(org)
        sessionManager.updateErrorMessage(formatUpdateErrorMessage(failedItem.id, error))
    }

    private fun formatUpdateErrorMessage(workItemId: Int, error: Throwable?): String {
        val rawDetail = error?.message?.trim().orEmpty()
        return if (rawDetail.isNotEmpty() && rawDetail.contains("#$workItemId")) {
            "$rawDetail Changes were reverted."
        } else if (rawDetail.isNotEmpty()) {
            "Could not save changes to work item #$workItemId: $rawDetail Changes were reverted."
        } else {
            "Could not save changes to work item #$workItemId. Changes were reverted."
        }
    }

    private fun upsertWorkItemInMemory(item: WorkItem) {
        val currentList = allWorkItems.value
        val exists = currentList.any { it.id == item.id }
        allWorkItems.value = if (exists) {
            currentList.map { if (it.id == item.id) item else it }
        } else {
            currentList + item
        }
    }

    private fun normalizeAssigneeName(name: String?): String? =
        name?.trim()?.takeUnless { it.isEmpty() || it.equals("Unassigned", ignoreCase = true) }

    fun createWorkItem(
        project: String?,
        workItemType: String,
        title: String,
        state: String,
        assignedToName: String?,
        description: String?,
        tags: List<String>,
        areaPath: String? = null,
        iterationPath: String? = null,
        extraFields: Map<String, String> = emptyMap(),
        resolveDefaultState: (String, String) -> String,
        onResult: (Result<WorkItem>) -> Unit = {}
    ) {
        val trimmedTitle = title.trim()
        if (trimmedTitle.isBlank()) {
            onResult(Result.failure(IllegalArgumentException("Please enter a title.")))
            return
        }
        val resolvedProject = project?.takeIf { it.isNotBlank() }
            ?: filterDelegate.selectedProject.value?.takeIf { it.isNotBlank() }
            ?: filterDelegate.availableProjects.value.firstOrNull()
            ?: ""
        val resolvedType = workItemType.trim().ifBlank {
            filterDelegate.availableTypes.value.firstOrNull().orEmpty()
        }
        if (resolvedType.isBlank()) {
            onResult(Result.failure(IllegalArgumentException("Please select a work item type.")))
            return
        }
        val resolvedState = state.trim().takeUnless {
            it.isBlank() || it.equals("All", ignoreCase = true)
        } ?: resolveDefaultState(resolvedProject, resolvedType)

        val cleanAssignee = normalizeAssigneeName(assignedToName)
        val resolvedIdentity = if (cleanAssignee == null) {
            ResolvedAssigneeIdentity()
        } else {
            lookupAssigneeIdentity(cleanAssignee, allWorkItems.value)
        }
        val resolvedEmail = resolvedIdentity.email
        val cleanTags = tags.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val cleanDesc = description?.trim()?.takeIf { it.isNotBlank() }
        val resolvedArea = normalizeClassificationPath(areaPath).ifBlank {
            resolvedProject.ifBlank { "" }
        }.ifBlank { null }
        val resolvedIteration = normalizeClassificationPath(iterationPath).ifBlank {
            resolvedProject.ifBlank { "" }
        }.ifBlank { null }
        val (resolvedPriority, resolvedCustomFields) = com.example.domain.WorkItemFormFieldPolicy
            .applyEditableValuesToItemFields(
                existingCustomFields = emptyMap(),
                updatedEditableValues = extraFields
            )
        val fieldDefinitions = filterDelegate.getFormFieldDefinitionsMap(resolvedProject)

        val acc = sessionManager.getActiveAccount()
        val org = acc?.organization ?: repository.getConfiguredUrl()
        val pat = acc?.pat ?: repository.getConfiguredPat()

        val nextBoardOrder = (allWorkItems.value.mapNotNull { it.boardOrder }.maxOrNull() ?: 1000.0) + 10.0
        val nowIso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(Date())

        if (org.isBlank() || pat.isBlank() || resolvedProject.isBlank()) {
            val localId = (allWorkItems.value.maxOfOrNull { it.id } ?: 1000) + 1
            val localCreated = WorkItem(
                id = localId,
                title = trimmedTitle,
                workItemType = resolvedType,
                state = resolvedState,
                teamProject = resolvedProject.ifBlank { null },
                assignedToId = resolvedIdentity.id,
                assignedToName = cleanAssignee,
                assignedToEmail = resolvedEmail,
                assignedToAvatar = resolvedIdentity.avatarUrl,
                createdDate = nowIso,
                changedDate = nowIso,
                description = cleanDesc,
                areaPath = resolvedArea,
                iterationPath = resolvedIteration,
                priority = resolvedPriority,
                boardOrder = nextBoardOrder,
                tags = cleanTags,
                customFields = resolvedCustomFields
            )
            recordServerSyncedItem(localCreated)
            allWorkItems.value = allWorkItems.value + localCreated
            onPersistSnapshot(org)
            filterDelegate.userManuallySelectedType = true
            filterDelegate.setTypeFilter(localCreated.workItemType)
            val currentStateFilter = filterDelegate.stateFilter.value
            if (currentStateFilter != null &&
                !currentStateFilter.equals("All", ignoreCase = true) &&
                !currentStateFilter.equals(localCreated.state, ignoreCase = true)
            ) {
                filterDelegate.setStateFilter("All")
            }
            onResult(Result.success(localCreated))
            return
        }

        scope.launch {
            val result = repository.createWorkItemOnServer(
                organization = org,
                pat = pat,
                project = resolvedProject,
                workItemType = resolvedType,
                title = trimmedTitle,
                desiredState = resolvedState.ifBlank { null },
                assignedToName = cleanAssignee,
                resolvedAssigneeIdentity = resolvedEmail,
                description = cleanDesc,
                tags = cleanTags,
                areaPath = resolvedArea,
                iterationPath = resolvedIteration,
                extraFields = extraFields,
                fieldDefinitions = fieldDefinitions
            )
            result.fold(
                onSuccess = { serverCreated ->
                    val finalCreated = serverCreated.copy(
                        areaPath = serverCreated.areaPath ?: resolvedArea,
                        iterationPath = serverCreated.iterationPath ?: resolvedIteration,
                        boardOrder = serverCreated.boardOrder ?: nextBoardOrder
                    )
                    recordServerSyncedItem(finalCreated)
                    allWorkItems.value = (allWorkItems.value.filterNot { it.id == finalCreated.id } + finalCreated)
                    onPersistSnapshot(org)
                    filterDelegate.userManuallySelectedType = true
                    filterDelegate.setTypeFilter(finalCreated.workItemType)
                    val currentStateFilter = filterDelegate.stateFilter.value
                    if (currentStateFilter != null &&
                        !currentStateFilter.equals("All", ignoreCase = true) &&
                        !currentStateFilter.equals(finalCreated.state, ignoreCase = true)
                    ) {
                        filterDelegate.setStateFilter("All")
                    }
                    onResult(Result.success(finalCreated))
                },
                onFailure = { err ->
                    onResult(Result.failure(err))
                }
            )
        }
    }
}
