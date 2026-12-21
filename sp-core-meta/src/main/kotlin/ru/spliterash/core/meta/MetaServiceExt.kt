package ru.spliterash.core.meta

import ru.spliterash.core.data.entity.BaseEntity

inline fun <reified M : MetaEntity<*>> MetaService.find(holder: BaseEntity): M? = find(M::class.java, holder)
