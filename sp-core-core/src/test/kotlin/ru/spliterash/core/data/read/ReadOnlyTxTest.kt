package ru.spliterash.core.data.read

import jakarta.persistence.EntityManager
import jakarta.persistence.PersistenceContext
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.LazyInitializationException
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.core.env.Environment
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.data.DataTest
import ru.spliterash.core.data.read.model.Book
import ru.spliterash.core.data.read.model.Shelf

@SpringBootTest(classes = [ReadApp::class])
class ReadOnlyTxTest : DataTest() {
    @PersistenceContext lateinit var em: EntityManager
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var reads: ReadTransactions
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var environment: Environment

    private fun shelfWithBook(): Pair<Shelf, Book> {
        val shelf = Shelf().also { it.label = "original" }
        val book = Book().also { it.title = "b"; it.shelf = shelf }
        tx.executeWithoutResult { em.persist(shelf); em.persist(book) }
        return shelf to book
    }

    @Test
    fun `a change made in a read-only transaction is not written`() {
        val (shelf, _) = shelfWithBook()

        reads.readOnly { em.find(Shelf::class.java, shelf.id).label = "changed" }

        assertThat(jdbc.queryForObject("select label from shelf where id = ?", String::class.java, shelf.id)).isEqualTo("original")
    }

    @Test
    fun `a lazy association after the transaction is an error, not a new connection`() {
        val (_, book) = shelfWithBook()

        val loaded = reads.readOnly { em.find(Book::class.java, book.id)!! }

        assertThatThrownBy { loaded.shelf.label }.isInstanceOf(LazyInitializationException::class.java)
    }

    @Test
    fun `the same association is readable inside the transaction`() {
        val (shelf, book) = shelfWithBook()
        assertThat(reads.readOnly { em.find(Book::class.java, book.id)!!.shelf.label }).isEqualTo(shelf.label)
    }

    @Test
    fun `the session is not kept open for a whole request`() {
        assertThat(environment.getProperty("spring.jpa.open-in-view", Boolean::class.java)).isFalse()
    }

    @Test
    fun `forcePrimary runs in its own read-only transaction even inside another one`() {
        val outer = tx.execute { org.springframework.transaction.support.TransactionSynchronizationManager.getCurrentTransactionName() }
        val inner = tx.execute {
            val outerName = org.springframework.transaction.support.TransactionSynchronizationManager.getCurrentTransactionName()
            reads.forcePrimary {
                assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isTrue()
                assertThat(PrimaryHint.active).isTrue()
            }
            assertThat(PrimaryHint.active).isFalse()
            outerName
        }
        assertThat(outer).isEqualTo(inner)
    }
}
