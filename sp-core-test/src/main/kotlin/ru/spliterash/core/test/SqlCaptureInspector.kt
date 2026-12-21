package ru.spliterash.core.test

import org.hibernate.resource.jdbc.spi.StatementInspector

/** Collects every SQL statement Hibernate sends while a test runs; installed by the test auto-configuration. */
class SqlCaptureInspector : StatementInspector {
    override fun inspect(sql: String): String = sql.also { SqlCapture.record(it) }
}
