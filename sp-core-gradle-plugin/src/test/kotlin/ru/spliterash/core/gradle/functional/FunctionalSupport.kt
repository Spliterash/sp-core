@file:OptIn(org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi::class)

package ru.spliterash.core.gradle.functional

import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.SourceFile
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.junit.jupiter.api.Assertions.assertEquals
import ru.spliterash.core.gradle.SpCoreVersion
import ru.spliterash.core.gradle.analysis.Fixtures
import java.io.File
import java.nio.file.Files
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

/**
 * A throw-away Maven repository with real sp-core artifacts for TestKit projects: the annotations (compiled from the
 * sources of sp-core-annotations) and the processor (compiled from the sources of sp-core-ksp), both at the plugin's version.
 */
internal object LocalRepo {
    private const val GROUP_PATH = "io/github/spliterash/spcore"

    val dir: File by lazy {
        val repo = Files.createTempDirectory("spcore-repo").toFile()
        val version = SpCoreVersion.VALUE
        publish(repo, "sp-core-annotations", version, jar(Fixtures.base) { it.startsWith("ru/spliterash/core/annotations/") }, emptyList())
        val processor = compileProcessor()
        publish(
            repo, "sp-core-ksp", version, jar(processor) { true },
            listOf("io.github.spliterash.spcore:sp-core-annotations:$version", "com.google.devtools.ksp:symbol-processing-api:${System.getProperty("spcore.kspVersion")}"),
        )
        publish(repo, "sp-core-state-machine", version, jar(compileExportStub()) { true }, emptyList())
        publish(repo, "sp-core-test-contributor", version, jar(compileContributor(processor)) { true }, listOf("io.github.spliterash.spcore:sp-core-ksp:$version"))
        repo
    }

    /**
     * The real `ExportMain` needs the whole runtime of the machines; the plugin only runs it and reads what it writes, so the fixture
     * has a stand-in with the same class name: the diagram comes from `machine.txt` of the project, and `impure.txt` makes it fail like a `define()` that touches a bean.
     */
    private fun compileExportStub(): File {
        val compilation = KotlinCompilation().apply {
            sources = listOf(SourceFile.java("ExportMain.java", """
                package ru.spliterash.core.statemachine.tooling;
                import java.io.File;
                import java.nio.file.Files;
                import java.util.List;

                public class ExportMain {
                    public static void main(String[] args) throws Exception {
                        List<String> a = List.of(args);
                        File out = new File(a.get(a.indexOf("--out") + 1));
                        File summary = new File(a.get(a.indexOf("--summary") + 1));
                        if (new File("impure.txt").exists()) {
                            System.err.println("OrderMachine: define() must be a pure description of the machine");
                            System.exit(1);
                        }
                        out.mkdirs();
                        Files.copy(new File("machine.txt").toPath(), new File(out, "OrderMachine.mmd").toPath());
                        Files.writeString(summary.toPath(), "[{\"machine\":\"OrderMachine\",\"entity\":\"Order\",\"initial\":\"NEW\",\"terminal\":[\"DONE\"]}]");
                    }
                }
            """.trimIndent()))
            inheritClassPath = false
            workingDir = Files.createTempDirectory("spcore-export").toFile()
        }
        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
        return result.outputDirectory
    }

    /** A SchemaDirectiveContributor in its own jar, registered through META-INF/services like a module of sp-core would. */
    private fun compileContributor(processor: File): File {
        val kspApi = System.getProperty("java.class.path").split(File.pathSeparator).map(::File).first { it.name.startsWith("symbol-processing-api") }
        val compilation = KotlinCompilation().apply {
            sources = listOf(SourceFile.kotlin("AuditContributor.kt", """
                package testcontrib
                import com.google.devtools.ksp.processing.Resolver
                import ru.spliterash.core.ksp.*

                class AuditContributor : SchemaDirectiveContributor {
                    override fun contribute(resolver: Resolver, model: ModuleModel) = DirectiveContribution(
                        listOf("directive @audit(level: Int!) on OBJECT | FIELD_DEFINITION"),
                        listOf(DirectiveApplication("Order", "@audit(level: 1)"), DirectiveApplication("Order.id", "@audit(level: 3)")),
                    )
                }
            """.trimIndent()))
            classpaths = listOf(Fixtures.base, kspApi, processor)
            inheritClassPath = false
            workingDir = Files.createTempDirectory("spcore-contributor").toFile()
        }
        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
        File(result.outputDirectory, "META-INF/services").mkdirs()
        File(result.outputDirectory, "META-INF/services/ru.spliterash.core.ksp.SchemaDirectiveContributor").writeText("testcontrib.AuditContributor\n")
        return result.outputDirectory
    }

