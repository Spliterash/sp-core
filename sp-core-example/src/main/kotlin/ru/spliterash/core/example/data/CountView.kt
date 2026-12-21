package ru.spliterash.core.example.data

import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import ru.spliterash.core.data.concurrency.Counters
import java.util.UUID

/** A hot counter: one UPDATE, no version bump, no conflicts. */
@Component
class CountView(private val counters: Counters) {
    @Transactional(propagation = Propagation.MANDATORY)
    operator fun invoke(id: UUID) = counters.increment(Product::class.java, id, Product::views, 1)
}
