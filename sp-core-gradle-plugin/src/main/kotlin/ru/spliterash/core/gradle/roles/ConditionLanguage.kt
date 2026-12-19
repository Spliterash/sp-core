package ru.spliterash.core.gradle.roles

import ru.spliterash.core.gradle.analysis.EntityM
import ru.spliterash.core.gradle.analysis.FieldM

/** A syntax or type error in a condition: [offset] is the position in the expression text. */
internal class ConditionError(val offset: Int, message: String) : RuntimeException(message)

// ---- syntax

internal sealed interface Syn {
    val at: Int
}

internal data class SOr(val items: List<Syn>, override val at: Int) : Syn
internal data class SAnd(val items: List<Syn>, override val at: Int) : Syn
internal data class SNot(val item: Syn, override val at: Int) : Syn
internal data class SCmp(val op: String, val left: SOperand, val right: SOperand, override val at: Int) : Syn
internal data class SIn(val path: SPath, val values: List<SLit>, override val at: Int) : Syn
internal data class SIsNull(val path: SPath, val negated: Boolean, override val at: Int) : Syn

internal sealed interface SOperand {
    val at: Int
}

internal data class SSeg(val name: String, val at: Int)
internal data class SPath(val segments: List<SSeg>, override val at: Int) : SOperand
internal data class SLit(val kind: String, val value: Any?, override val at: Int) : SOperand
internal data class SVar(val name: String, override val at: Int) : SOperand

private enum class T { IDENT, STRING, NUMBER, VAR, OP, LPAREN, RPAREN, LBRACKET, RBRACKET, COMMA, DOT, EOF }

private class Token(val type: T, val text: String, val at: Int, val value: Any? = null)

/**
 * The parser of condition expressions (design, section 4): recursive descent, no generator. `not` binds tighter than `and`, `and`
 * tighter than `or`.
 */
internal object ConditionParser {
    private val KEYWORDS = setOf("and", "or", "not", "in", "is", "null", "true", "false")

    fun parse(text: String): Syn {
        val p = Parser(tokenize(text))
        val result = p.or()
        if (p.peek().type != T.EOF) throw ConditionError(p.peek().at, "unexpected '${p.peek().text}'")
        return result
    }

