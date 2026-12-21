package ru.spliterash.core.templates

/** A reference to an entity of type [T], to be resolved when the plan is made. */
class Ref<T : Any> @PublishedApi internal constructor(@PublishedApi internal val value: NodeValue)
