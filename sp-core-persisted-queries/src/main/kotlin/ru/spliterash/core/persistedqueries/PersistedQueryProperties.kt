package ru.spliterash.core.persistedqueries

import org.springframework.boot.context.properties.ConfigurationProperties

/** `sp-core.persisted-queries.*`. */
@ConfigurationProperties("sp-core.persisted-queries")
class PersistedQueryProperties {
    /** Off by default: a request with a hash and no text then fails like any request without a document. */
    var enabled: Boolean = false

    /** Only the queries of the store run; a text of the client needs the global permission `customQuery`. */
    var strict: Boolean = false

    /** Where the texts live. */
    var storage: Storage = Storage.DB

    /** The directory of the manifests (`*.json`, an object `hash -> text`) of the `FOLDER` storage. */
    var folder: String? = null

    /** How long a hash that the database did not know is not asked for again. */
    var missTtlSeconds: Long = 30

    /** How many found texts a replica keeps in memory. */
    var cacheSize: Int = 10_000

    enum class Storage { FOLDER, DB }
}