    private fun compileProcessor(): File {
        val main = File(System.getProperty("spcore.kspSrc"))
        val kspApi = System.getProperty("java.class.path").split(File.pathSeparator).map(::File).first { it.name.startsWith("symbol-processing-api") }
        val compilation = KotlinCompilation().apply {
            sources = File(main, "kotlin").walkTopDown().filter { it.extension == "kt" }.map { SourceFile.kotlin(it.name, it.readText()) }.toList()
            classpaths = listOf(Fixtures.base, kspApi)
            inheritClassPath = false
            workingDir = Files.createTempDirectory("spcore-processor").toFile()
        }
        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
        File(main, "resources").copyRecursively(result.outputDirectory, overwrite = true)
        return result.outputDirectory
    }

    private fun publish(repo: File, name: String, version: String, jar: File, dependencies: List<String>) {
        val dir = File(repo, "$GROUP_PATH/$name/$version").apply { mkdirs() }
        jar.copyTo(File(dir, "$name-$version.jar"))
        val deps = dependencies.joinToString("") {
            val (g, a, v) = it.split(":")
            "<dependency><groupId>$g</groupId><artifactId>$a</artifactId><version>$v</version></dependency>"
        }
        File(dir, "$name-$version.pom").writeText(
            "<project><modelVersion>4.0.0</modelVersion><groupId>io.github.spliterash.spcore</groupId><artifactId>$name</artifactId>" +
                "<version>$version</version><dependencies>$deps</dependencies></project>",
        )
    }

    fun jar(dir: File, accept: (String) -> Boolean): File {
        val jar = Files.createTempFile("spcore-fixture", ".jar").toFile()
        JarOutputStream(jar.outputStream()).use { out ->
            dir.walkTopDown().filter { it.isFile }.forEach { f ->
                val path = f.relativeTo(dir).invariantSeparatorsPath
                if (accept(path)) {
                    out.putNextEntry(JarEntry(path))
                    out.write(f.readBytes())
                    out.closeEntry()
                }
            }
        }
        return jar
    }
}

/** A Gradle project on disk, built with the plugin under test and the [LocalRepo]. */
internal class TestProject(val dir: File = Files.createTempDirectory("spcore-project").toFile()) {
    fun file(path: String, content: String): TestProject {
        File(dir, path).apply { parentFile.mkdirs() }.writeText(content.trimIndent() + "\n")
        return this
    }

    fun settings(vararg modules: String): TestProject {
        file("settings.gradle.kts", "pluginManagement { repositories { gradlePluginPortal(); mavenCentral() } }\n" +
            "dependencyResolutionManagement { repositories { maven(url = uri(\"${LocalRepo.dir.toURI()}\")); mavenCentral() } }\n" +
            "rootProject.name = \"app\"\n" + modules.joinToString("\n") { "include(\"$it\")" })
        file("gradle.properties", "org.gradle.jvmargs=-Xmx1g\norg.gradle.java.installations.auto-download=false\norg.gradle.java.installations.auto-detect=false\n")
        return this
    }

    private fun runner(vararg args: String) = GradleRunner.create()
        .withProjectDir(dir).withPluginClasspath().withArguments(*args, "--stacktrace", "--console=plain")
        .withTestKitDir(File(System.getProperty("java.io.tmpdir"), "spcore-testkit"))

    fun build(vararg args: String): BuildResult = runner(*args).build()
    fun buildAndFail(vararg args: String): BuildResult = runner(*args).buildAndFail()
}

internal object LocalJars {
    val stubs: File by lazy { LocalRepo.jar(Fixtures.stubs) { true } }

    /** Build-script line that puts the Spring annotation stubs on the classpath as an opaque file dependency. */
    val stubsDependency: String get() = "implementation(files(\"${stubs.invariantSeparatorsPath}\"))"
}
