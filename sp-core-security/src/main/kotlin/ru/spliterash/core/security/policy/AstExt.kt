package ru.spliterash.core.security.policy

/** Every path a condition reads. */
fun Node.paths(): List<PathOperand> = when (this) {
    is And -> items.flatMap { it.paths() }
    is Or -> items.flatMap { it.paths() }
    is Not -> item.paths()
    is Cmp -> listOf(left, right).filterIsInstance<PathOperand>()
    is In -> listOf(path)
    is IsNull -> listOf(path)
    is CustomPredicate -> emptyList()
}

/** Every custom security predicate a condition references. */
fun Node.predicates(): List<CustomPredicate> = when (this) {
    is And -> items.flatMap { it.predicates() }
    is Or -> items.flatMap { it.predicates() }
    is Not -> item.predicates()
    is Cmp, is In, is IsNull -> emptyList()
    is CustomPredicate -> listOf(this)
}
