package ru.spliterash.core.example.data

import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import ru.spliterash.core.data.concurrency.Upserts

/** An "only once" gate: true for the first caller of a slot, false for everybody else. */
@Component
class ClaimBonus(private val upserts: Upserts) {
    @Transactional(propagation = Propagation.MANDATORY)
    operator fun invoke(slot: String): Boolean = upserts.insertIfAbsent(BonusClaim().also { it.slot = slot }, "slot")
}
