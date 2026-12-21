package com.github.topi314.lavaqueue.store

import com.github.topi314.lavaqueue.plugin.LavaQueueConfig
import com.github.topi314.lavaqueue.protocol.Queue
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.serialization.json.*
import org.postgresql.ds.PGSimpleDataSource

class PostgresQueueStore(config: LavaQueueConfig.StorageConfig) : QueueStore {

    private val dataSource = HikariDataSource(HikariConfig().apply {
        poolName = "lavaqueue"
        maximumPoolSize = config.maxPoolSize
        // pass the driver's DataSource directly, DriverManager can't see drivers inside plugin classloaders
        dataSource = PGSimpleDataSource().apply {
            setURL(config.url)
            config.username?.let { user = it }
            config.password?.let { password = it }
        }
    })

    init {
        dataSource.connection.use { conn ->
            conn.createStatement().use {
                it.execute(
                    """
                    CREATE TABLE IF NOT EXISTS lavaqueue_queues (
                        user_id    BIGINT      NOT NULL,
                        guild_id   BIGINT      NOT NULL,
                        session_id TEXT        NOT NULL,
                        mode       TEXT        NOT NULL,
                        tracks     JSONB       NOT NULL,
                        history    JSONB       NOT NULL,
                        user_data  JSONB       NOT NULL,
                        updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                        PRIMARY KEY (user_id, guild_id)
                    )
                    """.trimIndent()
                )
                it.execute("CREATE INDEX IF NOT EXISTS lavaqueue_queues_updated_at_idx ON lavaqueue_queues (updated_at)")
            }
        }
    }

    override fun claim(userId: Long, guildId: Long, sessionId: String): StoredQueue? {
        dataSource.connection.use { conn ->
            conn.prepareStatement(
                """
                UPDATE lavaqueue_queues SET session_id = ?, updated_at = now()
                WHERE user_id = ? AND guild_id = ?
                RETURNING mode, tracks, history, user_data
                """.trimIndent()
            ).use { stmt ->
                stmt.setString(1, sessionId)
                stmt.setLong(2, userId)
                stmt.setLong(3, guildId)
                stmt.executeQuery().use { rs ->
                    if (!rs.next()) {
                        return null
                    }
                    return StoredQueue(
                        mode = Queue.Mode.valueOf(rs.getString("mode")),
                        tracks = decodeTracks(rs.getString("tracks")),
                        history = decodeTracks(rs.getString("history")),
                        userData = Json.parseToJsonElement(rs.getString("user_data")).jsonObject,
                    )
                }
            }
        }
    }

    override fun save(userId: Long, guildId: Long, sessionId: String, queue: StoredQueue) {
        dataSource.connection.use { conn ->
            conn.prepareStatement(
                """
                INSERT INTO lavaqueue_queues (user_id, guild_id, session_id, mode, tracks, history, user_data, updated_at)
                VALUES (?, ?, ?, ?, ?::jsonb, ?::jsonb, ?::jsonb, now())
                ON CONFLICT (user_id, guild_id) DO UPDATE SET
                    session_id = EXCLUDED.session_id,
                    mode       = EXCLUDED.mode,
                    tracks     = EXCLUDED.tracks,
                    history    = EXCLUDED.history,
                    user_data  = EXCLUDED.user_data,
                    updated_at = now()
                """.trimIndent()
            ).use { stmt ->
                stmt.setLong(1, userId)
                stmt.setLong(2, guildId)
                stmt.setString(3, sessionId)
                stmt.setString(4, queue.mode.name)
                stmt.setString(5, encodeTracks(queue.tracks))
                stmt.setString(6, encodeTracks(queue.history))
                stmt.setString(7, queue.userData.toString())
                stmt.executeUpdate()
            }
        }
    }

    override fun delete(userId: Long, guildId: Long, sessionId: String) {
        dataSource.connection.use { conn ->
            conn.prepareStatement("DELETE FROM lavaqueue_queues WHERE user_id = ? AND guild_id = ? AND session_id = ?").use { stmt ->
                stmt.setLong(1, userId)
                stmt.setLong(2, guildId)
                stmt.setString(3, sessionId)
                stmt.executeUpdate()
            }
        }
    }

    override fun deleteOlderThan(seconds: Long): Int {
        dataSource.connection.use { conn ->
            conn.prepareStatement("DELETE FROM lavaqueue_queues WHERE updated_at < now() - (? * interval '1 second')").use { stmt ->
                stmt.setLong(1, seconds)
                return stmt.executeUpdate()
            }
        }
    }

    override fun close() {
        dataSource.close()
    }

    private fun encodeTracks(tracks: List<StoredTrack>) = buildJsonArray {
        tracks.forEach { track ->
            addJsonObject {
                put("encoded", track.encoded)
                track.userData?.let { put("userData", it) }
            }
        }
    }.toString()

    private fun decodeTracks(json: String) = Json.parseToJsonElement(json).jsonArray.map {
        val obj = it.jsonObject
        StoredTrack(
            encoded = obj.getValue("encoded").jsonPrimitive.content,
            userData = obj["userData"]?.jsonObject,
        )
    }
}
