package ru.spliterash.core.example.api

import org.springframework.stereotype.Component
import ru.spliterash.core.annotations.EntityReference
import ru.spliterash.core.annotations.ExhaustiveHandler
import java.util.UUID

/** What a reward pack gives. A new subtype without a [ContentHandler] fails the build. */
@ExhaustiveHandler(ContentHandler::class)
sealed interface ProductContent

data class CoinsContent(val amount: Int) : ProductContent

/** A pack inside a pack: the id is checked on every write, and the references must not form a cycle. */
data class PackContent(@EntityReference(RewardPack::class, acyclic = true) val packId: UUID) : ProductContent

interface ContentHandler<T : ProductContent> {
    fun describe(content: T): String
}

@Component
class CoinsContentHandler : ContentHandler<CoinsContent> {
    override fun describe(content: CoinsContent) = "${content.amount} coins"
}

@Component
class PackContentHandler : ContentHandler<PackContent> {
    override fun describe(content: PackContent) = "pack ${content.packId}"
}
