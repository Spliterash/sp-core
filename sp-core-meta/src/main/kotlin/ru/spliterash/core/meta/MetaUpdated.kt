package ru.spliterash.core.meta

/** [changed] are the names of the properties the update changed. */
class MetaUpdated(val meta: MetaEntity<*>, val changed: List<String> = emptyList())
