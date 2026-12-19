package ru.spliterash.core.statemachine

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import ru.spliterash.core.statemachine.OrderState.*

class DefinitionTest {
    private val definition = OrderMachine(Deliveries()).define()

    @Test
    fun `the order of transitions and guards is kept, ignore differs from goto`() {
        val pay = definition.transitions.filter { it.event == Pay::class.java }
        assertThat(pay.map { it.to }).containsExactly(WAIT_DELIVERY, null)
        assertThat(pay[0].guards.map { it.name }).containsExactly("notPayed")
        assertThat(pay[1].ignored).isTrue()
        assertThat(definition.initial).isEqualTo(WAIT_PAY)
        assertThat(definition.timers.getValue(WAIT_PAY).after).isEqualTo(java.time.Duration.ofMinutes(30))
    }

    @Test
    fun `the order machine is a valid table`() {
        // EXTERNAL_ERROR and TIMEOUT_CANCEL are reached from WAIT_PAY; every state is reachable and none is a dead end
        assertThat(TransitionTableVerifier.verify("OrderMachine", definition)).isEmpty()
    }
}
