package ru.spliterash.core.security.policy

import tools.jackson.databind.JsonNode

/** The type a condition operand has; it decides how a literal is read and which operators apply. */
enum class ValueType { STRING, INT, LONG, DOUBLE, BOOLEAN, ID, INSTANT, DURATION, ENUM, NULL }

/** The variables a condition may use. */
enum class Variable(val sourceName: String) {
    CURRENT_ACCOUNT_ID("currentAccountId"),
    NOW("now"),
    ;

    companion object {
        fun of(name: String): Variable = entries.firstOrNull { it.sourceName == name } ?: error("unknown variable $name")
    }
}

enum class CmpOp(val symbol: String) {
    EQ("=="), NE("!="), LT("<"), LE("<="), GT(">"), GE(">=");

    companion object {
        fun of(symbol: String): CmpOp = entries.first { it.symbol == symbol }
    }
}

/** An operand of a condition. */
sealed interface Operand

/**
 * A path from the entity of the grant. [owners] holds, for every segment, the GraphQL type that has the field, so the
 * evaluator needs neither reflection nor a type search; the last segment may be `id`, also of a reference (the foreign key).
 */
data class PathOperand(val segments: List<String>, val owners: List<String>, val type: ValueType) : Operand {
    init {
        require(segments.isNotEmpty() && segments.size == owners.size) { "a path needs one owner per segment" }
    }

    override fun toString(): String = segments.joinToString(".")
}

/** A literal; [value] is a String, Long, Double, Boolean or null (enum constants and ids stay strings). */
data class LiteralOperand(val type: ValueType, val value: Any?) : Operand

data class VarOperand(val variable: Variable) : Operand

/** The typed condition tree the build produces from the YAML expression. */
sealed interface Node

data class And(val items: List<Node>) : Node
data class Or(val items: List<Node>) : Node
data class Not(val item: Node) : Node
data class Cmp(val op: CmpOp, val left: Operand, val right: Operand) : Node
data class In(val path: PathOperand, val values: List<LiteralOperand>) : Node
data class IsNull(val path: PathOperand, val negated: Boolean) : Node

/** Reads the AST the build wrote into the manifest. */
object AstJson {
    private fun JsonNode.items(): List<JsonNode> = iterator().asSequence().toList()

    fun node(j: JsonNode): Node = when (val t = j.get("t").asString()) {
        "and" -> And(j.get("items").items().map(::node))
        "or" -> Or(j.get("items").items().map(::node))
        "not" -> Not(node(j.get("item")))
        "cmp" -> Cmp(CmpOp.of(j.get("op").asString()), operand(j.get("left")), operand(j.get("right")))
        "in" -> In(operand(j.get("path")) as PathOperand, j.get("values").items().map { operand(it) as LiteralOperand })
        "isNull" -> IsNull(operand(j.get("path")) as PathOperand, j.get("negated").asBoolean())
        else -> error("unknown condition node $t")
    }

    fun operand(j: JsonNode): Operand = when (val k = j.get("k").asString()) {
        "path" -> PathOperand(j.get("segments").items().map { it.asString() }, j.get("owners").items().map { it.asString() }, ValueType.valueOf(j.get("type").asString()))
        "lit" -> {
            val type = ValueType.valueOf(j.get("type").asString())
            val v = j.get("value")
            LiteralOperand(
                type,
                when {
                    v == null || v.isNull -> null
                    v.isBoolean -> v.asBoolean()
                    v.isIntegralNumber -> v.asLong()
                    v.isNumber -> v.asDouble()
                    else -> v.asString()
                },
            )
        }
        "var" -> VarOperand(Variable.of(j.get("name").asString()))
        else -> error("unknown operand $k")
    }
}

/** Every path a condition reads. */
fun Node.paths(): List<PathOperand> = when (this) {
    is And -> items.flatMap { it.paths() }
    is Or -> items.flatMap { it.paths() }
    is Not -> item.paths()
    is Cmp -> listOf(left, right).filterIsInstance<PathOperand>()
    is In -> listOf(path)
    is IsNull -> listOf(path)
}
