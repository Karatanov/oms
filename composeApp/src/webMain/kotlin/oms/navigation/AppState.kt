package oms.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import oms.model.Project
import oms.data.ProjectRepository
import kotlin.js.JsName

@JsName("pushOmsRoute") private external fun pushOmsRoute(route: String)
@JsName("replaceOmsRoute") private external fun replaceOmsRoute(route: String)
@JsName("clearOmsAuthentication") private external fun clearOmsAuthentication()

// 🔹 Центральний стан усього додатку
// 🔹 Зберігає:
//    - поточний екран
//    - авторизацію
//    - токен
class AppState {
    var navigationRevision by mutableStateOf(0)
        private set

    // 🔹 Поточний екран
    var currentScreen by mutableStateOf<Screen>(Screen.Login)

    // 🔹 Вибраний проєкт для detail page
    var selectedProject by mutableStateOf<Project?>(null)

    // One-shot filter passed from dashboard analytics to the project registry.
    var requestedProjectRegion by mutableStateOf<String?>(null)
    var requestedFinancialSubprojectUuid by mutableStateOf<String?>(null)
    var requestedFinancialRegion by mutableStateOf<String?>(null)
    var requestedFinancialMonth by mutableStateOf<String?>(null)
    var requestedProcurementStatus by mutableStateOf<String?>(null)
    var requestedAnalyticsTranche by mutableStateOf<Int?>(null)
    var editingInspectionUuid by mutableStateOf<String?>(null)
    var viewingInspection by mutableStateOf(false)

    // 🔹 Чи авторизований користувач
    var isAuthenticated by mutableStateOf(false)

    // UI marker only; auth.js owns the tab-scoped bearer and cookie compatibility.
    var token: String? by mutableStateOf(null)
    var username by mutableStateOf("")
    var roleCode by mutableStateOf("")

    // ---------------- NAVIGATION ----------------

    // 🔹 Перехід між екранами
    fun navigate(screen: Screen, analyticsTranche: Int? = null) {
        requestedAnalyticsTranche = analyticsTranche
        if (currentScreen != screen) pushOmsRoute(screen.route())
        currentScreen = screen
        navigationRevision++
    }

    fun restoreRoute(route: String) {
        requestedAnalyticsTranche = null
        val screen = when (route.substringBefore('/')) {
            "dashboard" -> Screen.Dashboard
            "projects" -> Screen.Projects
            "project-new" -> Screen.CreateProject
            "project-edit" -> Screen.EditProject
            "project" -> Screen.ProjectDetail
            "inspection-new" -> Screen.CreateInspection
            "map" -> Screen.Map
            "inspections" -> Screen.Inspections
            "financial" -> Screen.Financial
            "procurement" -> Screen.Procurement
            "documents" -> Screen.Documents
            "admin" -> Screen.Admin
            else -> Screen.Dashboard
        }
        if (roleCode == "GUEST" && !screen.isGuestAccessible()) {
            currentScreen = Screen.Dashboard
            replaceOmsRoute(Screen.Dashboard.route())
        } else if ((screen == Screen.ProjectDetail || screen == Screen.EditProject) && selectedProject == null) currentScreen = Screen.Projects
        else currentScreen = screen
        navigationRevision++
    }

    // 🔹 Відкрити detail-екран конкретного проєкту
    fun openProjectDetail(project: Project) {
        selectedProject = project
        navigate(Screen.ProjectDetail)
    }

    // 🔹 Відкрити створення інспекції
    fun openCreateInspection() {
        editingInspectionUuid = null
        viewingInspection = false
        navigate(Screen.CreateInspection)
    }

    fun openEditInspection(reportUuid: String) {
        editingInspectionUuid = reportUuid
        viewingInspection = false
        navigate(Screen.CreateInspection)
    }

    /** PDFs open in the browser; only workbooks use the read-only SIR page. */
    fun openInspectionPreview(reportUuid: String) {
        oms.data.openOmsInspectionPreview(reportUuid) {
            editingInspectionUuid = reportUuid
            viewingInspection = true
            navigate(Screen.CreateInspection)
        }
    }

    fun openCreateProject() {
        navigate(Screen.CreateProject)
    }

