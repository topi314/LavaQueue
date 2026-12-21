package com.github.topi314.lavaqueue.store

import com.github.topi314.lavaqueue.plugin.LavaQueueConfig
import com.github.topi314.lavaqueue.protocol.Queue
import redis.clients.jedis.JedisPooled
import java.net.URI
import java.time.Duration

/**
 * Stores each queue as a hash at `<prefix>:queue:<userId>:<guildId>`.
 * Expiry uses Redis' own key ttl, refreshed on every claim and save.
 * Ownership checks run as Lua scripts so they're atomic.
 */
class RedisQueueStore(
    private val config: LavaQueueConfig.RedisConfig,
    ttl: Duration,
) : QueueStore {

    companion object {
        private const val CLAIM = """
            if redis.call('EXISTS', KEYS[1]) == 0 then return nil end
            redis.call('HSET', KEYS[1], 'session', ARGV[1])
            if tonumber(ARGV[2]) > 0 then redis.call('EXPIRE', KEYS[1], ARGV[2]) end
            return redis.call('HMGET', KEYS[1], 'mode', 'tracks', 'history', 'userData')
        """

        private const val SAVE = """
            redis.call('HSET', KEYS[1], 'session', ARGV[1], 'mode', ARGV[2], 'tracks', ARGV[3], 'history', ARGV[4], 'userData', ARGV[5])
            if tonumber(ARGV[6]) > 0 then redis.call('EXPIRE', KEYS[1], ARGV[6]) else redis.call('PERSIST', KEYS[1]) end
            return 1
        """

        private const val DELETE = """
            if redis.call('HGET', KEYS[1], 'session') == ARGV[1] then return redis.call('DEL', KEYS[1]) end
            return 0
        """
    }

    private val ttlSeconds = if (ttl.isNegative) "0" else ttl.seconds.toString()
    private val redis = JedisPooled(URI(config.uri))

    init {
        // fail on startup if redis isn't reachable, like the postgres store does
        redis.ping()
    }

    private fun key(userId: Long, guildId: Long) = "${config.keyPrefix}:queue:$userId:$guildId"

    override fun claim(userId: Long, guildId: Long, sessionId: String): StoredQueue? {
        val result = redis.eval(CLAIM, listOf(key(userId, guildId)), listOf(sessionId, ttlSeconds)) ?: return null
        val (mode, tracks, history, userData) = (result as List<*>).map { it as String }
        return StoredQueue(
            mode = Queue.Mode.valueOf(mode),
            tracks = decodeTracks(tracks),
            history = decodeTracks(history),
            userData = decodeUserData(userData),
        )
    }

    override fun save(userId: Long, guildId: Long, sessionId: String, queue: StoredQueue) {
        redis.eval(
            SAVE,
            listOf(key(userId, guildId)),
            listOf(
                sessionId,
                queue.mode.name,
                encodeTracks(queue.tracks),
                encodeTracks(queue.history),
                queue.userData.toString(),
                ttlSeconds,
            )
        )
    }

    override fun delete(userId: Long, guildId: Long, sessionId: String) {
        redis.eval(DELETE, listOf(key(userId, guildId)), listOf(sessionId))
    }

    override fun close() {
        redis.close()
    }
}
