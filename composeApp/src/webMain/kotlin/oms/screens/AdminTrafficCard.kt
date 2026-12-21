package oms.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import oms.components.*
import oms.data.*
import oms.localization.LocalizationManager
import kotlinx.coroutines.CancellationException

@Composable
internal fun AdminTrafficCard() {
    var snapshot by remember { mutableStateOf<ApiTrafficStats?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) }
    val language = LocalizationManager.currentLanguage
    val uriHandler = LocalUriHandler.current
    LaunchedEffect(attempt, language) {
        failed = false
        try { snapshot = OmsApiClient.trafficStats(if (language == oms.localization.Language.EN) "en" else "uk") }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { failed = true }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(LocalizationManager.t("admin_traffic_title"), style = MaterialTheme.typography.titleMedium)
            WorkspaceTextButton(onClick = { attempt++ }) { Text(LocalizationManager.t("admin_traffic_refresh")) }
            Text(LocalizationManager.t("admin_traffic_hint"), style = MaterialTheme.typography.bodySmall)
            if (failed) ContentState(LocalizationManager.t("activity_load_failed"), error = true, onRetry = { attempt++ })
            else if (snapshot == null) CircularProgressIndicator()
            snapshot?.let { data ->
                Text(LocalizationManager.t(if (data.geoipAvailable) "admin_geoip_ready" else "admin_geoip_unavailable") +
                    data.geoipBuildDate?.let { " · $it" }.orEmpty(), style = MaterialTheme.typography.bodySmall)
                WorkspaceTextButton(onClick = { uriHandler.openUri("https://db-ip.com") }) { Text("IP Geolocation by DB-IP") }
                Text(LocalizationManager.t(if (data.vpnAvailable) "admin_vpn_ready" else "admin_vpn_unavailable") +
                    data.vpnBuildDate?.let { " · $it" }.orEmpty(), style = MaterialTheme.typography.bodySmall)
                WorkspaceTextButton(onClick = { uriHandler.openUri("https://github.com/X4BNet/lists_vpn") }) { Text("VPN ranges: X4BNet") }
                Text("${LocalizationManager.t("admin_workspace_visits")}: ${data.visits} · ${LocalizationManager.t("admin_successful_logins")}: ${data.logins} (${data.days})")
                data.events.take(100).forEach { event ->
                    Text(listOf(event.createdAt.toOmsDateTime(), event.user ?: "—",
                        LocalizationManager.t(if (event.action == "login_success") "admin_successful_logins" else "admin_workspace_visits"),
                        event.ip ?: "—", event.country ?: "—", LocalizationManager.t(when (event.vpn) {
                            true -> "admin_vpn_indication"
                            false -> "admin_vpn_no_match"
                            null -> "admin_vpn_unknown"
                        })).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
