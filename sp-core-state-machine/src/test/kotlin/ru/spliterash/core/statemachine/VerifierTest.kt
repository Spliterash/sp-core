package ru.spliterash.core.statemachine

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import ru.spliterash.core.statemachine.OrderState.*
import kotlin.time.Duration.Companion.minutes

class VerifierTest {
    private fun problems(block: MachineBuilder<Order, OrderState>.() -> Unit): List<String> {
        val machine = object : StateMachine<Order, OrderState, OrderEvent>() {
            override fun define() = machine(block)
        }
        return TransitionTableVerifier.verify("Broken", machine.define())
    }

    @Test
    fun `an unreachable state is named`() {
        val p = problems {
            initial(WAIT_PAY)
            terminal(DELIVERED)
            on<Pay> { from(WAIT_PAY).goto(DELIVERED) }
            on<Fail> { from(EXTERNAL_ERROR).goto(DELIVERED) }
        }
        assertThat(p).anyMatch { "EXTERNAL_ERROR" in it && "reachable" in it }
    }

    @Test
    fun `a non-terminal state without a way out is a dead end`() {
        val p = problems {
            initial(WAIT_PAY)
            terminal(DELIVERED)
            on<Pay> { from(WAIT_PAY).goto(WAIT_DELIVERY) }
        }
        assertThat(p).anyMatch { "WAIT_DELIVERY" in it }
    }

    @Test
    fun `a transition out of a terminal state is an error`() {
        val p = problems {
            initial(WAIT_PAY)
            terminal(DELIVERED)
            on<Pay> { from(WAIT_PAY).goto(DELIVERED) }
            on<Fail> { from(DELIVERED).goto(WAIT_PAY) }
        }
        assertThat(p).anyMatch { "DELIVERED" in it && "terminal" in it }
    }

    @Test
    fun `a transition after an unconditional one for the same event and state is shadowed`() {
        val p = problems {
            initial(WAIT_PAY)
            terminal(DELIVERED)
            on<Pay> {
                from(WAIT_PAY).goto(DELIVERED)
                from(WAIT_PAY).goto(WAIT_DELIVERY)
            }
            on<Deliver> { from(WAIT_DELIVERY).goto(DELIVERED) }
        }
        assertThat(p).anyMatch { "shadowed" in it && "Pay" in it }
    }

    @Test
    fun `a timer needs a timeout transition and a live non-terminal state`() {
        val noTransition = problems {
            initial(WAIT_PAY)
            terminal(DELIVERED)
            on<Pay> { from(WAIT_PAY).goto(DELIVERED) }
            timeout(WAIT_PAY, after = 1.minutes)
        }
        assertThat(noTransition).anyMatch { "WAIT_PAY" in it && "timeout" in it.lowercase() }
        val onTerminal = problems {
            initial(WAIT_PAY)
            terminal(DELIVERED)
            on<Pay> { from(WAIT_PAY).goto(DELIVERED) }
            timeout(DELIVERED, after = 1.minutes)
        }
        assertThat(onTerminal).anyMatch { "DELIVERED" in it }
    }

    @Test
    fun `ignoring the timeout of a state is an error`() {
        val p = problems {
            initial(WAIT_PAY)
            terminal(DELIVERED)
            on<Pay> { from(WAIT_PAY).goto(DELIVERED) }
            on<StateTimeout> { from(WAIT_PAY).ignore() }
            timeout(WAIT_PAY, after = 1.minutes)
        }
        assertThat(p).anyMatch { "WAIT_PAY" in it && "ignore" in it.lowercase() }
    }

    @Test
    fun `two machines with one initial state call are rejected at definition`() {
        assertThatThrownBy {
            object : StateMachine<Order, OrderState, OrderEvent>() {
                override fun define() = machine { terminal(DELIVERED) }
            }.define()
        }.hasMessageContaining("initial")
    }
}
