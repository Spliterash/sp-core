package ru.spliterash.core.statemachinebroken

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.persistence.autoconfigure.EntityScan
import org.springframework.stereotype.Component
import ru.spliterash.core.statemachine.Arena
import ru.spliterash.core.statemachine.ArenaEvent
import ru.spliterash.core.statemachine.ArenaState
import ru.spliterash.core.statemachine.Finish
import ru.spliterash.core.statemachine.Rejoin
import ru.spliterash.core.statemachine.StateMachine

@SpringBootApplication
@EntityScan(basePackageClasses = [Arena::class])
class BrokenApp

/** AUTO_CLOSED is declared nowhere as reachable, yet has an outgoing transition. */
@Component
class BrokenMachine : StateMachine<Arena, ArenaState, ArenaEvent>() {
    override fun define() = machine {
        initial(ArenaState.LIVE)
        terminal(ArenaState.SETTLED)
        on<Finish> { from(ArenaState.LIVE).goto(ArenaState.SETTLED) }
        on<Rejoin> { from(ArenaState.AUTO_CLOSED).goto(ArenaState.LIVE) }
    }
}
