package dev.kokako.store

import dev.kokako.model.EventDbInfo
import dev.kokako.model.EventRecord
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager

data class EventPage(
    val events: List<EventRecord>,
    val page: Int,
    val pageSize: Int,
    val totalCount: Long,
    val pageCount: Int,
)

class EventDatabase(
    val dbPath: Path,
) {
    private val connection: Connection

    init {
        dbPath.parent?.let { Files.createDirectories(it) }
        Class.forName("org.sqlite.JDBC")
        connection = DriverManager.getConnection("jdbc:sqlite:${dbPath.toAbsolutePath()}")
        connection.createStatement().use { stmt ->
            stmt.execute(
                """
                CREATE TABLE IF NOT EXISTS events (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    event_id TEXT NOT NULL,
                    channel TEXT NOT NULL,
                    content TEXT NOT NULL,
                    summary TEXT NOT NULL DEFAULT '',
                    timestamp REAL NOT NULL
                )
                """.trimIndent(),
            )
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_events_channel ON events(channel)")
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_events_timestamp ON events(timestamp DESC)")
        }
    }

    @Synchronized
    fun insert(event: EventRecord): EventRecord {
        connection
            .prepareStatement(
                "INSERT INTO events(event_id, channel, content, summary, timestamp) VALUES (?, ?, ?, ?, ?)",
                java.sql.Statement.RETURN_GENERATED_KEYS,
            ).use { ps ->
                ps.setString(1, event.eventId)
                ps.setString(2, event.channel)
                ps.setString(3, event.content)
                ps.setString(4, event.summary)
                ps.setDouble(5, event.timestamp)
                ps.executeUpdate()
                ps.generatedKeys.use { rs ->
                    val generatedId = if (rs.next()) rs.getLong(1) else 0L
                    return event.copy(id = generatedId)
                }
            }
    }

    @Synchronized
    fun query(
        channels: List<String> = emptyList(),
        searchQuery: String = "",
        page: Int = 0,
        pageSize: Int = 50,
    ): EventPage {
        val clauses = mutableListOf<String>()
        val params = mutableListOf<Any>()

        val cleanChannels = channels.map { it.trim() }.filter { it.isNotEmpty() && it != "all" }
        if (cleanChannels.isNotEmpty()) {
            val placeholders = cleanChannels.joinToString(",") { "?" }
            clauses += "channel IN ($placeholders)"
            params.addAll(cleanChannels)
        }

        val keywords = searchQuery.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        for (kw in keywords) {
            clauses += "(content LIKE ? OR channel LIKE ? OR summary LIKE ?)"
            val pattern = "%$kw%"
            params += pattern
            params += pattern
            params += pattern
        }

        val where = if (clauses.isEmpty()) "" else "WHERE " + clauses.joinToString(" AND ")

        val totalCount =
            connection.prepareStatement("SELECT COUNT(*) FROM events $where").use { ps ->
                bindParams(ps, params)
                ps.executeQuery().use { rs -> if (rs.next()) rs.getLong(1) else 0L }
            }

        val safePageSize = pageSize.coerceIn(1, 500)
        val pageCount = if (totalCount == 0L) 1 else ((totalCount + safePageSize - 1) / safePageSize).toInt()
        val safePage = page.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
        val offset = safePage * safePageSize

        val list = mutableListOf<EventRecord>()
        connection
            .prepareStatement(
                "SELECT id, event_id, channel, content, summary, timestamp FROM events $where ORDER BY id DESC LIMIT ? OFFSET ?",
            ).use { ps ->
                bindParams(ps, params + listOf(safePageSize, offset))
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        list +=
                            EventRecord(
                                id = rs.getLong("id"),
                                eventId = rs.getString("event_id"),
                                channel = rs.getString("channel"),
                                content = rs.getString("content"),
                                summary = rs.getString("summary"),
                                timestamp = rs.getDouble("timestamp"),
                            )
                    }
                }
            }

        return EventPage(
            events = list,
            page = safePage,
            pageSize = safePageSize,
            totalCount = totalCount,
            pageCount = pageCount,
        )
    }

    @Synchronized
    fun getByEventId(eventId: String): EventRecord? {
        connection
            .prepareStatement(
                "SELECT id, event_id, channel, content, summary, timestamp FROM events WHERE event_id = ? LIMIT 1",
            ).use { ps ->
                ps.setString(1, eventId)
                ps.executeQuery().use { rs ->
                    if (!rs.next()) return null
                    return EventRecord(
                        id = rs.getLong("id"),
                        eventId = rs.getString("event_id"),
                        channel = rs.getString("channel"),
                        content = rs.getString("content"),
                        summary = rs.getString("summary"),
                        timestamp = rs.getDouble("timestamp"),
                    )
                }
            }
    }

    @Synchronized
    fun listChannels(): List<String> {
        val defaults = linkedSetOf("flow", "notice", "system", "action")
        connection.createStatement().use { stmt ->
            stmt.executeQuery("SELECT DISTINCT channel FROM events ORDER BY channel ASC").use { rs ->
                while (rs.next()) {
                    defaults += rs.getString(1)
                }
            }
        }
        return defaults.toList()
    }

    @Synchronized
    fun clearAll() {
        connection.createStatement().use { stmt ->
            stmt.execute("DELETE FROM events")
            stmt.execute("VACUUM")
        }
    }

    @Synchronized
    fun info(): EventDbInfo {
        val sizeBytes = if (Files.exists(dbPath)) Files.size(dbPath) else 0L
        val count =
            connection.createStatement().use { stmt ->
                stmt.executeQuery("SELECT COUNT(*) FROM events").use { rs ->
                    if (rs.next()) rs.getLong(1) else 0L
                }
            }
        return EventDbInfo(
            path = dbPath.toAbsolutePath().toString(),
            sizeBytes = sizeBytes,
            totalEvents = count,
            isOversized = sizeBytes > 50L * 1024L * 1024L,
        )
    }

    @Synchronized
    fun close() {
        runCatching { connection.close() }
    }

    private fun bindParams(
        ps: java.sql.PreparedStatement,
        params: List<Any>,
    ) {
        params.forEachIndexed { idx, value ->
            when (value) {
                is Int -> ps.setInt(idx + 1, value)
                is Long -> ps.setLong(idx + 1, value)
                is Double -> ps.setDouble(idx + 1, value)
                else -> ps.setString(idx + 1, value.toString())
            }
        }
    }
}
