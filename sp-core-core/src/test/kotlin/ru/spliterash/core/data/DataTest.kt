package ru.spliterash.core.data

import org.springframework.test.context.TestPropertySource
import ru.spliterash.core.test.PostgresTest

/** Base of the data tests: a PostgreSQL 17 database per context and a schema built from the test entities. */
@TestPropertySource(
    properties = [
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.hbm2ddl.create_namespaces=true",
        "spring.flyway.enabled=false",
    ],
)
abstract class DataTest : PostgresTest()
