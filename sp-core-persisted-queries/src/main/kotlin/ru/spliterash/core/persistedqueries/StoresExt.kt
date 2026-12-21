package ru.spliterash.core.persistedqueries

import java.security.MessageDigest

/** SHA-256 of a text in lower-case hex, the hash of a persisted query. */
fun sha256(text: String): String = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
