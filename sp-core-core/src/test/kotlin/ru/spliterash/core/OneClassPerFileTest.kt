package ru.spliterash.core

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** Every main `.kt` file of sp-core holds one top-level class/interface/object named as the file; `*Ext.kt` files hold only functions and properties. */
class OneClassPerFileTest {
    private val declaration = Regex("^\\s*(?:(?:public|internal|private|protected|sealed|abstract|open|data|enum|annotation|value|inline|fun|expect|actual)\\s+)*(?:class|interface|object)\\s+(\\w+)")

    @Test
    fun oneTopLevelTypePerFile() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile && File(it, "sp-core-core").isDirectory }
        val violations = ArrayList<String>()
        var checked = 0
        root.listFiles { f -> f.isDirectory && f.name.startsWith("sp-core-") }!!.sorted().forEach { module ->
            File(module, "src/main/kotlin").walkTopDown().filter { it.isFile && it.extension == "kt" }.sorted().forEach { file ->
                checked++
                val types = topLevelTypes(file.readText())
                val path = file.relativeTo(root).path
                val base = file.nameWithoutExtension
                when {
                    base.endsWith("Ext") -> if (types.isNotEmpty()) violations += "$path: *Ext.kt must not declare types, found $types"
                    types.size > 1 -> violations += "$path: more than one top-level type $types"
                    types.size == 1 && types[0] != base -> violations += "$path: type ${types[0]} does not match the file name"
                }
            }
        }
        assertTrue(checked > 0, "no sources found under $root")
        assertTrue(violations.isEmpty(), "One top-level type per file violated:\n" + violations.joinToString("\n"))
    }

    private fun topLevelTypes(source: String): List<String> {
        val result = ArrayList<String>()
        var depth = 0
        for (line in blank(source).lines()) {
            if (depth == 0) declaration.find(line)?.let { result += it.groupValues[1] }
            for (c in line) if (c == '{' || c == '(') depth++ else if (c == '}' || c == ')') depth--
        }
        return result
    }

    /** The source with comments, string and char literals replaced by spaces, line structure kept. */
    private fun blank(s: String): String {
        val o = StringBuilder()
        var i = 0
        fun put(c: Char) { o.append(if (c == '\n') '\n' else ' ') }
        while (i < s.length) {
            val c = s[i]
            when {
                s.startsWith("//", i) -> while (i < s.length && s[i] != '\n') { o.append(' '); i++ }
                s.startsWith("/*", i) -> {
                    var d = 0
                    do {
                        if (s.startsWith("/*", i)) { d++; o.append("  "); i += 2 }
                        else if (s.startsWith("*/", i)) { d--; o.append("  "); i += 2 }
                        else { put(s[i]); i++ }
                    } while (d > 0 && i < s.length)
                }
                s.startsWith("\"\"\"", i) -> {
                    o.append("   "); i += 3
                    while (i < s.length && !s.startsWith("\"\"\"", i)) { put(s[i]); i++ }
                    o.append("   "); i += 3
                }
                c == '"' -> {
                    o.append(' '); i++
                    while (i < s.length && s[i] != '"') { if (s[i] == '\\') { o.append("  "); i += 2 } else { o.append(' '); i++ } }
                    o.append(' '); i++
                }
                c == '\'' && (if (s.getOrNull(i + 1) == '\\') s.getOrNull(i + 3) else s.getOrNull(i + 2)) == '\'' -> {
                    val l = if (s[i + 1] == '\\') 4 else 3
                    repeat(l) { o.append(' ') }; i += l
                }
                else -> { o.append(c); i++ }
            }
        }
        return o.toString()
    }
}
