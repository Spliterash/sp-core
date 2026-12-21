package ru.spliterash.core.data.concurrency

import org.hibernate.Hibernate
import ru.spliterash.core.annotations.VersionConflictException
import ru.spliterash.core.data.entity.BaseEntity

/** Fails with [VersionConflictException] unless the record still has the version the client saw. */
fun <E : BaseEntity> E.expectVersion(expected: Int): E {
    if (version != expected) throw VersionConflictException(Hibernate.getClassLazy(this).simpleName, id, version)
    return this
}
