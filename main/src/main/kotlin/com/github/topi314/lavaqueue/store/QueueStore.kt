package com.github.topi314.lavaqueue.store

import com.github.topi314.lavaqueue.protocol.Queue
import kotlinx.serialization.json.*

data class StoredTrack(
    val encoded: String,
    val userData: JsonObject?,
)

data class StoredQueue(
    val mode: Queue.Mode,
    val tracks: List<StoredTrack>,
    val history: List<StoredTrack>,
    val userData: JsonObject,
)

/**
 * Persists queues by bot user id + guild id, which (unlike the session id) stays the same
 * across Lavalink restarts and nodes.
 *
 * [sessionId] records which session owns a queue: [delete] only removes it if that
 * session still owns it, so an old node destroying its player can't wipe a queue another node took over.
 */
interface QueueStore : AutoCloseable {
    /** Loads the stored queue and makes [sessionId] its owner, in one step. */
    fun claim(userId: Long, guildId: Long, sessionId: String): StoredQueue?
    fun save(userId: Long, guildId: Long, sessionId: String, queue: StoredQueue)
    fun delete(userId: Long, guildId: Long, sessionId: String)

    /** Deletes queues older than the ttl, for stores that can't expire entries on their own. Returns how many. */
    fun deleteExpired(): Int = 0
}

internal fun encodeTracks(tracks: List<StoredTrack>) = buildJsonArray {
    tracks.forEach { track ->
        addJsonObject {
            put("encoded", track.encoded)
            track.userData?.let { put("userData", it) }
        }
    }
}.toString()

internal fun decodeTracks(json: String) = Json.parseToJsonElement(json).jsonArray.map {
    val obj = it.jsonObject
    StoredTrack(
        encoded = obj.getValue("encoded").jsonPrimitive.content,
        userData = obj["userData"]?.jsonObject,
    )
}

internal fun decodeUserData(json: String) = Json.parseToJsonElement(json).jsonObject