    private fun tokenize(s: String): List<Token> {
        val out = ArrayList<Token>()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c.isWhitespace() -> i++
                c == '(' -> { out += Token(T.LPAREN, "(", i); i++ }
                c == ')' -> { out += Token(T.RPAREN, ")", i); i++ }
                c == '[' -> { out += Token(T.LBRACKET, "[", i); i++ }
                c == ']' -> { out += Token(T.RBRACKET, "]", i); i++ }
                c == ',' -> { out += Token(T.COMMA, ",", i); i++ }
                c == '.' -> { out += Token(T.DOT, ".", i); i++ }
                c == '\'' -> {
                    val start = i
                    val sb = StringBuilder()
                    i++
                    while (true) {
                        if (i >= s.length) throw ConditionError(start, "unterminated string literal")
                        if (s[i] == '\'') {
                            if (i + 1 < s.length && s[i + 1] == '\'') { sb.append('\''); i += 2 } else { i++; break }
                        } else sb.append(s[i++])
                    }
                    out += Token(T.STRING, s.substring(start, i), start, sb.toString())
                }
                c == '$' -> {
                    val start = i
                    i++
                    while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_')) i++
                    out += Token(T.VAR, s.substring(start, i), start, s.substring(start + 1, i))
                }
                c.isDigit() || (c == '-' && i + 1 < s.length && s[i + 1].isDigit()) -> {
                    val start = i
                    i++
                    while (i < s.length && s[i].isDigit()) i++
                    var decimal = false
                    if (i + 1 < s.length && s[i] == '.' && s[i + 1].isDigit()) {
                        decimal = true
                        i++
                        while (i < s.length && s[i].isDigit()) i++
                    }
                    val text = s.substring(start, i)
                    out += Token(T.NUMBER, text, start, if (decimal) text.toDouble() else text.toLongOrNull() ?: throw ConditionError(start, "the number is too large"))
                }
                c.isLetter() || c == '_' -> {
                    val start = i
                    while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_')) i++
                    out += Token(T.IDENT, s.substring(start, i), start)
                }
                c == '=' || c == '!' || c == '<' || c == '>' -> {
                    val two = if (i + 1 < s.length) s.substring(i, i + 2) else ""
                    when {
                        two in setOf("==", "!=", "<=", ">=") -> { out += Token(T.OP, two, i); i += 2 }
                        c == '<' || c == '>' -> { out += Token(T.OP, c.toString(), i); i++ }
                        else -> throw ConditionError(i, if (c == '=') "use '==' to compare" else "unexpected '!': use '!=' or 'not'")
                    }
                }
                else -> throw ConditionError(i, "unexpected character '${c}'")
            }
        }
        out += Token(T.EOF, "end of the expression", s.length)
        return out
    }

    private class Parser(private val tokens: List<Token>) {
        private var pos = 0

        fun peek() = tokens[pos]
        private fun next() = tokens[pos++]
        private fun isWord(w: String) = peek().type == T.IDENT && peek().text == w

        fun or(): Syn {
            val first = and()
            if (!isWord("or")) return first
            val items = arrayListOf(first)
            while (isWord("or")) { next(); items += and() }
            return SOr(items, first.at)
        }

        private fun and(): Syn {
            val first = unary()
            if (!isWord("and")) return first
            val items = arrayListOf(first)
            while (isWord("and")) { next(); items += unary() }
            return SAnd(items, first.at)
        }

        private fun unary(): Syn {
            if (isWord("not")) {
                val t = next()
                return SNot(unary(), t.at)
            }
            if (peek().type == T.LPAREN) {
                next()
                val inner = or()
                expect(T.RPAREN, "')'")
                return inner
            }
            return comparison()
        }

        private fun comparison(): Syn {
            val left = operand()
            val t = peek()
            return when {
                t.type == T.OP -> { next(); SCmp(t.text, left, operand(), left.at) }
                isWord("in") -> {
                    next()
                    val path = left as? SPath ?: throw ConditionError(left.at, "the left side of 'in' must be a path")
                    expect(T.LBRACKET, "'['")
                    val values = arrayListOf<SLit>()
                    do {
                        val v = operand()
                        values += v as? SLit ?: throw ConditionError(v.at, "'in' takes literals")
                    } while (peek().type == T.COMMA && next().type == T.COMMA)
                    expect(T.RBRACKET, "']'")
                    SIn(path, values, left.at)
                }
                isWord("is") -> {
                    next()
                    val negated = isWord("not").also { if (it) next() }
                    if (!isWord("null")) throw ConditionError(peek().at, "expected 'null' after 'is'")
                    next()
                    SIsNull(left as? SPath ?: throw ConditionError(left.at, "'is null' needs a path"), negated, left.at)
                }
                else -> throw ConditionError(t.at, "expected a comparison, 'in' or 'is null' but found '${t.text}'")
            }
        }

        private fun operand(): SOperand {
            val t = next()
            return when (t.type) {
                T.STRING -> SLit("STRING", t.value, t.at)
                T.NUMBER -> SLit(if (t.value is Double) "DOUBLE" else "NUMBER", t.value, t.at)
                T.VAR -> SVar(t.value as String, t.at)
                T.IDENT -> when (t.text) {
                    "true", "false" -> SLit("BOOLEAN", t.text == "true", t.at)
                    "null" -> SLit("NULL", null, t.at)
                    in KEYWORDS -> throw ConditionError(t.at, "'${t.text}' is a keyword, a path was expected")
                    else -> {
                        val segments = arrayListOf(SSeg(t.text, t.at))
                        while (peek().type == T.DOT) {
                            next()
                            val s = next()
                            if (s.type != T.IDENT || s.text in KEYWORDS) throw ConditionError(s.at, "a field name was expected after '.'")
                            segments += SSeg(s.text, s.at)
                        }
                        SPath(segments, t.at)
                    }
                }
                else -> throw ConditionError(t.at, "expected a path, a literal or a variable but found '${t.text}'")
            }
        }

        private fun expect(type: T, what: String) {
            if (peek().type != type) throw ConditionError(peek().at, "expected ${what} but found '${peek().text}'")
            next()
        }
    }
}

// ---- types

/** The metamodel conditions are checked against: the entities and enums of the KSP indexes. */
internal class Metamodel(val entities: Map<String, EntityM>, val enums: Map<String, List<String>>)

private data class VT(val kind: String, val enumName: String? = null) {
    val numeric get() = kind == "INT" || kind == "LONG" || kind == "DOUBLE"
    override fun toString() = if (kind == "ENUM") "enum ${enumName}" else kind.lowercase()
}

/** The variables of the language and their types. */
internal val VARIABLES = mapOf("currentAccountId" to "ID", "now" to "INSTANT")

/**
 * Checks a parsed condition against the metamodel, starting at [root], and produces the typed tree the runtime reads
 * (as JSON-ready maps). Every problem is a [ConditionError] with the position of the offending part.
 */
internal class ConditionChecker(private val meta: Metamodel, private val root: String) {
    fun check(s: Syn): Map<String, Any?> = when (s) {
        is SOr -> mapOf("t" to "or", "items" to s.items.map(::check))
        is SAnd -> mapOf("t" to "and", "items" to s.items.map(::check))
        is SNot -> mapOf("t" to "not", "item" to check(s.item))
        is SIsNull -> mapOf("t" to "isNull", "path" to path(s.path).second, "negated" to s.negated)
        is SIn -> {
            val (type, json) = path(s.path)
            mapOf("t" to "in", "path" to json, "values" to s.values.map { literal(it, type) })
        }
        is SCmp -> compare(s)
    }

