# State machines

A state machine owns the `state` of one entity. The entity implements `StateHolder<S>` (`state`, `stateEnteredAt`, `stateDeadline`) and the machine
is a Spring bean: `StateMachine<Entity, State, Event>`. The table is written once, in `define()`.

```kotlin
```kotlin
// include: sp-core-state-machine/src/test/kotlin/ru/spliterash/core/statemachine/MachineApp.kt#order-machine
        initial(WAIT_PAY)
        terminal(DELIVERED)
        on<Pay> {
            from(WAIT_PAY, EXTERNAL_ERROR, TIMEOUT_CANCEL).goto(WAIT_DELIVERY).given("notPayed") { !it.entity.payed }.then { it.entity.payed = true; deliveries.start(it.entity) }
            from(WAIT_DELIVERY, DELIVERED).ignore()
        }
        on<Fail> {
            from(WAIT_PAY).goto(EXTERNAL_ERROR).given("notPayed") { !it.entity.payed }
            from(WAIT_DELIVERY, EXTERNAL_ERROR).ignore()
        }
        on<Deliver> { from(WAIT_DELIVERY).goto(DELIVERED) }
        on<Settle> {
            from(WAIT_DELIVERY).goto(DELIVERED).given("allResultsSubmitted") { false }
            from(WAIT_DELIVERY).goto(DELIVERED).given("notSettled") { false }
        }
        on<StateTimeout> {
            from(WAIT_PAY).goto(TIMEOUT_CANCEL).given("notPayed") { !it.entity.payed }.then { deliveries.timeoutGate?.invoke(); if (deliveries.timeoutFailsOnce) { deliveries.timeoutFailsOnce = false; error("provider is down") } }
        }
        timeout(WAIT_PAY, after = 30.minutes)
```

```

- **Choosing a transition.** For an event the first transition of `from(...)` that contains the current state and whose `given` conditions
  all hold wins. `ignore()` swallows the event without changing anything; no transition at all throws `IllegalTransitionException`
  with the names of the conditions that failed.
- **Firing.** `machine.fire(entity, event)` or `machine.fire(id, event)` runs inside the transaction of the caller (outside one it
  fails with `StateMachineConfigurationException`). The action (`then`) runs in the same transaction: an exception rolls the state back
  with everything the action did. A transition to the same state enters it again and moves `stateEnteredAt`.
- **Initial state.** A new entity of a machine gets `initial` when it is persisted; the field is not part of any GraphQL input.
- **Concurrency.** By default the entity version decides: of two concurrent events one fails with a version conflict.
  `@StateMachineOptions(lock = StateLock.PESSIMISTIC_WRITE)` locks the row first, so the second event sees the state the first one left;
  `fire(id, event)` loads the locked row itself.
- **Journal.** `@StateMachineOptions(log = true)` writes a row of `state_transition_log` (machine, event, from, to, failed-guard names, author,
  request id) in the transaction of the transition; ignored events and rolled back transitions leave nothing.

- **API.** A mutation that fires an event (`@Action` calling `machine.fire`) has `IllegalTransition` (`event`, `from`, `failedGuards`) in its
  result union; the build finds it in the call graph. With a journal the entity gets the connection `transitions` (newest first;
  `first`, `limit`, `offset` and `after`, no `filter` or `orderBy`) gated by the read grant of
  `StateTransition`. The state field carries `@stateMachine(name, initial, terminal)` in the schema.

## Diagrams

`./gradlew spCoreStateDiagrams` runs the machines of the application without Spring (`ExportMain`, so `define()` must be a pure
description) and writes `docs/state-machines/<Machine>.mmd`, a Mermaid `stateDiagram-v2`; `spCoreVerifyStateDiagrams` is part of `check`
and fails, naming the machine, when a committed diagram differs from its machine. The same run gives the schema the `@stateMachine` directive.

## Timers

`timeout(state, after = …)` queues a `db-scheduler` task `sp-core.state-timeout` in the transaction that enters the state, and takes it back on exit.
When it comes due the machine checks that the entity is still in that entry of that state and fires `StateTimeout` through the table.
`restartOn` moves the deadline when the listed events arrive (also when they are ignored). After downtime `graceAfterDowntime` gives the
entity a fresh period instead of firing at once when the deadline is more than `maxLateness` in the past. A failing timer is retried
with exponential backoff; a timer that finds no transition is dropped with a warning. A running task ends under the lock of the entity's row, so a
timer that another transaction sets at that moment is not lost.

## Checks at startup

`TransitionTableVerifier` stops the application when a state is unreachable or a dead end, a transition leaves a terminal state, a
transition is shadowed by an earlier unconditional one, or a timer sits on a terminal or unreachable state or has no `StateTimeout`
transition. The message names the machine and the state.

## Metrics

`sp.state.transitions{machine,event,from,to}`, `sp.state.illegal{machine,event,from}` and `sp.state.timeouts{machine,state,outcome}`.
