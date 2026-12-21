package ru.spliterash.core.gradle.analysis

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import ru.spliterash.core.gradle.analysis.Fixtures.analyze
import ru.spliterash.core.gradle.analysis.Fixtures.errorsOf

class CallEdgesTest {
    @Test
    fun `error from one implementation of an interface`() {
        val (result, _) = analyze(ERRORS, """
            package app
            class ProviderUnavailableException : DomainErrorException("x")
            interface PaymentMethodProcessor { fun createPayment(): Order }
            class Ok : PaymentMethodProcessor { override fun createPayment() = Order() }
            class Bad : PaymentMethodProcessor { override fun createPayment(): Order { throw ProviderUnavailableException() } }
            class Mut(private val p: PaymentMethodProcessor) { @MutationMapping fun pay(): Order = p.createPayment() }
        """)
        assertEquals(listOf("ProviderUnavailable"), result.errorsOf("pay"))
    }

    @Test
    fun `abstract class and super calls resolve to the inherited implementation`() {
        val (result, _) = analyze(ERRORS, """
            package app
            abstract class Base { fun check() { throw NotFoundException() } }
            class Child : Base()
            class Mut { @MutationMapping fun buy(): Order { Child().check(); return Order() } }
        """)
        assertEquals(listOf("NotFound"), result.errorsOf("buy"))
    }

    @Test
    fun `an inherited method calls the overrides of the class it was called on`() {
        val (result, _) = analyze(ERRORS, """
            package app
            abstract class Machine {
                private var table: Int? = null
                val definition: Int get() = table ?: synchronized(this) { table ?: define().also { table = it } }
                abstract fun define(): Int
                fun fire() { step() }
                private fun step() { println(definition) }
            }
            class OrderMachine : Machine() { override fun define(): Int { throw NoMoneyException() } }
            class SeasonMachine : Machine() { override fun define(): Int { throw NotFoundException() } }
            class Mut(private val order: OrderMachine, private val any: Machine) {
                @MutationMapping fun pay(): Order { order.fire(); return Order() }
                @MutationMapping fun all(): Order { any.fire(); return Order() }
            }
        """)
        assertEquals(listOf("NoMoney"), result.errorsOf("pay"))
        assertEquals(listOf("NoMoney", "NotFound"), result.errorsOf("all"))
    }

    @Test
    fun `constructors and private functions are followed`() {
        val (result, _) = analyze(ERRORS, """
            package app
            class Case { init { if (System.nanoTime() < 0) throw NotFoundException() } }
            class Mut {
                @MutationMapping fun buy(): Order { Case(); return helper() }
                private fun helper(): Order { throw NoMoneyException() }
            }
        """)
        assertEquals(listOf("NoMoney", "NotFound"), result.errorsOf("buy"))
    }

    @Test
    fun `error inside a lambda handed to library code`() {
        val (result, _) = analyze(ERRORS, """
            package app
            class Mut {
                @MutationMapping fun buy(): Order = java.util.Optional.empty<Order>().orElseGet { throw VersionConflictException() }
            }
        """)
        assertEquals(listOf("VersionConflict"), result.errorsOf("buy"))
    }

    @Test
    fun `error inside a lambda class when lambdas are compiled to classes`() {
        val (result, _) = analyze(ERRORS, """
            package app
            class Tx { fun <T> execute(block: () -> T): T = block() }
            class Mut(private val tx: Tx) {
                @MutationMapping fun buy(): Order = tx.execute { throw VersionConflictException() }
            }
        """, args = listOf("-Xlambdas=class"))
        assertEquals(listOf("VersionConflict"), result.errorsOf("buy"))
    }

    @Test
    fun `error inside an indy lambda handed to an in-scope function`() {
        val (result, _) = analyze(ERRORS, """
            package app
            fun interface TransactionCallback<T> { fun doInTransaction(): T }
            class TransactionTemplate { fun <T> execute(cb: TransactionCallback<T>): T = cb.doInTransaction() }
            class Mut(private val tx: TransactionTemplate) {
                @MutationMapping fun buy(): Order = tx.execute { throw VersionConflictException() }
            }
        """)
        assertEquals(listOf("VersionConflict"), result.errorsOf("buy"))
    }

    @Test
    fun `anonymous class body counts as called where it is created`() {
        val (result, _) = analyze(ERRORS, """
            package app
            class Mut {
                @MutationMapping fun buy(): Order {
                    val r = object : Runnable { override fun run() { throw NotFoundException() } }
                    r.run()
                    return Order()
                }
            }
        """)
        assertEquals(listOf("NotFound"), result.errorsOf("buy"))
    }