    fun openProjectsByRegion(region: String, tranche: Int? = null) {
        // This action originates from the approved-funding map.  Do not let
        // one-shot filters from a previous Financial Monitoring visit leak
        // into the next route transition.
        requestedFinancialSubprojectUuid = null
        requestedFinancialRegion = null
        requestedFinancialMonth = null
        requestedProjectRegion = region
        navigate(Screen.Projects, tranche)
    }

    /** Opens the full subproject registry without carrying a prior region filter. */
    fun openSubprojects(tranche: Int? = null) {
        requestedProjectRegion = null
        navigate(Screen.Projects, tranche)
    }

    /** Opens the map while preserving its independently managed filters. */
    fun openMap(tranche: Int? = null) = navigate(Screen.Map, tranche)

    fun openFinancialBySubproject(subprojectUuid: String, tranche: Int? = null) {
        requestedFinancialSubprojectUuid = subprojectUuid
        navigate(Screen.Financial, tranche)
    }

    /** Opens the financial register with records for the selected dashboard region. */
    fun openFinancialByRegion(region: String) {
        requestedFinancialRegion = region
        navigate(Screen.Financial)
    }

    fun openFinancialByMonth(month: String, tranche: Int? = null) {
        requestedFinancialMonth = month
        navigate(Screen.Financial, tranche)
    }

    /** Opens the financial register without dashboard one-shot filters. */
    fun openFinancial(tranche: Int? = null) {
        requestedFinancialSubprojectUuid = null
        requestedFinancialRegion = null
        requestedFinancialMonth = null
        navigate(Screen.Financial, tranche)
    }

    fun openProcurementsByStatus(status: String, tranche: Int? = null) {
        requestedProcurementStatus = status
        navigate(Screen.Procurement, tranche)
    }

    fun openEditProject(project: Project) {
        selectedProject = project
        navigate(Screen.EditProject)
    }

    // 🔹 Успішний логін
    fun onLoginSuccess(username: String, roleCode: String) {
        resetSessionFilters()
        this.token = "session"
        this.username = username
        this.roleCode = roleCode
        isAuthenticated = true

        // 🔹 Після логіну завжди відкриваємо Dashboard
        currentScreen = Screen.Dashboard
        replaceOmsRoute(Screen.Dashboard.route())
    }

    /** Restores a verified HttpOnly session without redirecting away from the current route. */
    fun restoreAuthenticatedSession(username: String, roleCode: String, route: String) {
        resetSessionFilters()
        token = "session"
        this.username = username
        this.roleCode = roleCode
        isAuthenticated = true
        restoreRoute(route)
    }

    fun onGuestAccess() {
        resetSessionFilters()
        token = "guest-session"
        username = "Guest"
        roleCode = "GUEST"
        isAuthenticated = true
        currentScreen = Screen.Dashboard
        replaceOmsRoute(Screen.Dashboard.route())
    }

    // 🔹 Logout
    fun logout() {
        resetSessionFilters()
        clearOmsAuthentication()
        ProjectRepository.clear()
        token = null
        username = ""
        roleCode = ""
        isAuthenticated = false
        selectedProject = null
        currentScreen = Screen.Login
        replaceOmsRoute("login")
    }

    private fun resetSessionFilters() {
        oms.components.TableSettingsSession.reset()
        requestedProjectRegion = null
        requestedFinancialSubprojectUuid = null
        requestedFinancialRegion = null
        requestedFinancialMonth = null
        requestedProcurementStatus = null
        requestedAnalyticsTranche = null
    }
}

private fun Screen.route(): String = when (this) {
    Screen.Login -> "login"
    Screen.Dashboard -> "dashboard"
    Screen.Projects -> "projects"
    Screen.CreateProject -> "project-new"
    Screen.EditProject -> "project-edit"
    Screen.ProjectDetail -> "project"
    Screen.CreateInspection -> "inspection-new"
    Screen.Map -> "map"
    Screen.Inspections -> "inspections"
    Screen.Financial -> "financial"
    Screen.Procurement -> "procurement"
    Screen.Documents -> "documents"
    Screen.Admin -> "admin"
}
