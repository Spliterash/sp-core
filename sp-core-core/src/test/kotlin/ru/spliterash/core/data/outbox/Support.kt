package ru.spliterash.core.data.outbox

import jakarta.persistence.Entity
import jakarta.persistence.EntityManager
import jakarta.persistence.PersistenceContext
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.persistence.autoconfigure.EntityScan
import org.springframework.context.annotation.Bean
import org.springframework.test.context.TestPropertySource
import ru.spliterash.core.data.DataTest
import ru.spliterash.core.data.entity.BaseEntity
import ru.spliterash.core.test.MutableClock
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

@Entity
class Parcel : BaseEntity() {
    lateinit var label: String
}

data class Ping(val parcelId: UUID? = null, val note: String = "")

/** Records what it saw; fails as many times as it is told to. */
class RecordingTask : OutboxTask<Ping> {
    @PersistenceContext lateinit var entityManager: EntityManager

    override val name = "record"
    override val dataType = Ping::class.java

    val seen = CopyOnWriteArrayList<String>()
    val failuresLeft = AtomicInteger()
    var done = CountDownLatch(1)

    override fun execute(data: Ping) {
        if (failuresLeft.getAndUpdate { if (it > 0) it - 1 else 0 } > 0) error("planned failure of ${data.note}")
        val label = data.parcelId?.let { entityManager.find(Parcel::class.java, it)?.label } ?: "-"
        seen += "${data.note}:$label"
        done.countDown()
    }

    fun reset() {
        seen.clear()
        failuresLeft.set(0)
        done = CountDownLatch(1)
    }
}

@SpringBootConfiguration
@EnableAutoConfiguration
@EntityScan(basePackageClasses = [Parcel::class])
class OutboxApp {
    @Bean
    fun clock() = MutableClock(Instant.parse("2026-01-01T00:00:00Z"))

    @Bean
    fun meters(): MeterRegistry = SimpleMeterRegistry()

    @Bean
    fun recordingTask() = RecordingTask()
}

/** The scheduler polls once an hour: everything that runs sooner was woken by a commit or by the test. */
@TestPropertySource(
    properties = [
        "spring.sql.init.mode=always",
        "spring.sql.init.schema-locations=classpath:META-INF/sp-core/static/after/scheduled_tasks.sql",
        "db-scheduler.polling-interval=1h",
    ],
)
abstract class OutboxTest : DataTest()
