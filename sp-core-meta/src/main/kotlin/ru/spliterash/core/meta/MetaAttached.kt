package ru.spliterash.core.meta

/** Published in the transaction of the change, after the flush: by the API mutations and by [MetaService] alike. */
class MetaAttached(val meta: MetaEntity<*>)
