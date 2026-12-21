package ru.spliterash.core.example.api

import ru.spliterash.core.annotations.EntityReference
import java.util.UUID

/** A pack inside a pack: the id is checked on every write, and the references must not form a cycle. */
data class PackContent(@EntityReference(RewardPack::class, acyclic = true) val packId: UUID) : ProductContent
