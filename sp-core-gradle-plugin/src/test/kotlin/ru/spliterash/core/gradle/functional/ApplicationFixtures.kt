package ru.spliterash.core.gradle.functional

/** The same small application for the functional tests of the schema pipeline. */
internal fun applicationProject(): TestProject = TestProject().settings("economy")
    .file("build.gradle.kts", "plugins { id(\"io.github.spliterash.spcore.application\") }\n" +
        "dependencies {\n    implementation(project(\":economy\"))\n    ${LocalJars.stubsDependency}\n}")
    .file("economy/build.gradle.kts", """
        plugins { id("io.github.spliterash.spcore") }
    """)
    .file("economy/src/main/kotlin/economy/Charge.kt", """
        package economy
        import ru.spliterash.core.annotations.DomainErrorException
        class NoFundsException : DomainErrorException("no funds")
        class Charge { fun run() { throw NoFundsException() } }
    """)
    .file("src/main/resources/graphql/schema.graphqls", """
        type Query { _empty: Boolean }
        type Order { id: ID! }
        type Mutation { buy: Order! }
    """)
    .file("src/main/kotlin/app/BuyController.kt", """
        package app
        import org.springframework.graphql.data.method.annotation.MutationMapping
        class Order
        class BuyController { @MutationMapping fun buy(): Order { economy.Charge().run(); return Order() } }
    """)
