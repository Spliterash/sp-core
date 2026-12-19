package ru.spliterash.core.persistedqueries.app

import org.springframework.boot.autoconfigure.SpringBootApplication

@SpringBootApplication
class PqApp

val pqProperties = arrayOf(
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.properties.hibernate.hbm2ddl.create_namespaces=true",
    "spring.flyway.enabled=false",
    "sp-core.persisted-queries.enabled=true",
)
