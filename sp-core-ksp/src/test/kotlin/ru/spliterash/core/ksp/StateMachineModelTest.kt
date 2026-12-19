@file:OptIn(org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi::class)

package ru.spliterash.core.ksp

import com.tschuchort.compiletesting.KotlinCompilation.ExitCode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Entities under a state machine: the state fields are not inputs, a machine with a journal gets `transitions`, machines are indexed. */
class StateMachineModelTest {
    private val source = """
        package x
        import jakarta.persistence.*
        import ru.spliterash.core.annotations.*
        import ru.spliterash.core.data.entity.BaseEntity
        import ru.spliterash.core.statemachine.*
        import java.time.Instant

        enum class MatchState { LIVE, SETTLED }
        sealed interface MatchEvent : StateEvent
        data object Finish : MatchEvent

        @Entity
        @Api(mutations = [ApiMutation.CREATE, ApiMutation.UPDATE])
        class Match : BaseEntity(), StateHolder<MatchState> {
            @Input lateinit var title: String
            @Input @Enumerated(EnumType.STRING) override lateinit var state: MatchState
            @Input override lateinit var stateEnteredAt: Instant
            @Input override var stateDeadline: Instant? = null
        }

        @StateMachineOptions(log = true)
        class MatchMachine : StateMachine<Match, MatchState, MatchEvent>() {
            override fun define() = machine { initial(MatchState.LIVE); terminal(MatchState.SETTLED); on<Finish> { from(MatchState.LIVE).goto(MatchState.SETTLED) } }
        }

        @Entity
        @Api
        class Quiet : BaseEntity(), StateHolder<MatchState> {
            @Enumerated(EnumType.STRING) override lateinit var state: MatchState
            override lateinit var stateEnteredAt: Instant
            override var stateDeadline: Instant? = null
        }

        class QuietMachine : StateMachine<Quiet, MatchState, MatchEvent>() {
            override fun define() = machine { initial(MatchState.LIVE); terminal(MatchState.SETTLED); on<Finish> { from(MatchState.LIVE).goto(MatchState.SETTLED) } }
        }
    """.trimIndent()

    private val run by lazy { runKsp(source, mapOf("spcore.module" to ":matches", "spcore.version" to "0.1.0")) }

    @Test
    fun `the fields of a state holder are not part of the create and update input`() {
        assertEquals(ExitCode.OK, run.result.exitCode, run.result.messages)
        val api = run.generatedSources().getValue("MatchApi.kt")
        assertTrue("title" in api, api)
        for (f in listOf("state", "stateEnteredAt", "stateDeadline")) assertFalse(Regex("""CreateMatchInput[^\n]*\b$f\b""").containsMatchIn(api), "$f is in the input: $api")
        val index = String(run.resources.getValue("META-INF/sp-core/index/matches.json"))
        // The field stays readable: it is a persistent property of the entity type.
        assertTrue("{\"name\":\"state\",\"type\":{\"kind\":\"ENUM\"" in index.replace(" ", ""), index)
        assertFalse(Regex("\"name\":\"(state|stateEnteredAt|stateDeadline)\"[^}]*}[^}]*\"input\":true").containsMatchIn(index.replace(" ", "")), index)
    }

    @Test
    fun `a machine with a journal adds the transitions connection, one without does not`() {
        val index = String(run.resources.getValue("META-INF/sp-core/index/matches.json")).replace(" ", "")
        assertTrue("\"parent\":\"Match\",\"name\":\"transitions\",\"child\":\"StateTransition\"" in index, index)
        assertFalse("\"parent\":\"Quiet\"" in index, index)
    }

    @Test
    fun `the machines of the module are listed for the build`() {
        val listing = String(run.resources.getValue("META-INF/sp-core/state-machines.json")).replace(" ", "")
        assertTrue("\"class\":\"x.MatchMachine\"" in listing && "\"entity\":\"Match\"" in listing && "\"logged\":true" in listing, listing)
        assertTrue("\"class\":\"x.QuietMachine\"" in listing && "\"logged\":false" in listing, listing)
    }
}
