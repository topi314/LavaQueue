package com.github.topi314.lavaqueue.store

import com.github.topi314.lavaqueue.Queue
import com.github.topi314.lavaqueue.plugin.LavaQueueConfig
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager
import com.sedmelluq.discord.lavaplayer.track.AudioTrack
import kotlinx.serialization.json.JsonObject
import lavalink.server.util.decodeTrack
import lavalink.server.util.encodeTrack
import org.slf4j.LoggerFactory
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

/**
 * Writes changed queues to the [QueueStore] in the background and restores them for new players.
 *
 * All writes (saves and deletes) run on one thread, so a delete can never be overtaken by an older save.
 */
class QueuePersistence(
    private val config: LavaQueueConfig.StorageConfig,
    private val playerManager: AudioPlayerManager,
    private val store: QueueStore,
    private val queues: () -> Collection<Queue>,
) : AutoCloseable {

    companion object {
        private val log = LoggerFactory.getLogger(QueuePersistence::class.java)
    }

    private val executor = Executors.newSingleThreadScheduledExecutor {
        Thread(it, "lavaqueue-persistence").apply { isDaemon = true }
    }

    init {
        val interval = config.flushInterval.toMillis()
        executor.scheduleWithFixedDelay(::flushAll, interval, interval, TimeUnit.MILLISECONDS)
        if (!config.ttl.isZero && !config.ttl.isNegative) {
            executor.scheduleWithFixedDelay(::cleanup, 1, 60, TimeUnit.MINUTES)
        }
    }

    /** Loads the stored queue for this bot + guild into [queue], if there is one. */
    fun restore(queue: Queue) {
        val userId = queue.context.userId
        val guildId = queue.player.guildId
        val stored = try {
            store.claim(userId, guildId, queue.context.sessionId)
        } catch (e: Exception) {
            log.error("Failed to load queue for user {} guild {}, starting with an empty queue", userId, guildId, e)
            null
        } ?: return

        queue.mode = stored.mode
        queue.userData = stored.userData
        queue.tracks.set(decode(stored.tracks))
        queue.history.set(decode(stored.history))
        queue.consumeDirty() // just loaded, nothing to write back
        log.info("Restored queue for user {} guild {} with {} tracks", userId, guildId, queue.tracks.size())
    }

    /** Writes the queue's latest state, e.g. before it's dropped from memory. */
    fun flush(queue: Queue) {
        submit { save(queue) }
    }

    private fun submit(task: () -> Unit) {
        try {
            executor.execute(task)
        } catch (_: RejectedExecutionException) {
            // already closed: the final flush in close() wrote every queue that was still in memory
        }
    }

    /** The player was destroyed on purpose: stop persisting the queue and delete it. */
    fun delete(queue: Queue) {
        queue.destroyed = true
        val userId = queue.context.userId
        val guildId = queue.player.guildId
        val sessionId = queue.context.sessionId
        submit {
            try {
                store.delete(userId, guildId, sessionId)
            } catch (e: Exception) {
                log.error("Failed to delete queue for user {} guild {}", userId, guildId, e)
            }
        }
    }

    private fun flushAll() {
        try {
            queues().forEach(::save)
        } catch (e: Exception) {
            // never let an exception cancel the scheduled task
            log.error("Failed to flush queues", e)
        }
    }

    private fun save(queue: Queue) {
        if (queue.destroyed || !queue.consumeDirty()) {
            return
        }
        val userId = queue.context.userId
        val guildId = queue.player.guildId
        try {
            store.save(
                userId, guildId, queue.context.sessionId, StoredQueue(
                    mode = queue.mode,
                    tracks = encode(queue.tracks.get()),
                    history = encode(queue.history.get()),
                    userData = queue.userData,
                )
            )
        } catch (e: Exception) {
            queue.markDirty() // retry on the next flush
            log.error("Failed to save queue for user {} guild {}", userId, guildId, e)
        }
    }

    private fun cleanup() {
        try {
            val deleted = store.deleteOlderThan(config.ttl.seconds)
            if (deleted > 0) {
                log.info("Deleted {} queues not updated in {}", deleted, config.ttl)
            }
        } catch (e: Exception) {
            log.error("Failed to delete expired queues", e)
        }
    }

    private fun encode(tracks: List<AudioTrack>) = tracks.map {
        StoredTrack(encodeTrack(playerManager, it), it.userData as? JsonObject)
    }

    private fun decode(tracks: List<StoredTrack>) = tracks.mapNotNull {
        try {
            decodeTrack(playerManager, it.encoded).apply {
                it.userData?.let { userData = it }
            }
        } catch (e: Exception) {
            log.warn("Skipping stored track that can't be decoded", e)
            null
        }
    }

    override fun close() {
        executor.shutdown()
        try {
            executor.awaitTermination(10, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        // last flush on this thread, then release the pool
        flushAll()
        store.close()
    }
}
