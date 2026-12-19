package ru.spliterash.core.gradle.functional

import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class VerifySchemaFunctionalTest {
    @Test
    fun `a stale schema fails check with a hint and update fixes it`() {
        val project = applicationProject()

        val missing = project.buildAndFail("spCoreVerifySchema")
        assertTrue("./gradlew spCoreUpdateSchema" in missing.output, missing.output)

        project.build("spCoreUpdateSchema")
        assertTrue("union BuyResult = Order | NoFunds" in File(project.dir, "schema.graphqls").readText())
        val ok = project.build("spCoreVerifySchema")
        assertEquals(TaskOutcome.SUCCESS, ok.task(":spCoreVerifySchema")!!.outcome, ok.output)

        // A new error appears in the code, the committed schema is not updated.
        project.file("economy/src/main/kotlin/economy/Charge.kt", """
            package economy
            import ru.spliterash.core.annotations.DomainErrorException
            class NoFundsException : DomainErrorException("no funds")
            class BlockedException : DomainErrorException("blocked")
            class Charge { fun run(f: Boolean) { if (f) throw NoFundsException() else throw BlockedException() } }
        """).file("src/main/kotlin/app/BuyController.kt", """
            package app
            import org.springframework.graphql.data.method.annotation.MutationMapping
            class Order
            class BuyController { @MutationMapping fun buy(): Order { economy.Charge().run(true); return Order() } }
        """)
        val stale = project.buildAndFail("check")
        assertTrue("schema.graphqls is out of date" in stale.output && "./gradlew spCoreUpdateSchema" in stale.output, stale.output)

        project.build("spCoreUpdateSchema")
        val fixed = project.build("check")
        assertEquals(TaskOutcome.SUCCESS, fixed.task(":spCoreVerifySchema")!!.outcome, fixed.output)
        assertTrue("Blocked" in File(project.dir, "schema.graphqls").readText())
    }
}
