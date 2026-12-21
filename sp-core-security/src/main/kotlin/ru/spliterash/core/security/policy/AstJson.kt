package ru.spliterash.core.security.policy

import tools.jackson.databind.JsonNode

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
        "pred" -> CustomPredicate(
            j.get("entity").asString(),
            j.get("name").asString(),
            j.get("path").items().map { it.asString() },
            j.get("owners").items().map { it.asString() },
        )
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
