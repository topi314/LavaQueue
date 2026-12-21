package com.github.topi314.lavaqueue.plugin

import com.github.topi314.lavaqueue.Queue
import com.github.topi314.lavaqueue.store.PostgresQueueStore
import com.github.topi314.lavaqueue.store.QueuePersistence
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager
import dev.arbjerg.lavalink.api.IPlayer
import dev.arbjerg.lavalink.api.ISocketContext
import dev.arbjerg.lavalink.api.PluginEventHandler
import org.springframework.beans.factory.DisposableBean
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import java.util.concurrent.ConcurrentHashMap

@Service
class LavaQueuePlugin(
    private val config: LavaQueueConfig,
    playerManager: AudioPlayerManager,
) : PluginEventHandler(), DisposableBean {

    private val queues = ConcurrentHashMap<String, ConcurrentHashMap<Long, Queue>>()

    private val persistence = if (config.storage.enabled) {
        QueuePersistence(config.storage, playerManager, PostgresQueueStore(config.storage)) {
            queues.values.flatMap { it.values }
        }
    } else {
        null
    }

    override fun onWebSocketOpen(context: ISocketContext, resumed: Boolean) {
        if (resumed) {
            return
        }
        queues[context.sessionId] = ConcurrentHashMap()
    }

    override fun onSocketContextDestroyed(context: ISocketContext) {
        // the session is gone but its players weren't destroyed on purpose: keep the stored queues around
        queues.remove(context.sessionId)?.values?.forEach { persistence?.flush(it) }
    }

    override fun onNewPlayer(context: ISocketContext, player: IPlayer) {
        val sessionQueues = queues[context.sessionId] ?: return
        if (sessionQueues[player.guildId] != null) {
            return
        }
        val queue = Queue(context, player, config.historyLimit)
        persistence?.restore(queue)
        sessionQueues[player.guildId] = queue
    }

    override fun onDestroyPlayer(context: ISocketContext, player: IPlayer) {
        val queue = queues[context.sessionId]?.remove(player.guildId) ?: return
        // Lavalink also destroys every player when a session shuts down (closed, resume timeout, server stop).
        // Only an open session means the client destroyed the player on purpose, so only then drop the stored queue.
        if (context.state == ISocketContext.State.OPEN) {
            persistence?.delete(queue)
        } else {
            persistence?.flush(queue)
        }
    }

    override fun destroy() {
        persistence?.close()
    }

    fun getQueue(context: ISocketContext, guildId: Long): Queue {
        val queue = queues[context.sessionId] ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Session ${context.sessionId} not found")

        // this is a bit funny, since this calls onNewPlayer which creates the queue if it doesn't exist
        context.getPlayer(guildId);

        return queue[guildId] ?: throw ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to create queue for guild $guildId in session ${context.sessionId}")
    }

}
