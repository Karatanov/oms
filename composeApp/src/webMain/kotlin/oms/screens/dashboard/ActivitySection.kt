package oms.screens.dashboard

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import oms.components.WorkspaceSearchField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SortByAlpha
import oms.components.toOmsDateTime
import oms.components.buttonHandCursor
import oms.components.safeTextInput
import oms.localization.LocalizationManager
import oms.data.ApiActivity
import oms.data.ApiUser


@Composable
fun ActivitySection(
    activities: List<ApiActivity>, users: List<ApiUser>,
    loading: Boolean = false, loadFailed: Boolean = false, onRetry: (() -> Unit)? = null
) {
    var activityQuery by remember { mutableStateOf("") }
    var userSortAscending by remember { mutableStateOf<Boolean?>(null) }
    val usersByLogin = users.associateBy { it.username.lowercase() }

    fun userLabel(activity: ApiActivity): String {
        val login = activity.userLogin.orEmpty()
        val user = usersByLogin[login.lowercase()]
        val fullName = user?.let {
            listOf(it.firstName, it.lastName).filter(String::isNotBlank).joinToString(" ")
        }.orEmpty()
        return when {
            fullName.isNotBlank() && login.isNotBlank() -> "$fullName · $login"
            fullName.isNotBlank() -> fullName
            login.isNotBlank() -> login
            else -> LocalizationManager.t("activity_user_unspecified")
        }
    }

    val terms = remember(activityQuery) { activityQuery.trim().split(Regex("\\s+")).filter(String::isNotEmpty) }
    val matchingActivities = if (terms.isEmpty()) activities else activities.filter { activity ->
        val fields = listOf(userLabel(activity), activity.action.toActivityLabel(), activity.createdAt.toOmsDateTime())
        terms.all { term -> fields.any { it.contains(term, ignoreCase = true) } }
    }
    val visibleActivities = when (userSortAscending) {
        true -> matchingActivities.sortedBy { userLabel(it).lowercase() }
        false -> matchingActivities.sortedByDescending { userLabel(it).lowercase() }
        null -> matchingActivities
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)
    ) {

        Column(
            modifier = Modifier.padding(16.dp)
        ) {

            Text(
                text = LocalizationManager.t("recent_activity"),
                style = MaterialTheme.typography.titleMedium
            )

            oms.components.WorkspaceTextButton(onClick = { activityQuery = "" }) { Text(LocalizationManager.t("reset_filters")) }
            Spacer(modifier = Modifier.height(12.dp))

            @Composable
            fun ActivitySearch(modifier: Modifier) {
                WorkspaceSearchField(activityQuery, { activityQuery = it.safeTextInput(200) },
                    LocalizationManager.t("activity_user_search"), modifier)
            }
            @Composable
            fun SortButton(modifier: Modifier) {
                oms.components.WorkspaceOutlinedButton(
                    onClick = {
                        userSortAscending = when (userSortAscending) {
                            null -> true
                            true -> false
                            false -> null
                        }
                    },
                    modifier = modifier.heightIn(min = 48.dp).buttonHandCursor()
                ) {
                    Icon(Icons.Default.SortByAlpha, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(LocalizationManager.t(when (userSortAscending) {
                        null -> "activity_user_sort"
                        true -> "activity_user_sort_ascending"
                        false -> "activity_user_sort_descending"
                    }))
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                if (maxWidth < 520.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActivitySearch(Modifier.fillMaxWidth())
                        SortButton(Modifier.fillMaxWidth())
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        ActivitySearch(Modifier.weight(1f))
                        SortButton(Modifier)
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (loading || loadFailed) {
                oms.components.ContentState(
                    LocalizationManager.t(if (loadFailed) "activity_load_failed" else "loading_records"),
                    loading = loading, error = loadFailed, onRetry = if (loadFailed) onRetry else null
                )
            }
            if (activities.isEmpty() && (loading || loadFailed)) return@Column
            if (activities.isEmpty()) {
                Text(LocalizationManager.t("no_recent_activity"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (visibleActivities.isEmpty()) {
                Text(LocalizationManager.t("no_activity_search_results"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                visibleActivities.forEach { activity ->
                    HorizontalDivider()
                    Spacer(modifier = Modifier.height(8.dp))
                    ActivityRow(
                        activity.action.toActivityLabel(),
                        userLabel(activity),
                        activity.createdAt.toOmsDateTime().ifBlank { activity.createdAt.replace('T', ' ') }
                    )
                }
            }
        }
    }
}

private fun String.toActivityLabel(): String = when (this) {
    "project_created" -> LocalizationManager.t("activity_project_created")
    "project_deleted" -> LocalizationManager.t("activity_project_deleted")
    "project_archived" -> LocalizationManager.t("activity_project_archived")
    "project_restored" -> LocalizationManager.t("activity_project_restored")
    "permanent_delete" -> LocalizationManager.t("activity_permanent_delete")
    "inspection_imported" -> LocalizationManager.t("activity_inspection_imported")
    "inspection_manual_created" -> LocalizationManager.t("activity_inspection_manual_created")
    "inspection_manual_updated" -> LocalizationManager.t("activity_inspection_manual_updated")
    "inspection_status_updated" -> LocalizationManager.t("activity_inspection_status_updated")
    "inspection_source_file_replaced" -> LocalizationManager.t("activity_inspection_source_file_replaced")
    "financial_record_created" -> LocalizationManager.t("activity_financial_created")
    "financial_records_imported" -> LocalizationManager.t("activity_financial_imported")
    "payment_monitoring_imported" -> LocalizationManager.t("activity_payment_monitoring_imported")
    "login_success" -> LocalizationManager.t("admin_successful_logins")
    "workspace_visit" -> LocalizationManager.t("admin_workspace_visits")
    "financial_record_moved" -> LocalizationManager.t("activity_financial_moved")
    "projects_bulk_status_updated" -> LocalizationManager.t("activity_projects_bulk_status_updated")
    "projects_bulk_reassigned" -> LocalizationManager.t("activity_projects_bulk_reassigned")
    "user_created" -> LocalizationManager.t("activity_user_created")
    "user_updated" -> LocalizationManager.t("activity_user_updated")
    "user_status_changed" -> LocalizationManager.t("activity_user_status_changed")
    "user_role_changed" -> LocalizationManager.t("activity_user_role_changed")
    "user_password_reset" -> LocalizationManager.t("activity_user_password_reset")
    "user_deleted" -> LocalizationManager.t("activity_user_deleted")
    "user_archived" -> LocalizationManager.t("activity_user_archived")
    "user_restored" -> LocalizationManager.t("activity_user_restored")
    "user_activated" -> LocalizationManager.t("activity_user_activated")
    else -> when {
        isBlank() -> LocalizationManager.t("activity_action_unspecified")
        contains('_') -> trim().replace('_', ' ').replaceFirstChar { it.uppercaseChar() }
        else -> this
    }
}
