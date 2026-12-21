package oms.screens

import oms.components.ExpandableTableText
import oms.components.PasswordGuidance
import oms.components.passwordRequirement

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.launch
import oms.components.SortableTableHeader
import oms.data.ApiRole
import oms.data.ApiUser
import oms.data.ApiActivity
import oms.data.OmsApiClient
import oms.data.UpdateUserRequest
import oms.data.CreateUserRequest
import oms.components.RoleChip
import oms.components.TableActionIconButton
import oms.components.toOmsDateTime
import oms.components.InlineOptionPicker
import oms.components.safeTextInput
import oms.components.WasmSafeOverlay
import oms.localization.LocalizationManager
import oms.screens.dashboard.ActivitySection
import androidx.compose.ui.graphics.Color
import kotlin.js.JsName

@JsName("omsBuildVersion") private external fun omsBuildVersion(): String
@JsName("omsBuildCommit") private external fun omsBuildCommit(): String
@JsName("omsBuildDate") private external fun omsBuildDate(): String

private enum class UserSort { Id, Username, FullName, Email, Role, Status, LastLogin, Region, Department, Language, Created, FailedAttempts, LockedUntil, Updated }

@Composable
private fun UserStatusChip(status: String) {
    val color = when (status.lowercase()) {
        "active" -> Color(0xFF2E7D32)
        "disabled" -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    oms.components.OmsBadge(LocalizationManager.t("user_status_${status.lowercase()}").takeIf { it != "user_status_${status.lowercase()}" } ?: status, color)
}

/**
 * Explains the permissions that are actually enforced by the route layer.
 * Keeping the explanation next to the role selector prevents administrators
 * from having to infer access levels from internal role codes.
 */
@Composable
private fun RolePermissionsHint(roleCode: String) {
    val key = "role_${roleCode.lowercase()}_permissions"
    val description = LocalizationManager.t(key)
    if (description != key) {
        Text(
            description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private val accountLanguages = mapOf("uk" to "Українська", "en" to "English")

private fun accountLanguageName(code: String): String =
    accountLanguages[code.trim().lowercase()] ?: code.trim().ifBlank { "—" }

/** Vector flags do not depend on emoji font support in the browser renderer. */
@Composable
private fun LanguageFlag(language: String) {
    val code = language.trim().lowercase()
    val name = accountLanguageName(code)
    if (code !in accountLanguages) {
        Text(name, style = MaterialTheme.typography.bodySmall)
        return
    }
    oms.components.OmsTooltipBox(tooltip = { Text(name) }) {
        Canvas(Modifier.size(32.dp, 21.dp).clipToBounds().semantics { contentDescription = name }) {
            if (code == "en") {
                drawRect(Color(0xFF012169))
                for ((color, thickness) in listOf(Color.White to .30f, Color(0xFFC8102E) to .12f)) {
                    drawLine(color, Offset.Zero, Offset(size.width, size.height), strokeWidth = size.height * thickness)
                    drawLine(color, Offset(size.width, 0f), Offset(0f, size.height), strokeWidth = size.height * thickness)
                }
                for ((color, thickness) in listOf(Color.White to .42f, Color(0xFFC8102E) to .20f)) {
                    drawLine(color, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), strokeWidth = size.height * thickness)
                    drawLine(color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), strokeWidth = size.height * thickness)
                }
            } else {
                drawRect(Color(0xFF0057B7), size = Size(size.width, size.height / 2))
                drawRect(Color(0xFFFFDD00), topLeft = Offset(0f, size.height / 2), size = Size(size.width, size.height / 2))
            }
            drawRect(Color(0x22000000), style = Stroke(width = 1.dp.toPx()))
        }
    }
}

@Composable
fun AdminScreen() {
    val buildMarker = remember {
        val version = runCatching(::omsBuildVersion).getOrDefault("1.0")
        val commit = runCatching(::omsBuildCommit).getOrDefault("").takeUnless { it.startsWith("__OMS_") }
        val updatedAt = runCatching(::omsBuildDate).getOrDefault("").takeUnless { it.startsWith("__OMS_") }
        listOfNotNull("v$version", commit?.take(12), updatedAt?.takeIf(String::isNotBlank)).joinToString(" · ")
    }
    var search by remember { mutableStateOf("") }
    var users by remember { mutableStateOf<List<ApiUser>>(emptyList()) }
    var archiveFilter by remember { mutableStateOf("active") }
    var loadAttempt by remember { mutableStateOf(0) }
    var loading by remember(archiveFilter, loadAttempt) { mutableStateOf(true) }
    var loadFailed by remember(archiveFilter, loadAttempt) { mutableStateOf(false) }
    var roles by remember { mutableStateOf<List<ApiRole>>(emptyList()) }
    var activities by remember { mutableStateOf<List<ApiActivity>>(emptyList()) }
    var selectedUser by remember { mutableStateOf<ApiUser?>(null) }
    var userPendingDeletion by remember { mutableStateOf<ApiUser?>(null) }
    var userPendingPermanentDeletion by remember { mutableStateOf<ApiUser?>(null) }
    var permanentDeleteDependencies by remember { mutableStateOf<Map<String, Long>?>(null) }
    var createUser by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    oms.navigation.ReportRouteReadiness(loading, loadFailed || errorMessage != null)
    var editUserError by remember { mutableStateOf<String?>(null) }
    var savingUser by remember { mutableStateOf(false) }
    var creatingUser by remember { mutableStateOf(false) }
    var createUserError by remember { mutableStateOf<String?>(null) }
    var sort by remember { mutableStateOf(UserSort.Username) }
    var ascending by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    val pageScrollState = rememberScrollState()
    var activityAttempt by remember { mutableStateOf(0) }
    var activitiesLoading by remember { mutableStateOf(true) }
    var activityLoadFailed by remember { mutableStateOf(false) }
    fun refreshActivities() { activityAttempt++ }
    fun refreshUserListAfterChange() {
        errorMessage = null
        loadAttempt++
        refreshActivities()
    }
    LaunchedEffect(archiveFilter, loadAttempt) {
        runCatching { OmsApiClient.users(archiveFilter) }.onSuccess { users = it }.onFailure { loadFailed = true }
        loading = false
    }
    var roleAttempt by remember { mutableStateOf(0) }
    var rolesLoading by remember(roleAttempt) { mutableStateOf(true) }
    var rolesFailed by remember(roleAttempt) { mutableStateOf(false) }
    LaunchedEffect(roleAttempt) {
        try {
            roles = OmsApiClient.roles()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            rolesFailed = true
        } finally {
            rolesLoading = false
        }
    }
    val roleNotice: @Composable () -> Unit = {
        if (roles.isEmpty()) {
            val key = when {
                rolesLoading -> "admin_roles_loading"
                rolesFailed -> "admin_roles_failed"
                else -> "admin_roles_empty"
            }
            oms.components.ContentState(LocalizationManager.t(key), loading = rolesLoading, error = rolesFailed,
                onRetry = if (rolesLoading) null else ({ roleAttempt++ }))
        }
    }
    LaunchedEffect(activityAttempt) {
        activitiesLoading = true
        activityLoadFailed = false
        try {
            activities = OmsApiClient.dashboard().activities
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            activityLoadFailed = true
        } finally {
            activitiesLoading = false
        }
    }
    val matchingUsers = remember(users, search) {
        val terms = search.trim().split(Regex("\\s+")).filter(String::isNotEmpty)
        if (terms.isEmpty()) users else users.filter { user ->
            val fields = listOfNotNull(user.username, user.email, user.firstName, user.lastName, user.region, user.department)
            terms.all { term -> fields.any { it.contains(term, ignoreCase = true) } }
        }
    }
    val sortedUsers = matchingUsers.sortedWith(compareBy<ApiUser> {
        when (sort) {
            UserSort.Id -> it.id.toString().padStart(12, '0')
            UserSort.Username -> it.username
            UserSort.FullName -> "${it.firstName} ${it.lastName}"
            UserSort.Email -> it.email
            UserSort.Role -> it.role.name
            UserSort.Status -> it.status
            UserSort.LastLogin -> it.lastLoginAt.orEmpty()
            UserSort.Region -> it.region.orEmpty()
            UserSort.Department -> it.department.orEmpty()
            UserSort.Language -> accountLanguageName(it.preferredLang)
            UserSort.Created -> it.createdAt.orEmpty()
            UserSort.FailedAttempts -> it.failedLoginCount.toString().padStart(12, '0')
            UserSort.LockedUntil -> it.lockedUntil.orEmpty()
            UserSort.Updated -> it.updatedAt.orEmpty()
        }
    }.let { if (ascending) it else it.reversed() })
    fun changeSort(column: UserSort) { if (sort == column) ascending = !ascending else { sort = column; ascending = true } }

    Box(Modifier.fillMaxSize()) {
    Column(
        Modifier.fillMaxSize().verticalScroll(pageScrollState).padding(oms.layout.workspacePadding()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        oms.components.PageHeading(LocalizationManager.t("admin_title"), Icons.Default.AdminPanelSettings) {
            oms.components.WorkspaceButton(onClick = { errorMessage = null; createUser = true }) {
                Icon(Icons.Default.Add, null)
                Spacer(Modifier.width(8.dp))
                Text(LocalizationManager.t("create_user"))
            }
        }
        oms.components.WorkspaceSearchField(search, { search = it.safeTextInput(200) }, LocalizationManager.t("admin_search"))
        oms.components.WorkspaceOutlinedButton(onClick = { search = ""; archiveFilter = "active" }) {
            Text(LocalizationManager.t("reset_filters"))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("active", "archived", "all").forEach { filter ->
                oms.components.WorkspaceFilterChip(archiveFilter == filter, { archiveFilter = filter }, { Text(LocalizationManager.t("archive_filter_$filter")) })
            }
        }
        errorMessage?.let { oms.components.ContentState(it, error = true) }
        if (loading) oms.components.ContentState(LocalizationManager.t("loading_records"), loading = true)
        if (loadFailed) oms.components.ContentState(LocalizationManager.t("error_load_users"), error = true, onRetry = { loadAttempt++ })
        if (!loading && !loadFailed && sortedUsers.isEmpty()) {
            val emptyMessage = when {
                search.isNotBlank() && users.isNotEmpty() -> "no_search_results"
                archiveFilter == "archived" -> "admin_no_archived_users"
                archiveFilter == "active" -> "admin_no_active_users"
                else -> "admin_no_users"
            }
            oms.components.ContentState(LocalizationManager.t(emptyMessage))
        }
        // Unlike Card, a background does not clip the sticky table header.
        if (!loading && !loadFailed && sortedUsers.isNotEmpty()) Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
            val actionWidth = if (archiveFilter == "active") 96.dp else 144.dp
            val tableWidth = 1950.dp + actionWidth
            oms.components.ScrollableTable(
                Modifier.padding(16.dp),
                pageScrollState = pageScrollState,
                header = {
                    Row(Modifier.width(tableWidth).padding(vertical = 6.dp)) {
                        SortableTableHeader(LocalizationManager.t("username"), sort == UserSort.Username, ascending, { changeSort(UserSort.Username) }, Modifier.width(130.dp))
                        AdminStaticHeader(LocalizationManager.t("actions"), actionWidth)
                        SortableTableHeader(LocalizationManager.t("full_name"), sort == UserSort.FullName, ascending, { changeSort(UserSort.FullName) }, Modifier.width(180.dp))
                        SortableTableHeader(LocalizationManager.t("email"), sort == UserSort.Email, ascending, { changeSort(UserSort.Email) }, Modifier.width(220.dp))
                        SortableTableHeader(LocalizationManager.t("role"), sort == UserSort.Role, ascending, { changeSort(UserSort.Role) }, Modifier.width(150.dp))
                        SortableTableHeader(LocalizationManager.t("status"), sort == UserSort.Status, ascending, { changeSort(UserSort.Status) }, Modifier.width(110.dp))
                        SortableTableHeader(LocalizationManager.t("region"), sort == UserSort.Region, ascending, { changeSort(UserSort.Region) }, Modifier.width(130.dp))
                        SortableTableHeader(LocalizationManager.t("department"), sort == UserSort.Department, ascending, { changeSort(UserSort.Department) }, Modifier.width(150.dp))
                        SortableTableHeader(LocalizationManager.t("language"), sort == UserSort.Language, ascending, { changeSort(UserSort.Language) }, Modifier.width(80.dp))
                        SortableTableHeader(LocalizationManager.t("last_login"), sort == UserSort.LastLogin, ascending, { changeSort(UserSort.LastLogin) }, Modifier.width(170.dp))
                        SortableTableHeader(LocalizationManager.t("failed_login_attempts"), sort == UserSort.FailedAttempts, ascending, { changeSort(UserSort.FailedAttempts) }, Modifier.width(120.dp))
                        SortableTableHeader(LocalizationManager.t("locked_until"), sort == UserSort.LockedUntil, ascending, { changeSort(UserSort.LockedUntil) }, Modifier.width(170.dp))
                        SortableTableHeader(LocalizationManager.t("created_at"), sort == UserSort.Created, ascending, { changeSort(UserSort.Created) }, Modifier.width(170.dp))
                        SortableTableHeader(LocalizationManager.t("updated_at"), sort == UserSort.Updated, ascending, { changeSort(UserSort.Updated) }, Modifier.width(170.dp))
                    }
                    HorizontalDivider()
                }
            ) {
                sortedUsers.forEach { user ->
                    Row(Modifier.width(tableWidth).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        ExpandableTableText(user.username, Modifier.width(130.dp))
                        Row(Modifier.width(actionWidth), verticalAlignment = Alignment.CenterVertically) {
                            TableActionIconButton(LocalizationManager.t("edit_user"), Icons.Default.Edit) {
                                editUserError = null
                                savingUser = false
                                selectedUser = user
                            }
                            if (user.isArchived) TableActionIconButton(LocalizationManager.t("restore"), Icons.Default.Unarchive) {
                                scope.launch {
                                    val restored = try {
                                        OmsApiClient.restoreUser(user.id)
                                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        false
                                    }
                                    if (restored) refreshUserListAfterChange()
                                    else errorMessage = LocalizationManager.t("restore_user_failed").replace("{name}", user.username)
                                }
                            } else TableActionIconButton(LocalizationManager.t("archive"), Icons.Default.Archive) { userPendingDeletion = user }
                            if (user.isArchived) TableActionIconButton(LocalizationManager.t("permanently_delete"), Icons.Default.DeleteForever) {
                                userPendingPermanentDeletion = user
                                permanentDeleteDependencies = null
                                scope.launch {
                                    permanentDeleteDependencies = runCatching { OmsApiClient.userPermanentDeleteDependencies(user.id) }
                                        .getOrDefault(mapOf("unable to verify dependencies" to 1L))
                                }
                            }
                        }
                        ExpandableTableText(listOf(user.firstName, user.lastName).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "—" }, Modifier.width(180.dp))
                        ExpandableTableText(user.email, Modifier.width(220.dp))
                        Box(Modifier.width(150.dp)) { RoleChip(user.role.code) }
                        Box(Modifier.width(110.dp)) { UserStatusChip(user.status) }
                        ExpandableTableText(user.region.orEmpty().ifBlank { "—" }, Modifier.width(130.dp))
                        ExpandableTableText(user.department.orEmpty().ifBlank { "—" }, Modifier.width(150.dp))
                        Box(Modifier.width(80.dp), contentAlignment = Alignment.CenterStart) {
                            LanguageFlag(user.preferredLang)
                        }
                        Text(user.lastLoginAt.toOmsDateTime().ifBlank { "—" }, Modifier.width(170.dp))
                        Text(user.failedLoginCount.toString(), Modifier.width(120.dp))
                        Text(user.lockedUntil.toOmsDateTime().ifBlank { "—" }, Modifier.width(170.dp))
                        Text(user.createdAt.toOmsDateTime().ifBlank { "—" }, Modifier.width(170.dp))
                        Text(user.updatedAt.toOmsDateTime().ifBlank { "—" }, Modifier.width(170.dp))
                    }
                    HorizontalDivider()
                }
            }
        }
        ActivitySection(activities, users, loading = activitiesLoading, loadFailed = activityLoadFailed, onRetry = ::refreshActivities)
        AdminTrafficCard()

        Text(
            buildMarker,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .55f),
            textAlign = TextAlign.End
        )
    }
    selectedUser?.let { user -> WasmSafeOverlay(onDismiss = {
            if (!savingUser) {
                selectedUser = null
                editUserError = null
            }
        }, errorMessage = null) {
            EditUserDialog(user, roles, roleNotice, editUserError, savingUser, onDismiss = {
                if (!savingUser) {
                    editUserError = null
                    selectedUser = null
                }
            }) { updated ->
                savingUser = true
                editUserError = null
                scope.launch {
                    runCatching { OmsApiClient.updateUser(user.id, updated) }
                        .onSuccess { saved ->
                            users = users.map { if (it.id == saved.id) saved else it }
                            refreshActivities()
                            editUserError = null
                            selectedUser = null
                        }
                        .onFailure {
                            editUserError = LocalizationManager.t("error_save_user")
                                .replace("{message}", it.message ?: LocalizationManager.t("unknown_error"))
                        }
                    savingUser = false
                }
            }
        }
        }
    if (createUser) { WasmSafeOverlay(onDismiss = { if (!creatingUser) { createUser = false; createUserError = null } }, errorMessage = null) {
            CreateUserDialog(roles, roleNotice, createUserError, creatingUser, onDismiss = { createUser = false; createUserError = null }) { request ->
                if (creatingUser) return@CreateUserDialog
                creatingUser = true
                createUserError = null
                scope.launch {
                    runCatching { OmsApiClient.createUser(request) }
                        .onSuccess { created -> users = users + created; createUser = false; refreshActivities() }
                        .onFailure { createUserError = LocalizationManager.t("error_create_user").replace("{message}", it.message ?: LocalizationManager.t("unknown_error")) }
                    creatingUser = false
                }
            }
        }
        }
    userPendingDeletion?.let { user -> WasmSafeOverlay(onDismiss = { userPendingDeletion = null }, errorMessage = errorMessage) {
            Card(Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(LocalizationManager.t("archive"), style = MaterialTheme.typography.titleLarge)
                    Text(user.username, style = MaterialTheme.typography.titleMedium)
                    Text(LocalizationManager.t("archive_confirmation"))
                    oms.components.WrappingActions(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    oms.components.WorkspaceOutlinedButton(onClick = { userPendingDeletion = null }) { Text(LocalizationManager.t("cancel")) }
                    oms.components.WorkspaceButton(
                        onClick = {
                            scope.launch {
                                if (OmsApiClient.archiveUser(user.id)) {
                                    userPendingDeletion = null
                                    refreshUserListAfterChange()
                                } else {
                                    errorMessage = LocalizationManager.t("error_delete_current_user")
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) { Text(LocalizationManager.t("archive")) }
                    }
                }
            }
        }
        }
    userPendingPermanentDeletion?.let { user -> WasmSafeOverlay(onDismiss = { userPendingPermanentDeletion = null }, errorMessage = errorMessage) {
            Card(Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(LocalizationManager.t("permanently_delete"), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.error)
                    Text(LocalizationManager.t("permanent_delete_warning"))
                    when (val dependencies = permanentDeleteDependencies) {
                        null -> CircularProgressIndicator()
                        else -> if (dependencies.isEmpty()) Text(LocalizationManager.t("no_delete_dependencies"))
                        else Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(LocalizationManager.t("delete_dependencies_found"), fontWeight = FontWeight.SemiBold)
                            dependencies.forEach { (name, count) -> Text("• $count $name") }
                        }
                    }
                    oms.components.WrappingActions(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                        oms.components.WorkspaceOutlinedButton(onClick = { userPendingPermanentDeletion = null }) { Text(LocalizationManager.t("cancel")) }
                        oms.components.WorkspaceButton(
                            enabled = permanentDeleteDependencies?.isEmpty() == true,
                            onClick = {
                                scope.launch {
                                    if (OmsApiClient.permanentlyDeleteUser(user.id)) {
                                        users = users.filterNot { it.id == user.id }
                                        userPendingPermanentDeletion = null
                                        refreshActivities()
                                    } else errorMessage = LocalizationManager.t("permanent_delete_failed")
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                        ) { Text(LocalizationManager.t("permanently_delete")) }
                    }
                }
            }
        }
    }
}
}

@Composable
private fun AdminStaticHeader(text: String, width: androidx.compose.ui.unit.Dp) {
    Box(
        Modifier.width(width).height(oms.theme.OmsDimensions.TableHeaderHeight).padding(start = 8.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2
        )
    }
}

@Composable
private fun CreateUserDialog(roles: List<ApiRole>, roleNotice: @Composable () -> Unit, saveError: String?, saving: Boolean, onDismiss: () -> Unit, onSave: (CreateUserRequest) -> Unit) {
    var username by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var roleCode by remember { mutableStateOf(roles.firstOrNull()?.code ?: "") }
    var firstName by remember { mutableStateOf("") }
    var lastName by remember { mutableStateOf("") }
    var region by remember { mutableStateOf("") }
    var department by remember { mutableStateOf("") }
    var preferredLang by remember { mutableStateOf("uk") }
    var password by remember { mutableStateOf("") }
    val role = roles.firstOrNull { it.code == roleCode }
    val missingRequirement = passwordRequirement(password)
    Card(
        modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color.White)
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(LocalizationManager.t("create_user"), style = MaterialTheme.typography.titleLarge)
            Column(
                Modifier.fillMaxWidth().heightIn(max = 510.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
            OutlinedTextField(username, { username = it.safeTextInput(100) }, enabled = !saving, singleLine = true, label = { Text(LocalizationManager.t("username")) }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(email, { email = it.safeTextInput(320) }, enabled = !saving, singleLine = true, label = { Text(LocalizationManager.t("email")) }, modifier = Modifier.fillMaxWidth())
            oms.components.OmsPasswordField(
                password, { password = it.safeTextInput(256) }, LocalizationManager.t("password"),
                enabled = !saving,
                supportingText = { PasswordGuidance(password, missingRequirement) }
            )
            UserFormFieldPair(
                first = { fieldModifier ->
                    OutlinedTextField(firstName, { firstName = it.safeTextInput(200) }, enabled = !saving, singleLine = true,
                        label = { Text(LocalizationManager.t("first_name")) }, modifier = fieldModifier)
                },
                second = { fieldModifier ->
                    OutlinedTextField(lastName, { lastName = it.safeTextInput(200) }, enabled = !saving, singleLine = true,
                        label = { Text(LocalizationManager.t("last_name")) }, modifier = fieldModifier)
                }
            )
            UserFormFieldPair(
                first = { fieldModifier ->
                    OutlinedTextField(region, { region = it.safeTextInput(200) }, enabled = !saving, singleLine = true,
                        label = { Text(LocalizationManager.t("region")) }, modifier = fieldModifier)
                },
                second = { fieldModifier ->
                    OutlinedTextField(department, { department = it.safeTextInput(500) }, enabled = !saving, singleLine = true,
                        label = { Text(LocalizationManager.t("department")) }, modifier = fieldModifier)
                }
            )
            UserLanguagePicker(preferredLang, enabled = !saving) { preferredLang = it }
            roleNotice()
            InlineOptionPicker(enabled = !saving && roles.isNotEmpty(), options = roles, selected = role, prompt = LocalizationManager.t("select_role"), onSelect = { roleCode = it.code }, itemLabel = { LocalizationManager.t("role_${it.code.lowercase()}") })
            role?.let { RolePermissionsHint(it.code) }
            }
            saveError?.let { oms.components.ContentState(it, error = true) }
            oms.components.WrappingActions(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                oms.components.WorkspaceOutlinedButton(onClick = onDismiss, enabled = !saving) { Text(LocalizationManager.t("cancel")) }
            oms.components.WorkspaceButton(
                onClick = {
                    onSave(
                        CreateUserRequest(
                            username = username.trim(),
                            email = email.trim(),
                            password = password,
                            roleCode = roleCode,
                            firstName = firstName.trim(),
                            lastName = lastName.trim(),
                            status = "active",
                            region = region.trim().ifBlank { null },
                            department = department.trim().ifBlank { null },
                            preferredLang = preferredLang
                        )
                    )
                },
                enabled = !saving && username.isNotBlank() && email.contains('@') && missingRequirement == null && role != null
            ) {
                if (saving) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(Modifier.width(8.dp))
                }
                Text(LocalizationManager.t(if (saving) "saving_user" else "create"))
            }
            }
        }
    }
}

@Composable
private fun EditUserDialog(
    user: ApiUser,
    roles: List<ApiRole>,
    roleNotice: @Composable () -> Unit,
    saveError: String?,
    saving: Boolean,
    onDismiss: () -> Unit,
    onSave: (UpdateUserRequest) -> Unit
) {
    var username by remember(user.id) { mutableStateOf(user.username) }
    var email by remember(user.id) { mutableStateOf(user.email) }
    var roleCode by remember(user.id) { mutableStateOf(user.role.code) }
    var password by remember(user.id) { mutableStateOf("") }
    val missingRequirement = passwordRequirement(password)
    var firstName by remember(user.id) { mutableStateOf(user.firstName) }
    var lastName by remember(user.id) { mutableStateOf(user.lastName) }
    var status by remember(user.id) { mutableStateOf(user.status.takeIf { it in setOf("active", "disabled") } ?: "disabled") }
    var region by remember(user.id) { mutableStateOf(user.region.orEmpty()) }
    var department by remember(user.id) { mutableStateOf(user.department.orEmpty()) }
    var preferredLang by remember(user.id) { mutableStateOf(user.preferredLang) }
    val role = roles.firstOrNull { it.code == roleCode }
    Card(
        modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color.White)
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(LocalizationManager.t("edit_user"), style = MaterialTheme.typography.titleLarge)
            Column(
                Modifier.fillMaxWidth().heightIn(max = 510.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
            OutlinedTextField(username, { username = it.safeTextInput(100) }, enabled = !saving, singleLine = true, label = { Text(LocalizationManager.t("username")) }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(email, { email = it.safeTextInput(320) }, enabled = !saving, singleLine = true, label = { Text(LocalizationManager.t("email")) }, modifier = Modifier.fillMaxWidth())
            UserFormFieldPair(
                first = { fieldModifier ->
                    OutlinedTextField(firstName, { firstName = it.safeTextInput(200) }, enabled = !saving, singleLine = true,
                        label = { Text(LocalizationManager.t("first_name")) }, modifier = fieldModifier)
                },
                second = { fieldModifier ->
                    OutlinedTextField(lastName, { lastName = it.safeTextInput(200) }, enabled = !saving, singleLine = true,
                        label = { Text(LocalizationManager.t("last_name")) }, modifier = fieldModifier)
                }
            )
            UserFormFieldPair(
                first = { fieldModifier ->
                    OutlinedTextField(region, { region = it.safeTextInput(200) }, enabled = !saving, singleLine = true,
                        label = { Text(LocalizationManager.t("region")) }, modifier = fieldModifier)
                },
                second = { fieldModifier ->
                    OutlinedTextField(department, { department = it.safeTextInput(500) }, enabled = !saving, singleLine = true,
                        label = { Text(LocalizationManager.t("department")) }, modifier = fieldModifier)
                }
            )
            Text(LocalizationManager.t("status"), style = MaterialTheme.typography.labelLarge)
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("active", "disabled").forEach { value ->
                    oms.components.WorkspaceFilterChip(
                        selected = status.equals(value, ignoreCase = true),
                        onClick = { status = value },
                        enabled = !saving,
                        label = { Text(LocalizationManager.t("user_status_$value")) }
                    )
                }
            }
            if (status.equals("disabled", ignoreCase = true)) {
                Text(LocalizationManager.t("disabled_account_sign_in_hint"), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            UserLanguagePicker(preferredLang, enabled = !saving) { preferredLang = it }
            roleNotice()
            InlineOptionPicker(enabled = !saving && roles.isNotEmpty(), options = roles, selected = role, prompt = roleCode, onSelect = { roleCode = it.code }, itemLabel = { LocalizationManager.t("role_${it.code.lowercase()}") })
            role?.let { RolePermissionsHint(it.code) }
            oms.components.OmsPasswordField(
                password, { password = it.safeTextInput(256) }, LocalizationManager.t("new_password_optional"),
                enabled = !saving,
                supportingText = { PasswordGuidance(password, missingRequirement) }
            )
            }
            saveError?.let { oms.components.ContentState(it, error = true) }
            oms.components.WrappingActions(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                oms.components.WorkspaceOutlinedButton(onClick = onDismiss, enabled = !saving) { Text(LocalizationManager.t("cancel")) }
            oms.components.WorkspaceButton(
                onClick = { onSave(UpdateUserRequest(username, email, roleCode, password.ifBlank { null }, firstName, lastName, status, region, department, preferredLang)) },
                enabled = !saving && username.isNotBlank() && email.contains('@') && (password.isEmpty() || missingRequirement == null)
            ) {
                if (saving) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(Modifier.width(8.dp))
                }
                Text(LocalizationManager.t(if (saving) "saving_user" else "save"))
            }
            }
        }
    }
}

@Composable
private fun UserFormFieldPair(
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 520.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                first(Modifier.fillMaxWidth())
                second(Modifier.fillMaxWidth())
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                first(Modifier.weight(1f))
                second(Modifier.weight(1f))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UserLanguagePicker(selected: String, enabled: Boolean, onSelect: (String) -> Unit) {
    Text(LocalizationManager.t("language"), style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        accountLanguages.forEach { (code, name) ->
            oms.components.WorkspaceFilterChip(selected = selected.equals(code, ignoreCase = true), onClick = { onSelect(code) },
                enabled = enabled, label = { Text(name) })
        }
    }
}
