package com.github.topi314.lavaqueue.plugin

import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.stereotype.Component
import java.time.Duration

@Component
@ConfigurationProperties(prefix = "plugins.lavaqueue")
class LavaQueueConfig {
    /** Max number of tracks kept in a queue's history. 0 or less means unlimited. */
    var historyLimit: Int = 100
    var storage: StorageConfig = StorageConfig()

    enum class StorageType {
        NONE,
        POSTGRES,
        REDIS,
    }

    class StorageConfig {
        /** Where to persist queues so they survive a node restart or failover. */
        var type: StorageType = StorageType.NONE

        /** How often changed queues are written to storage. */
        var flushInterval: Duration = Duration.ofSeconds(1)

        /** Stored queues not updated for this long are deleted. Zero disables expiry. */
        var ttl: Duration = Duration.ofDays(7)

        var postgres: PostgresConfig = PostgresConfig()
        var redis: RedisConfig = RedisConfig()
    }

    class PostgresConfig {
        /** JDBC url, e.g. jdbc:postgresql://localhost:5432/lavaqueue */
        var url: String = ""
        var username: String? = null
        var password: String? = null
        var maxPoolSize: Int = 4
    }

    class RedisConfig {
        /** Redis uri, e.g. redis://localhost:6379/0 or rediss://user:password@host:6380/0 */
        var uri: String = "redis://localhost:6379"
        var keyPrefix: String = "lavaqueue"
    }
}
