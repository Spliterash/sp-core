package ru.spliterash.core.data.concurrency

import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.persistence.autoconfigure.EntityScan
import org.springframework.context.annotation.Bean
import ru.spliterash.core.data.concurrency.model.Account
import ru.spliterash.core.test.MutableClock
import java.time.Instant

@SpringBootConfiguration
@EnableAutoConfiguration
@EntityScan(basePackageClasses = [Account::class])
class ConcurrencyApp {
    @Bean
    fun clock() = MutableClock(Instant.parse("2026-01-01T00:00:00Z"))
}
