package ru.spliterash.core.data.read

import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.persistence.autoconfigure.EntityScan
import org.springframework.context.annotation.Bean
import ru.spliterash.core.data.audit.AuditContextProvider
import ru.spliterash.core.data.read.model.Shelf
import ru.spliterash.core.test.MutableClock
import java.time.Instant
import java.util.UUID

/** The author of the actions in a test; set it to act as another user. */
class TestAuthor : AuditContextProvider {
    @Volatile var id: UUID? = UUID.randomUUID()

    override fun authorId() = id
}

@SpringBootConfiguration
@EnableAutoConfiguration
@EntityScan(basePackageClasses = [Shelf::class])
class ReadApp {
    @Bean
    fun clock() = MutableClock(Instant.parse("2026-01-01T00:00:00Z"))

    @Bean
    fun author() = TestAuthor()
}
