package ru.spliterash.core.example.data

import org.springframework.stereotype.Component
import ru.spliterash.core.data.outbox.OutboxTask
import java.util.concurrent.CopyOnWriteArrayList

/** The slow, unreliable part of a purchase: it runs after the commit and is repeated until it succeeds. */
@Component
class SendReceiptTask : OutboxTask<ReceiptData> {
    override val name = "send-receipt"
    override val dataType = ReceiptData::class.java

    /** Stands in for the call to a receipt provider. */
    val sent = CopyOnWriteArrayList<ReceiptData>()

    override fun execute(data: ReceiptData) {
        sent += data
    }
}
