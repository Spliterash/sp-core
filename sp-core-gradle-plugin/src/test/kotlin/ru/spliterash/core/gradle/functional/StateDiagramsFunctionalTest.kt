package ru.spliterash.core.gradle.functional

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import ru.spliterash.core.gradle.SpCoreVersion
import java.io.File

class StateDiagramsFunctionalTest {
    private val diagram = "stateDiagram-v2\n  [*] --> NEW\n  NEW --> DONE : Finish\n  DONE --> [*]\n"

    private fun project() = applicationProject()
        .file("build.gradle.kts", "plugins { id(\"io.github.spliterash.spcore.application\") }\n" +
            "dependencies {\n    implementation(project(\":economy\"))\n    ${LocalJars.stubsDependency}\n    runtimeOnly(\"io.github.spliterash.spcore:sp-core-state-machine:${SpCoreVersion.VALUE}\")\n}")
        .file("src/main/resources/graphql/schema.graphqls", "type Query { _empty: Boolean }\ntype Order { id: ID!\n state: String! }\ntype Mutation { buy: Order! }")
        .file("machine.txt", diagram)

    private fun TestProject.committed() = File(dir, "docs/state-machines/OrderMachine.mmd")

    @Test
    fun `the diagram of a machine is written to docs and check passes while it matches`() {
        val project = project()
        project.build("spCoreStateDiagrams")
        assertEquals(diagram, project.committed().readText())
        project.build("spCoreVerifyStateDiagrams")
    }

    @Test
    fun `a changed machine without an updated file fails check and names the machine`() {
        val project = project()
        project.build("spCoreStateDiagrams")
        // The real export reads the compiled machines, so a change of the code reruns it; the stand-in reads a file, hence the new class.
        File(project.dir, "machine.txt").writeText(diagram.replace("DONE : Finish", "DONE : Finish (ignore)"))
        project.file("src/main/kotlin/app/Changed.kt", "package app\nclass Changed")
        val failure = project.buildAndFail("spCoreVerifyStateDiagrams")
        assertTrue("OrderMachine: the diagram differs from the machine" in failure.output, failure.output)
        assertTrue("spCoreStateDiagrams" in failure.output, failure.output)
        project.build("spCoreStateDiagrams")
        project.build("spCoreVerifyStateDiagrams")
    }

    @Test
    fun `a missing or an orphan diagram fails the check`() {
        val project = project()
        val missing = project.buildAndFail("spCoreVerifyStateDiagrams")
        assertTrue("OrderMachine: the diagram is missing" in missing.output, missing.output)
        project.build("spCoreStateDiagrams")
        File(project.dir, "docs/state-machines/Gone.mmd").writeText("stateDiagram-v2\n")
        val orphan = project.buildAndFail("spCoreVerifyStateDiagrams")
        assertTrue("Gone: the diagram belongs to a machine that does not exist any more" in orphan.output, orphan.output)
    }

    @Test
    fun `a machine that cannot be defined without Spring fails the task and the schema build, naming the machine`() {
        val project = project().file("impure.txt", "x")
        val failure = project.buildAndFail("spCoreExportStateMachines")
        assertTrue("OrderMachine: define() must be a pure description" in failure.output, failure.output)
        val schema = project.buildAndFail("spCoreAssembleSchema")
        assertTrue("OrderMachine: define() must be a pure description" in schema.output, schema.output)
    }

    @Test
    fun `the schema gets @stateMachine from the export on the state field`() {
        val project = project()
        project.build("spCoreAssembleSchema")
        val schema = File(project.dir, "build/generated/sp-core/resources/META-INF/sp-core/schema.graphqls").readText()
        assertTrue("directive @stateMachine(initial: String!, name: String!, terminal: [String!]!) on FIELD_DEFINITION" in schema, schema)
        assertTrue("state: String! @stateMachine(initial : \"NEW\", name : \"OrderMachine\", terminal : [\"DONE\"])" in schema, schema)
    }

    @Test
    fun `an application without the state machine module has no diagram tasks work and no directive`() {
        val project = applicationProject()
        project.build("spCoreVerifyStateDiagrams", "spCoreAssembleSchema")
        assertFalse(File(project.dir, "docs/state-machines").exists())
        assertFalse("@stateMachine" in File(project.dir, "build/generated/sp-core/resources/META-INF/sp-core/schema.graphqls").readText())
    }
}
