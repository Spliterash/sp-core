package ru.spliterash.core.gradle.functional

import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import ru.spliterash.core.gradle.analysis.Fixtures
import java.io.File
import java.util.jar.JarFile

class AssembleSchemaFunctionalTest {
    private fun File.generated(name: String) = File(this, "build/generated/sp-core/resources/META-INF/sp-core/$name")

    @Test
    fun `schema and manifest are assembled, cached and packed into the jar`() {
        val project = applicationProject()
        val first = project.build("spCoreAssembleSchema")
        assertEquals(TaskOutcome.SUCCESS, first.task(":spCoreAssembleSchema")!!.outcome, first.output)

        val schema = project.dir.generated("schema.graphqls").readText()
        assertTrue("union BuyResult = Order | NoFunds" in schema, schema)
        assertTrue("type NoFunds implements ApiError & DomainError" in schema, schema)
        assertEquals(schema, File(project.dir, "build/sp-core/schema.graphqls").readText())
        val manifest = project.dir.generated("manifest.json").readText()
        assertTrue("\"field\":\"buy\"" in manifest && "\"errors\":[\"NoFunds\"]" in manifest && "economy.NoFundsException" in manifest, manifest)

        val second = project.build("spCoreAssembleSchema")
        assertEquals(TaskOutcome.UP_TO_DATE, second.task(":spCoreAssembleSchema")!!.outcome, second.output)

        project.build("jar")
        JarFile(File(project.dir, "build/libs/app.jar")).use { jar ->
            assertTrue(jar.getEntry("META-INF/sp-core/manifest.json") != null && jar.getEntry("META-INF/sp-core/schema.graphqls") != null)
        }
    }

    @Test
    fun `the inference report shows the call chain of an error`() {
        val project = applicationProject()
        project.build("spCoreAssembleSchema")
        val report = File(project.dir, "build/sp-core/error-inference.txt").readText()
        assertTrue(report.startsWith("mutation buy: NoFunds\n"), report)
        assertTrue("  NoFunds (economy.NoFundsException)\n    app.BuyController.buy -> economy.Charge.run (Charge.kt:" in report, report)
    }

    @Test
    fun `a changed error reruns the task`() {
        val project = applicationProject()
        project.build("spCoreAssembleSchema")
        project.file("economy/src/main/kotlin/economy/Charge.kt", """
            package economy
            import ru.spliterash.core.annotations.CommonErrorException
            class NoFundsException : CommonErrorException("no funds")
            class Charge { fun run() { throw NoFundsException() } }
        """)
        val result = project.build("spCoreAssembleSchema")
        assertEquals(TaskOutcome.SUCCESS, result.task(":spCoreAssembleSchema")!!.outcome, result.output)
        assertTrue("type NoFunds implements ApiError & CommonError" in project.dir.generated("schema.graphqls").readText())
    }

    @Test
    fun `classes of third-party jars are not analysed`() {
        // The ghost jar declares a @MutationMapping with no schema field; it would fail the build if it were in scope.
        val ghost = Fixtures.compile(listOf("package ghost\nimport org.springframework.graphql.data.method.annotation.MutationMapping\nclass Ghost { @MutationMapping fun ghost(): String = \"x\" }"))
        val ghostJar = LocalRepo.jar(ghost) { it.startsWith("ghost/") }
        val project = applicationProject().file("build.gradle.kts", "plugins { id(\"io.github.spliterash.spcore.application\") }\n" +
            "dependencies {\n    implementation(project(\":economy\"))\n    ${LocalJars.stubsDependency}\n    implementation(files(\"${ghostJar.invariantSeparatorsPath}\"))\n}")
        val result = project.build("spCoreAssembleSchema")
        assertEquals(TaskOutcome.SUCCESS, result.task(":spCoreAssembleSchema")!!.outcome, result.output)
        assertTrue("ghost" !in project.dir.generated("schema.graphqls").readText())
    }

    @Test
    fun `a mutation field without a handler fails the build`() {
        val project = applicationProject().file("src/main/resources/graphql/schema.graphqls", """
            type Query { _empty: Boolean }
            type Order { id: ID! }
            type Mutation { buy: Order!
              refund: Order }
        """)
        val result = project.buildAndFail("spCoreAssembleSchema")
        assertTrue("Mutation.refund has no handler" in result.output, result.output)
    }
}
