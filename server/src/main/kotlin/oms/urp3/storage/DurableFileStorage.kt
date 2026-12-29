package oms.urp3.storage

import oms.urp3.database.tables.StoredFileBlobTable
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import oms.urp3.config.Deployment
import org.jetbrains.exposed.v1.core.statements.api.ExposedBlob
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.AtomicMoveNotSupportedException
import java.time.Clock
import java.time.LocalDateTime

/**
 * Keeps the filesystem as the primary upload store and mirrors every file to
 * the application database. The mirror is required by ephemeral hosting,
 * whose local filesystem is replaced on every deployment.
 */
object DurableFileStorage {
    // The standalone database limits a single row to 6 MiB. Keep large files
    // in one transaction under non-path keys, separate from ordinary uploads.
    private const val PART_SIZE = 4 * 1024 * 1024

    private fun partPrefix(key: String) = "parts:" + java.util.HexFormat.of().formatHex(
        java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
    ) + ":"

    private fun readBlob(key: String): ByteArray? = StoredFileBlobTable.selectAll()
        .where { StoredFileBlobTable.storagePath eq key }
        .firstOrNull()?.get(StoredFileBlobTable.content)?.bytes

    private fun removeMirror(key: String) {
        val keys = mutableListOf(key)
        if (!Deployment.legacy) {
            val prefix = partPrefix(key)
            val size = readBlob(prefix)?.decodeToString()?.toInt()
            if (size != null) {
                keys.add(prefix)
                for (offset in 0 until size step PART_SIZE) keys.add(prefix + offset)
            }
        }
        StoredFileBlobTable.deleteWhere { StoredFileBlobTable.storagePath inList keys }
    }

    private fun readMirror(key: String): ByteArray? {
        readBlob(key)?.let { return it }
        if (Deployment.legacy) return null
        val prefix = partPrefix(key)
        val size = readBlob(prefix)?.decodeToString()?.toInt() ?: return null
        val bytes = ByteArray(size)
        for (offset in 0 until size step PART_SIZE) {
            val part = readBlob(prefix + offset) ?: return null
            check(part.size == minOf(PART_SIZE, size - offset))
            part.copyInto(bytes, offset)
        }
        return bytes
    }

    fun persist(path: Path) {
        val key = path.toAbsolutePath().normalize().toString()
        val bytes = Files.readAllBytes(path)
        val now = LocalDateTime.now(Clock.systemUTC())
        fun store(name: String, data: ByteArray) {
            StoredFileBlobTable.insert {
                it[storagePath] = name
                it[content] = ExposedBlob(data)
                it[createdAt] = now
                it[updatedAt] = now
            }
        }
        transaction {
            removeMirror(key)
            if (!Deployment.legacy && bytes.size > PART_SIZE) {
                val prefix = partPrefix(key)
                store(prefix, bytes.size.toString().encodeToByteArray())
                for (offset in bytes.indices step PART_SIZE) {
                    store(prefix + offset, bytes.copyOfRange(offset, minOf(offset + PART_SIZE, bytes.size)))
                }
            } else store(key, bytes)
        }
    }

    /** Returns the local file, restoring it from the durable mirror when needed. */
    fun resolve(storagePath: String): Path? {
        val path = Path.of(storagePath).toAbsolutePath().normalize()
        if (Files.isRegularFile(path)) return path
        val bytes = transaction { readMirror(path.toString()) } ?: return null
        Files.createDirectories(path.parent)
        // Readers must not see a partly restored XLSX/image. Write to a
        // sibling temporary file and publish the completed copy in one move.
        val temporary = Files.createTempFile(path.parent, "restore-", ".tmp")
        try {
            Files.write(temporary, bytes)
            try {
                Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(temporary)
        }
        return path.takeIf { Files.isRegularFile(it) }
    }

    fun delete(storagePath: String) {
        val path = Path.of(storagePath).toAbsolutePath().normalize()
        Files.deleteIfExists(path)
        transaction {
            removeMirror(path.toString())
        }
    }
}
