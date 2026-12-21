package ru.spliterash.core.security.policy

/** A custom named [SecurityPredicate] referenced in role files, optionally reached through to-one [path]. */
data class CustomPredicate(
    val entity: String,
    val name: String,
    val path: List<String>,
    val owners: List<String>,
) : Node
