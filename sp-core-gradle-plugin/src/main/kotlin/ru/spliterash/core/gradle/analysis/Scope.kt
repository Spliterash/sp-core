package ru.spliterash.core.gradle.analysis

import org.objectweb.asm.ClassReader
import org.objectweb.asm.tree.ClassNode
import java.io.File
import java.util.jar.JarFile

/** A schema fragment found on the analysed classpath. */
internal class Fragment(val origin: String, val name: String, val text: String)

/** One analysed artifact: a project output directory or a jar. */
internal class Artifact(val name: String, val classes: List<ClassNode>, val fragments: List<Fragment>, val indexes: List<String>)

/** Everything the analysis reads: the classes of the project and of the sp-core artifacts. */
internal class Scope(val artifacts: List<Artifact>) {
    val index: ClassIndex = ClassIndex(artifacts.flatMap { it.classes })
    val fragments: List<Fragment> get() = artifacts.flatMap { it.fragments }
}

internal object ScopeLoader {
    private const val FRAGMENT_DIR = "graphql/"
    private const val INDEX_DIR = "META-INF/sp-core/index/"

    /** [roots] are (display name, directory or jar) pairs; order does not affect the result. */
    fun load(roots: List<Pair<String, File>>): Scope = loadArtifacts(roots.map { (name, file) -> name to listOf(file) })

    /** An artifact may consist of several directories (classes and resources of a project). */
    fun loadArtifacts(roots: List<Pair<String, List<File>>>): Scope = Scope(roots.map { (name, files) -> loadArtifact(name, files) })

    private fun loadArtifact(name: String, files: List<File>): Artifact {
        val classes = ArrayList<ClassNode>()
        val fragments = ArrayList<Fragment>()
        val indexes = ArrayList<String>()
        fun accept(path: String, bytes: () -> ByteArray) {
            when {
                path.endsWith(".class") && !path.startsWith("META-INF/") && path != "module-info.class" ->
                    classes += ClassNode().also { ClassReader(bytes()).accept(it, ClassReader.SKIP_FRAMES) }
                path.startsWith(FRAGMENT_DIR) && path.endsWith(".graphqls") -> fragments += Fragment(name, path, String(bytes(), Charsets.UTF_8))
                path.startsWith(INDEX_DIR) && path.endsWith(".json") -> indexes += String(bytes(), Charsets.UTF_8)
            }
        }
        for (file in files) when {
            file.isDirectory -> file.walkTopDown().filter { it.isFile }.sortedBy { it.path }
                .forEach { accept(it.relativeTo(file).invariantSeparatorsPath) { it.readBytes() } }
            file.isFile -> JarFile(file).use { jar ->
                jar.entries().asSequence().filter { !it.isDirectory }.sortedBy { it.name }
                    .forEach { e -> accept(e.name) { jar.getInputStream(e).use { it.readBytes() } } }
            }
        }
        return Artifact(name, classes, fragments, indexes)
    }
}