    private fun compare(s: SCmp): Map<String, Any?> {
        for (side in listOf(s.left, s.right)) if (side is SLit && side.kind == "NULL") throw ConditionError(side.at, "null cannot be compared with '${s.op}': write 'is null' or 'is not null'")
        val l = typed(s.left)
        val r = typed(s.right)
        // A literal takes the type of the other side.
        val left = if (s.left is SLit && s.right !is SLit) literal(s.left, r.first) to r.first else l.second to l.first
        val right = if (s.right is SLit && s.left !is SLit) literal(s.right, l.first) to l.first else r.second to r.first
        val lt = left.second
        val rt = right.second
        val compatible = (lt.numeric && rt.numeric) || (lt.kind == rt.kind && lt.enumName == rt.enumName)
        if (!compatible) throw ConditionError(s.right.at, "incompatible types: ${lt} and ${rt}")
        if (s.op !in setOf("==", "!=") && !(lt.numeric || lt.kind in setOf("STRING", "INSTANT", "DURATION"))) {
            throw ConditionError(s.at, "'${s.op}' does not apply to ${lt}")
        }
        return mapOf("t" to "cmp", "op" to s.op, "left" to left.first, "right" to right.first)
    }

    /** The type and JSON of an operand; a literal on its own has no type to adopt, so it gets its natural one. */
    private fun typed(o: SOperand): Pair<VT, Map<String, Any?>> = when (o) {
        is SPath -> path(o).let { it.first to it.second }
        is SVar -> {
            val type = VARIABLES[o.name] ?: throw ConditionError(o.at, "unknown variable '$${o.name}', the variables are: ${VARIABLES.keys.joinToString { "$" + it }}")
            VT(type) to mapOf("k" to "var", "name" to o.name)
        }
        is SLit -> when (o.kind) {
            "STRING" -> VT("STRING")
            "BOOLEAN" -> VT("BOOLEAN")
            "DOUBLE" -> VT("DOUBLE")
            else -> VT("LONG")
        }.let { it to mapOf("k" to "lit", "type" to it.kind, "value" to o.value) }
    }

    private fun path(p: SPath): Pair<VT, Map<String, Any?>> {
        var owner = root
        val owners = ArrayList<String>()
        var type: VT? = null
        for ((i, seg) in p.segments.withIndex()) {
            val entity = meta.entities[owner] ?: throw ConditionError(seg.at, "unknown type '${owner}'")
            val field = entity.fields.firstOrNull { it.name == seg.name }
                ?: throw ConditionError(seg.at, "'${owner}' has no field '${seg.name}' (known: ${entity.fields.joinToString { it.name }})")
            owners += owner
            val last = i == p.segments.lastIndex
            val t = field.type
            if (t.list) throw ConditionError(seg.at, "'${seg.name}' is a collection: a condition cannot go through collections or arrays")
            when (t.kind) {
                "ENTITY" -> {
                    if (last) throw ConditionError(seg.at, "'${seg.name}' is a reference: compare its id ('${seg.name}.id')")
                    owner = t.name
                }
                "OBJECT", "POLY" -> throw ConditionError(seg.at, "'${seg.name}' is stored as JSON: a condition cannot read inside it")
                else -> {
                    if (!last) throw ConditionError(p.segments[i + 1].at, "'${seg.name}' is a value of type ${t.kind.lowercase()}, it has no fields")
                    type = VT(t.kind, if (t.kind == "ENUM") t.name else null)
                }
            }
        }
        val vt = type!!
        return vt to mapOf("k" to "path", "segments" to p.segments.map { it.name }, "owners" to owners, "type" to vt.kind)
    }

    /** A literal read as a value of [expected]; the kind decides what is accepted (an enum constant, a UUID, an instant are strings). */
    private fun literal(o: SOperand, expected: VT): Map<String, Any?> {
        val l = o as? SLit ?: throw ConditionError(o.at, "a literal was expected")
        fun bad(): Nothing = throw ConditionError(l.at, "incompatible types: the literal ·${l.value}· is not a ${expected}".replace('·', '\''))
        when (l.kind) {
            "NULL" -> throw ConditionError(l.at, "null is not allowed here")
            "BOOLEAN" -> if (expected.kind != "BOOLEAN") bad()
            "DOUBLE" -> if (expected.kind != "DOUBLE") bad()
            "NUMBER" -> if (!expected.numeric) bad()
            "STRING" -> when (expected.kind) {
                "STRING" -> Unit
                "ENUM" -> {
                    val values = meta.enums[expected.enumName].orEmpty()
                    if (l.value !in values) throw ConditionError(l.at, "'${l.value}' is not a value of ${expected.enumName}, the values are: ${values.joinToString()}")
                }
                "ID" -> runCatching { java.util.UUID.fromString(l.value as String) }.getOrElse { throw ConditionError(l.at, "'${l.value}' is not a UUID") }
                "INSTANT" -> runCatching { java.time.Instant.parse(l.value as String) }.getOrElse { throw ConditionError(l.at, "'${l.value}' is not an ISO-8601 instant") }
                "DURATION" -> runCatching { java.time.Duration.parse(l.value as String) }.getOrElse { throw ConditionError(l.at, "'${l.value}' is not an ISO-8601 duration") }
                else -> bad()
            }
        }
        return mapOf("k" to "lit", "type" to expected.kind, "value" to l.value)
    }
}
