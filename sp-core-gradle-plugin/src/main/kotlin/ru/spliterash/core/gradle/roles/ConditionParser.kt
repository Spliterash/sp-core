package ru.spliterash.core.gradle.roles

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
                else -> when (left) {
                    is SPath -> SPredicate(left, left.at)
                    else -> throw ConditionError(t.at, "expected a comparison, 'in' or 'is null' but found '${t.text}'")
                }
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
