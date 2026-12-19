package ru.spliterash.core.test

import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

/** A Redis container for tests that need one; start it with [start] and register [host] and [port] as `spring.data.redis.*`. */
class RedisServer(image: String = System.getProperty("spcore.redis.image") ?: DEFAULT_IMAGE) : AutoCloseable {
    private val container = GenericContainer(DockerImageName.parse(image)).withExposedPorts(PORT)

    val host: String get() = container.host
    val port: Int get() = container.getMappedPort(PORT)

    fun start() = apply { container.start() }

    fun stop() = container.stop()

    /** Number of subscribers of [channel]: tests wait for it before they publish. */
    fun subscribers(channel: String): Int =
        container.execInContainer("redis-cli", "pubsub", "numsub", channel).stdout.lines().getOrNull(1)?.trim()?.toIntOrNull() ?: 0

    override fun close() = container.stop()

    companion object {
        const val DEFAULT_IMAGE = "redis:8"
        private const val PORT = 6379
    }
}
