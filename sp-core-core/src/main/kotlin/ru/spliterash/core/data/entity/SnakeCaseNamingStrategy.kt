package ru.spliterash.core.data.entity

import org.hibernate.boot.model.naming.Identifier
import org.hibernate.boot.model.naming.PhysicalNamingStrategySnakeCaseImpl

/**
 * Snake case for every identifier, including quoted ones: Hibernate's own strategy leaves quoted names untouched, and
 * sp-core quotes all identifiers (`globally_quoted_identifiers`), so `createdAt` would stay `createdAt` in the database.
 */
class SnakeCaseNamingStrategy : PhysicalNamingStrategySnakeCaseImpl() {
    override fun quotedIdentifier(identifier: Identifier): Identifier =
        Identifier.toIdentifier(unquotedIdentifier(Identifier.toIdentifier(identifier.text)).text, true)
}
