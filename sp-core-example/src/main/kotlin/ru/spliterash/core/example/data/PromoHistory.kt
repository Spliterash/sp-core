package ru.spliterash.core.example.data

import org.springframework.stereotype.Component
import ru.spliterash.core.data.audit.HistoryEntry
import ru.spliterash.core.data.audit.HistoryReader
import java.util.UUID

@Component
class PromoHistory(private val history: HistoryReader) {
    /** The revisions of a promo, newest first. */
    fun of(id: UUID): List<HistoryEntry<Promo>> = history.history(Promo::class.java, id)
}
