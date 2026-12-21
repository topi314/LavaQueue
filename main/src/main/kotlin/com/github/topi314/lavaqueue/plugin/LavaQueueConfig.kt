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

    class StorageConfig {
        /** Persist queues to Postgres so they survive a node restart or failover. */
        var enabled: Boolean = false

        /** JDBC url, e.g. jdbc:postgresql://localhost:5432/lavaqueue */
        var url: String = ""
        var username: String? = null
        var password: String? = null
        var maxPoolSize: Int = 4

        /** How often changed queues are written to the database. */
        var flushInterval: Duration = Duration.ofSeconds(1)

        /** Stored queues not updated for this long are deleted. Zero disables cleanup. */
        var ttl: Duration = Duration.ofDays(7)
    }
}
