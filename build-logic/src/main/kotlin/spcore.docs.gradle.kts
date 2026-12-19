plugins {
    base
    id("org.jetbrains.dokka")
}

/**
 * A kotlin block of the guides that starts with `// include: <path>#<region>` must be the text between `// region:<region>` and
 * `// endregion:<region>` of that file (indentation and blank lines do not count), so the documented code is the compiled code.
 */
val docsCheck = tasks.register("docsCheck") {
    group = "verification"
    description = "Checks that the code in docs/*.md is the code of the regions it names."
    val docs = layout.projectDirectory.dir("docs")
    inputs.dir(docs)
    inputs.files(fileTree(layout.projectDirectory) { include("sp-core-*/src/**/*.kt"); exclude("**/build/**") })
    val root = layout.projectDirectory.asFile
    doLast {
        fun norm(text: String) = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
        val block = Regex("```kotlin\\n// include: (\\S+)#(\\S+)\\n(.*?)```", RegexOption.DOT_MATCHES_ALL)
        val problems = ArrayList<String>()
        var checked = 0
        docs.asFile.walkTopDown().filter { it.extension == "md" }.sorted().forEach { doc ->
            for (m in block.findAll(doc.readText())) {
                checked++
                val (path, name, body) = m.destructured
                val source = root.resolve(path)
                if (!source.isFile) { problems += "${doc.name}: $path does not exist"; continue }
                val lines = source.readLines()
                val start = lines.indexOfFirst { it.trim() == "// region:$name" }
                val end = lines.indexOfFirst { it.trim() == "// endregion:$name" }
                if (start < 0 || end < start) { problems += "${doc.name}: $path has no region '$name'"; continue }
                if (norm(lines.subList(start + 1, end).joinToString("\n")) != norm(body)) problems += "${doc.name}: the snippet of $path#$name differs from the region"
            }
        }
        if (problems.isNotEmpty()) throw GradleException("docsCheck failed:\n" + problems.joinToString("\n") { "  " + it })
        logger.lifecycle("docsCheck: $checked snippet(s) match their regions")
    }
}

tasks.named("check") { dependsOn(docsCheck) }