    @Test
    fun `function reference is followed`() {
        val (result, _) = analyze(ERRORS, """
            package app
            fun fail(): Order { throw NoMoneyException() }
            class Mut { @MutationMapping fun buy(): Order = java.util.Optional.empty<Order>().orElseGet(::fail) }
        """)
        assertEquals(listOf("NoMoney"), result.errorsOf("buy"))
    }

    @Test
    fun `inline function of another module is inlined into the caller`() {
        val lib = Fixtures.compile(listOf("""
            package lib
            import ru.spliterash.core.annotations.CommonErrorException
            class NotOwnedException : CommonErrorException("not owned")
            inline fun requireOwned(item: Any?) { if (item == null) throw NotOwnedException() }
            inline fun <T> guarded(block: () -> T): T = block()
        """))
        val jar = Fixtures.jar(lib)
        val (result, _) = analyze("""
            package app
            import lib.requireOwned
            import lib.guarded
            class Order
            class Mut {
                @MutationMapping fun buy(item: Any?): Order { requireOwned(item); return Order() }
                @MutationMapping fun sell(): Order = guarded { throw lib.NotOwnedException() }
            }
        """, libs = listOf(jar))
        assertEquals(listOf("NotOwned"), result.errorsOf("buy"))
        assertEquals(listOf("NotOwned"), result.errorsOf("sell"))
    }

    @Test
    fun `publishEvent calls matching event listeners only`() {
        val (result, _) = analyze(ERRORS, """
            package app
            class DeliveryFailedException : DomainErrorException("x")
            class OtherFailedException : DomainErrorException("y")
            open class OrderEvent
            class OrderPayedEvent : OrderEvent()
            class OtherEvent
            class Listener {
                @EventListener fun onPayed(e: OrderPayedEvent) { throw DeliveryFailedException() }
                @EventListener fun other(e: OtherEvent) { throw OtherFailedException() }
            }
            class Mut(private val publisher: ApplicationEventPublisher) {
                @MutationMapping fun pay(): Order { publisher.publishEvent(OrderPayedEvent()); return Order() }
            }
        """)
        assertEquals(listOf("DeliveryFailed"), result.errorsOf("pay"))
    }

    @Test
    fun `event listener of a supertype matches too`() {
        val (result, _) = analyze(ERRORS, """
            package app
            class DeliveryFailedException : DomainErrorException("x")
            open class OrderEvent
            class OrderPayedEvent : OrderEvent()
            class Listener { @EventListener fun any(e: OrderEvent) { throw DeliveryFailedException() } }
            class Mut(private val publisher: ApplicationEventPublisher) {
                @MutationMapping fun pay(): Order { publisher.publishEvent(OrderPayedEvent()); return Order() }
            }
        """)
        assertEquals(listOf("DeliveryFailed"), result.errorsOf("pay"))
    }

    @Test
    fun `suspend functions and suspend lambdas are followed`() {
        val (result, _) = analyze(ERRORS, """
            package app
            suspend fun inner(): Int { throw NoMoneyException() }
            suspend fun middle(): Int { val x = pause(); return x + inner() }
            suspend fun pause(): Int = kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn { 1 }
            suspend fun other(f: suspend () -> Int): Int = f()
            class Mut {
                @MutationMapping suspend fun a(): Order { middle(); return Order() }
                @MutationMapping suspend fun b(): Order { other { throw NotFoundException() }; return Order() }
            }
        """)
        assertEquals(listOf("NoMoney"), result.errorsOf("a"))
        assertEquals(listOf("NotFound"), result.errorsOf("b"))
    }

    @Test
    fun `unreachable errors stay out`() {
        val (result, _) = analyze(ERRORS, """
            package app
            class Hidden { fun boom() { throw NoMoneyException() } }
            class Mut { @MutationMapping fun buy(): Order = Order() }
        """)
        assertEquals(emptyList<String>(), result.errorsOf("buy"))
    }

    @Test
    fun `error from a module in a library artifact`() {
        val lib = Fixtures.compile(listOf("""
            package economy
            import ru.spliterash.core.annotations.DomainErrorException
            class NoFundsException : DomainErrorException("no funds")
            class Charge { fun run() { throw NoFundsException() } }
        """))
        val (result, _) = analyze("""
            package app
            class Order
            class Mut { @MutationMapping fun buy(): Order { economy.Charge().run(); return Order() } }
        """, libs = listOf(lib))
        assertEquals(listOf("NoFunds"), result.errorsOf("buy"))
    }
}
