package ru.spliterash.core.statemachine

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import ru.spliterash.core.statemachine.OrderState.*
import ru.spliterash.core.statemachine.tooling.ExportMain
import ru.spliterash.core.statemachine.tooling.Mermaid
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.time.Duration
import kotlin.time.Duration.Companion.minutes

/** A machine whose `define()` reads an injected bean: the build creates machines without Spring, so this must fail the export. */
class ImpureMachine(private val deliveries: Deliveries) : StateMachine<Order, OrderState, OrderEvent>() {
    override fun define() = machine {
        initial(WAIT_PAY)
        terminal(DELIVERED)
        on<Pay> { from(WAIT_PAY).goto(DELIVERED) }
        timeout(WAIT_PAY, after = deliveries.started.size.minutes + 1.minutes)
    }
}

class ExportMainTest {
    @TempDir lateinit var dir: File

    private fun run(vararg args: String): Pair<Int, String> {
        val err = ByteArrayOutputStream()
        val code = ExportMain.run(args.toList(), javaClass.classLoader, PrintStream(err))
        return code to err.toString()
    }

    @Test
    fun `the diagram of the order machine has the transitions, the guards, the timer and the terminal state`() {
        val (code, err) = run("--out", dir.path, "--summary", File(dir, "summary.json").path.also { }, "--class", OrderMachine::class.java.name)
        assertThat(code).describedAs(err).isZero()
        val mmd = File(dir, "OrderMachine.mmd").readText()
        assertThat(mmd.lines()).contains(
            "stateDiagram-v2",
            "  [*] --> WAIT_PAY",
            "  WAIT_PAY --> WAIT_DELIVERY : Pay [notPayed]",
            "  WAIT_PAY --> TIMEOUT_CANCEL : Timeout (30m) [notPayed]",
            "  WAIT_DELIVERY --> WAIT_DELIVERY : Pay (ignore)",
            "  DELIVERED --> [*]",
        )
    }

    @Test
    fun `an ignored event that restarts the timer says so`() {
        val (code, err) = run("--out", dir.path, "--class", ArenaMachine::class.java.name)
        assertThat(code).describedAs(err).isZero()
        val mmd = File(dir, "ArenaMachine.mmd").readText()
        assertThat(mmd).contains("LIVE --> LIVE : Heartbeat (ignore, restarts timer)").contains("LIVE --> AUTO_CLOSED : Timeout (1m)")
    }

    @Test
    fun `durations are written in exact units`() {
        assertThat(listOf(Duration.ofMinutes(30), Duration.ofSeconds(60), Duration.ofSeconds(90), Duration.ofHours(25)).map(Mermaid::duration)).containsExactly("30m", "1m", "1m30s", "1d1h")
    }

    @Test
    fun `a define that touches an injected bean fails the export and names the machine`() {
        val (code, err) = run("--out", dir.path, "--class", ImpureMachine::class.java.name)
        assertThat(code).isEqualTo(1)
        assertThat(err).contains("ImpureMachine").contains("pure")
    }

    @Test
    fun `the summary of machines of an API entity has the initial and terminal states`() {
        // The listing of a module is what ties a machine to its GraphQL entity; here it is written by hand.
        val listing = File(dir, "listing/META-INF/sp-core").also { it.mkdirs() }.resolve("state-machines.json")
        listing.writeText("""{"machines":[{"class":"${OrderMachine::class.java.name}","name":"OrderMachine","entity":"ShopOrder","logged":false}]}""")
        val loader = java.net.URLClassLoader(arrayOf(File(dir, "listing").toURI().toURL()), javaClass.classLoader)
        val out = File(dir, "out")
        val summary = File(dir, "summary.json")
        val code = ExportMain.run(listOf("--out", out.path, "--summary", summary.path), loader, PrintStream(ByteArrayOutputStream()))
        assertThat(code).isZero()
        assertThat(summary.readText()).isEqualTo("""[{"machine":"OrderMachine","entity":"ShopOrder","initial":"WAIT_PAY","terminal":["DELIVERED"]}]""")
    }
}
