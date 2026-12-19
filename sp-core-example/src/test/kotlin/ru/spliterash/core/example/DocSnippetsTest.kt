package ru.spliterash.core.example

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Every ```kotlin block of docs/data that starts with `// file: <path>` must be a verbatim excerpt of that file, so the
 * documented examples are the compiled ones.
 */
class DocSnippetsTest {
    private val repository = File("..").canonicalFile

    private fun normalize(text: String) = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")

    @Test
    fun `documented kotlin examples are excerpts of compiled example sources`() {
        val block = Regex("```kotlin\\n// file: (\\S+)\\n(.*?)```", RegexOption.DOT_MATCHES_ALL)
        var checked = 0
        File(repository, "docs/data").listFiles { f -> f.extension == "md" }!!.sorted().forEach { doc ->
            block.findAll(doc.readText()).forEach { match ->
                val source = File(repository, match.groupValues[1])
                assertTrue(source.isFile, "${doc.name}: ${source} does not exist")
                assertTrue(
                    normalize(source.readText()).contains(normalize(match.groupValues[2])),
                    "${doc.name}: the snippet is not an excerpt of ${match.groupValues[1]}:\n${match.groupValues[2]}",
                )
                checked++
            }
        }
        assertTrue(checked > 0, "no documented snippets found")
    }
}
