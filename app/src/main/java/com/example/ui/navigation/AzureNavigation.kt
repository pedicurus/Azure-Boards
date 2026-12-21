package com.example.ui.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.ui.screens.ConnectionScreen
import com.example.ui.screens.WorkItemsScreen
import com.example.ui.viewmodel.ConnectionViewModel
import com.example.ui.viewmodel.NotificationsViewModel
import com.example.ui.viewmodel.WorkItemsViewModel
import kotlinx.serialization.Serializable

/**
 * Type-safe navigation destinations for the Azure Boards app using Kotlinx Serialization.
 */
sealed interface AzureRoute {
    @Serializable
    data object Connection : AzureRoute

    @Serializable
    data object WorkItems : AzureRoute
}

// Backwards-compatible alias for any legacy references
typealias AzureDestination = AzureRoute

@Composable
fun AzureBoardsNavHost(
    connectionViewModel: ConnectionViewModel,
    workItemsViewModel: WorkItemsViewModel,
    notificationsViewModel: NotificationsViewModel,
    navController: NavHostController = rememberNavController()
) {
    val connectionUiState by connectionViewModel.uiState.collectAsStateWithLifecycle()
    val isRestoringSession by connectionViewModel.isRestoringSession.collectAsStateWithLifecycle()

    // While a saved session loads its offline cache, show only the app background instead of
    // flashing the sign-in screen before the board appears.
    if (isRestoringSession) {
        Box(modifier = Modifier.fillMaxSize())
        return
    }

    val isConnected = connectionUiState.isConnected
    val startDestination: Any = if (isConnected) AzureRoute.WorkItems else AzureRoute.Connection

    LaunchedEffect(isConnected) {
        val currentDestination = navController.currentDestination
        if (isConnected) {
            if (currentDestination?.hasRoute<AzureRoute.WorkItems>() != true) {
                navController.navigate(AzureRoute.WorkItems) {
                    popUpTo<AzureRoute.Connection> { inclusive = true }
                    launchSingleTop = true
                }
            }
        } else {
            if (currentDestination?.hasRoute<AzureRoute.Connection>() != true) {
                navController.navigate(AzureRoute.Connection) {
                    popUpTo<AzureRoute.WorkItems> { inclusive = true }
                    launchSingleTop = true
                }
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = startDestination,
        enterTransition = { fadeIn() },
        exitTransition = { fadeOut() },
        popEnterTransition = { fadeIn() },
        popExitTransition = { fadeOut() }
    ) {
        composable<AzureRoute.Connection> {
            val isWorkItemsLoading by workItemsViewModel.isLoading.collectAsStateWithLifecycle()
            ConnectionScreen(
                initialOrg = connectionViewModel.getInitialOrg(),
                availableAccounts = connectionViewModel.availableAccounts,
                isLoading = isWorkItemsLoading || connectionUiState.isLoading,
                errorMessage = connectionUiState.errorMessage,
                onConnect = { org, pat, remember ->
                    connectionViewModel.connect(org, pat, remember)
                },
                onRetry = connectionViewModel::retryConnection,
                onDismissError = connectionViewModel::clearError
            )
        }

        composable<AzureRoute.WorkItems> {
            val workItemsUiState by workItemsViewModel.uiState.collectAsStateWithLifecycle()
            val notificationsUiState by notificationsViewModel.uiState.collectAsStateWithLifecycle()

            WorkItemsScreen(
                organization = connectionUiState.activeOrganization.ifBlank { workItemsUiState.organization },
                organizations = connectionUiState.organizations,
                defaultOrganization = connectionUiState.defaultOrganization,
                defaultOrgProjects = connectionUiState.defaultOrgProjects,
                projectsByOrg = connectionUiState.projectsByOrg,
                defaultProjectsByOrg = connectionUiState.defaultProjectsByOrg,
                workItems = workItemsUiState.workItems,
                allWorkItems = workItemsUiState.allWorkItems,
                searchQuery = workItemsUiState.searchQuery,
                selectedType = workItemsUiState.selectedType,
                selectedState = workItemsUiState.selectedState,
                selectedProject = workItemsUiState.selectedProject,
                selectedArea = workItemsUiState.selectedArea,
                selectedIteration = workItemsUiState.selectedIteration,
                availableTypes = workItemsUiState.availableTypes,
                availableStates = workItemsUiState.availableStates,
                availableProjects = workItemsUiState.availableProjects,
                defaultProject = connectionUiState.defaultProject,
                availableAssignees = workItemsUiState.availableAssignees,
                availableTags = workItemsUiState.availableTags,
                availableAreas = workItemsUiState.availableAreas,
                availableIterations = workItemsUiState.availableIterations,
                activeFilterFields = workItemsUiState.activeFilterFields,
                availableFilterFields = workItemsUiState.availableFilterFields,
                selectedFieldFilters = workItemsUiState.selectedFieldFilters,
                filterOptionsByField = workItemsUiState.filterOptionsByField,
                availableFormFields = workItemsUiState.availableFormFields,
                pinnedFormFieldRefs = workItemsUiState.pinnedFormFieldRefs,
                formFieldOptionsByRef = workItemsUiState.formFieldOptionsByRef,
                getAreasForProject = workItemsViewModel::getAreasForProject,
                getIterationsForProject = workItemsViewModel::getIterationsForProject,
                isLoading = workItemsUiState.isLoading,
                isLoadingMore = workItemsUiState.isLoadingMore,
                isSearchingServer = workItemsUiState.isSearchingServer,
                isPullRefreshing = workItemsUiState.isPullRefreshing,
                hasMoreItems = workItemsUiState.hasMoreItems,
                onLoadMore = workItemsViewModel::loadMoreWorkItems,
                selectedWorkItem = workItemsUiState.selectedWorkItem,
                parentWorkItem = workItemsUiState.selectedWorkItemParent,
                childWorkItems = workItemsUiState.childWorkItems,
                selectedWorkItemComments = workItemsUiState.selectedWorkItemComments,
                isLoadingComments = workItemsUiState.isLoadingComments,
                assignedNotifications = notificationsUiState.assignedNotifications,
                mentionedNotifications = notificationsUiState.mentionedNotifications,
                unreadNotificationsCount = notificationsUiState.unreadNotificationsCount,
                isSyncingNotifications = notificationsUiState.isSyncingNotifications,
                errorMessage = connectionUiState.errorMessage,
                onDismissError = connectionViewModel::clearError,
                onRefreshNotifications = {
                    notificationsViewModel.syncNotificationsForActiveOrganization(postDeviceNotifications = true)
                },
                onNotificationClick = notificationsViewModel::onNotificationClicked,
                onMarkAllNotificationsRead = notificationsViewModel::markAllNotificationsRead,
                getAllowedChildTypes = workItemsViewModel::getAllowedChildTypesForWorkItem,
                getAllowedChildTypesForType = workItemsViewModel::getAllowedChildTypesForType,
                getAllowedParentTypes = workItemsViewModel::getAllowedParentTypesForWorkItem,
                getAllowedParentTypesForType = workItemsViewModel::getAllowedParentTypesForType,
                getStatesForWorkItem = workItemsViewModel::getStatesForWorkItem,
                getStatesForChildType = { proj, type -> workItemsViewModel.getStatesForType(proj, type) },
                onCreateWorkItem = workItemsViewModel::createWorkItem,
                onAddChildWorkItem = workItemsViewModel::addChildWorkItem,
                onAddExistingChildWorkItem = workItemsViewModel::addExistingChildWorkItem,
                onRemoveChildWorkItem = workItemsViewModel::removeChildWorkItem,
                onCreateParentWorkItem = workItemsViewModel::createParentWorkItem,
                onAddExistingParentWorkItem = workItemsViewModel::addExistingParentWorkItem,
                onUnlinkParentWorkItem = workItemsViewModel::unlinkParentWorkItem,
                onAddComment = workItemsViewModel::addCommentToWorkItem,
                onSearchChange = workItemsViewModel::setSearchQuery,
                onTypeSelect = workItemsViewModel::setTypeFilter,
                onStateSelect = workItemsViewModel::setStateFilter,
                onProjectSelect = workItemsViewModel::setProject,
                onAreaSelect = workItemsViewModel::setAreaFilter,
                onIterationSelect = workItemsViewModel::setIterationFilter,
                onFieldFilterChange = workItemsViewModel::setFieldFilter,
                onToggleActiveFilterField = workItemsViewModel::toggleActiveFilterField,
                onResetFilterLayoutToDefault = workItemsViewModel::resetActiveFilterLayoutToDefault,
                onTogglePinnedFormField = workItemsViewModel::togglePinnedFormField,
                onClearPinnedFormFields = workItemsViewModel::clearPinnedFormFields,
                onResetSecondaryFilters = workItemsViewModel::resetSecondaryFilterValues,
                onOrganizationSelect = connectionViewModel::switchOrganization,
                onDefaultOrganizationSelect = connectionViewModel::setDefaultOrganization,
                onDefaultProjectSelect = connectionViewModel::setDefaultProject,
                onDefaultProjectForOrgSelect = connectionViewModel::setDefaultProjectForOrg,
                onSaveOrganizationAccount = connectionViewModel::saveOrganizationFromSettings,
                onRemoveOrganization = connectionViewModel::removeOrganization,
                onWorkItemClick = workItemsViewModel::selectWorkItem,
                onOpenRelatedWorkItem = workItemsViewModel::openWorkItemInDetailHierarchy,
                onNavigateBackInDetail = workItemsViewModel::navigateBackInDetail,
                onDismissDetail = workItemsViewModel::dismissDetail,
                onRefresh = workItemsViewModel::refreshWorkItems,
                onDisconnect = connectionViewModel::disconnect,
                onUpdateWorkItem = workItemsViewModel::updateWorkItem
            )
        }
    }
}
