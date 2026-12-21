package oms.urp3.service

import oms.urp3.database.tables.AuditLogTable
import oms.urp3.database.tables.UserTable
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.time.Clock
import java.time.LocalDateTime

data class ActivityEntry(val action: String, val entityType: String, val entityId: Long, val userLogin: String?, val createdAt: LocalDateTime)

class AuditLogService {
    fun record(
        userId: Long?,
        action: String,
        entityType: String,
        entityId: Long,
        oldValues: String? = null,
        newValues: String? = null,
        ipAddress: String? = null
    ) = transaction {
        AuditLogTable.insert {
            it[AuditLogTable.userId] = userId
            it[AuditLogTable.action] = action
            it[AuditLogTable.entityType] = entityType
            it[AuditLogTable.entityId] = entityId
            it[AuditLogTable.oldValues] = oldValues
            it[AuditLogTable.newValues] = newValues
            it[AuditLogTable.ipAddress] = ipAddress?.take(45)
            it[AuditLogTable.createdAt] = LocalDateTime.now(Clock.systemUTC())
        }
    }

    fun recent(limit: Int = 8): List<ActivityEntry> = transaction {
        val rows = AuditLogTable.selectAll()
            .orderBy(AuditLogTable.createdAt, SortOrder.DESC)
            .limit(limit)
            .toList()
        val authorIds = rows.mapNotNull { it[AuditLogTable.userId]?.value }.distinct()
        val usernamesById = if (authorIds.isEmpty()) emptyMap() else UserTable.selectAll()
            .where { UserTable.id inList authorIds }
            .associate { it[UserTable.id].value to it[UserTable.username] }
        rows.map {
            ActivityEntry(
                it[AuditLogTable.action], it[AuditLogTable.entityType], it[AuditLogTable.entityId],
                it[AuditLogTable.userId]?.value?.let(usernamesById::get), it[AuditLogTable.createdAt]
            )
        }
    }
}
