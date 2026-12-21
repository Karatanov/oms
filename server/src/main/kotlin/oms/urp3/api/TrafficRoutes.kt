package oms.urp3.api

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import oms.urp3.config.AppContainer
import oms.urp3.database.tables.AuditLogTable
import oms.urp3.database.tables.UserTable
import oms.urp3.service.GeoIpCountries
import oms.urp3.service.TrafficClientAddresses
import oms.urp3.service.VpnNetworks
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.time.LocalDateTime
import java.time.Clock

@Serializable
data class TrafficEventResponse(val user: String?, val action: String, val ip: String?, val createdAt: String,
    val country: String? = null, val vpn: Boolean? = null)
@Serializable
data class TrafficStatsResponse(val visits: Long, val logins: Long, val events: List<TrafficEventResponse>, val days: Int = 30,
    val geoipAvailable: Boolean = false, val geoipBuildDate: String? = null,
    val vpnAvailable: Boolean = false, val vpnBuildDate: String? = null)

/** Store connection metadata locally; never trust a caller-supplied forwarding/country header. */
internal suspend fun ApplicationCall.recordTraffic(userId: Long, action: String) {
    val ip = TrafficClientAddresses.resolve(request.local.remoteHost, request.headers.getAll("X-Forwarded-For")?.joinToString(","))
    withContext(Dispatchers.IO) {
        runCatching { AppContainer.auditLogService.record(userId.takeIf { it > 0 }, action, "website", 0L, ipAddress = ip) }
            .onFailure { application.log.warn("Could not persist website traffic metadata", it) }
    }
}

fun Route.trafficRoutes() {
    post("/api/v1/visits") {
        val session = call.requireRole("ADMIN", "PROJECT_MANAGER", "INSPECTOR", "VIEWER", "GUEST") ?: return@post
        call.recordTraffic(session.userId, "workspace_visit")
        call.respond(HttpStatusCode.NoContent)
    }
    get("/api/v1/admin/traffic") {
        call.requireRole("ADMIN") ?: return@get
        val english = call.request.queryParameters["lang"] == "en"
        val stats = withContext(Dispatchers.IO) { transaction {
            val geoip = GeoIpCountries.current()
            val vpn = VpnNetworks.current
            val since = LocalDateTime.now(Clock.systemUTC()).minusDays(30)
            fun entries(action: String) = AuditLogTable.selectAll().where {
                (AuditLogTable.action eq action) and (AuditLogTable.createdAt greaterEq since)
            }.count()
            val rows = AuditLogTable.selectAll().where {
                (AuditLogTable.action inList listOf("login_success", "workspace_visit")) and (AuditLogTable.createdAt greaterEq since)
            }.orderBy(AuditLogTable.createdAt, SortOrder.DESC).limit(100).toList()
            val ids = rows.mapNotNull { it[AuditLogTable.userId]?.value }.distinct()
            val users = if (ids.isEmpty()) emptyMap() else UserTable.selectAll().where { UserTable.id inList ids }
                .associate { it[UserTable.id].value to it[UserTable.username] }
            TrafficStatsResponse(entries("workspace_visit"), entries("login_success"), rows.map {
                TrafficEventResponse(it[AuditLogTable.userId]?.value?.let(users::get), it[AuditLogTable.action],
                    it[AuditLogTable.ipAddress], it[AuditLogTable.createdAt].toString(),
                    country = geoip.countryName(it[AuditLogTable.ipAddress], english),
                    vpn = vpn.indication(it[AuditLogTable.ipAddress]))
            }, geoipAvailable = geoip.available, geoipBuildDate = geoip.buildDate,
                vpnAvailable = vpn.available, vpnBuildDate = vpn.buildDate)
        } }
        call.response.header("Cache-Control", "no-store")
        call.respond(stats)
    }
}
