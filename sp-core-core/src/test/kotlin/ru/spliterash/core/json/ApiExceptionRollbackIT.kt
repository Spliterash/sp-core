package ru.spliterash.core.json

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource

@SpringBootTest(classes = [JsonTestApp::class])
class ApiExceptionRollbackIT {
    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) = PostgresIT.register(registry)
    }

    @Autowired lateinit var service: InsertService
    @Autowired lateinit var jdbc: JdbcTemplate

    @Test
    fun `DomainErrorException thrown from a transactional method rolls the insert back`() {
        assertThatThrownBy { service.insertThenFail("rolled-back") }
            .isInstanceOfSatisfying(NoMoneyException::class.java) {
                assertThat(it.code).isEqualTo("NO_MONEY")
                assertThat(it.message).isEqualTo("Недостаточно средств")
            }
        val count = jdbc.queryForObject("select count(*) from json_doc where payload->>'name' = 'rolled-back'", Int::class.java)
        assertThat(count).isZero()
    }
}
