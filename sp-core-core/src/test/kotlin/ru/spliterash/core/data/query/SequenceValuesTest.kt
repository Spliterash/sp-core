package ru.spliterash.core.data.query

import jakarta.persistence.EntityManager
import jakarta.persistence.PersistenceContext
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.data.DataTest
import ru.spliterash.core.data.query.model.*
import ru.spliterash.core.internal.sql.SequenceValues

@SpringBootTest(classes = [QueryApp::class], properties = [QUERY_PROPERTIES])
class SequenceValuesTest : DataTest() {
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var sequences: SequenceValues

    @Test
    fun `values of a sequence come one after another`() {
        jdbc.execute("create sequence receipt_number_seq start 100")
        val values = (1..3).map { tx.execute { sequences.next("receipt_number_seq") }!! }
        assertThat(values).containsExactly(100L, 101L, 102L)
    }
}
