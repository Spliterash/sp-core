package ru.spliterash.core.gradle.analysis

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import ru.spliterash.core.gradle.analysis.Fixtures.scope

class MappingReaderTest {
    private val controller = """
        package app
        import java.util.UUID
        class Account
        class Reward
        class Controller {
            @SchemaMapping(typeName = "Account") fun nickname(account: Account): String? = null
            @SchemaMapping(typeName = "Account", field = "level") fun levelOf(account: Account): Int = 1
            @QueryMapping fun ranking(@Argument limit: Int, @Argument filter: String?, @Argument ids: List<UUID>): List<Account> = emptyList()
            @QueryMapping("me") fun current(): Account? = null
            @BatchMapping(typeName = "Account") fun rewards(accounts: List<Account>): Map<Account, List<Reward>> = emptyMap()
            @SubscriptionMapping fun changed(@Argument accountId: UUID): reactor.core.publisher.Flux<Account> = reactor.core.publisher.Flux.empty()
            @MutationMapping fun rename(@Argument("accountId") id: UUID, @Argument name: String): Account = Account()
            fun helper(): String = ""
        }
        @SchemaMapping(typeName = "Reward")
        class RewardController { @SchemaMapping fun title(reward: Reward): String = "" }
    """

    private fun read(vararg sources: String) = scope(*sources).let { MappingReader.read(it.index, ApiModel.EMPTY) }.associate { (it.parent + "." + it.name) to it.sdl }

    @Test
    fun `nullability and arguments come from the Kotlin signature`() {
        val fields = read(controller)
        assertEquals("nickname: String", fields["Account.nickname"])
        assertEquals("level: Int!", fields["Account.level"])
        assertEquals("ranking(limit: Int!, filter: String, ids: [ID!]!): [Account!]!", fields["Query.ranking"])
        assertEquals("me: Account", fields["Query.me"])
        assertEquals("rewards: [Reward!]!", fields["Account.rewards"])
        assertEquals("rename(accountId: ID!, name: String!): Account!", fields["Mutation.rename"])
        assertEquals("title: String!", fields["Reward.title"])
        assertEquals("changed(accountId: ID!): Account!", fields["Subscription.changed"])
        assertEquals(8, fields.size, fields.toString())
    }

    @Test
    fun `a type that GraphQL cannot express is named in the error`() {
        val e = assertThrows<SpCoreAnalysisException> {
            read("package app\nclass Controller { @QueryMapping fun broken(): Any = 1 }")
        }
        assertTrue("app.Controller.broken" in e.message!! && "kotlin.Any" in e.message!!, e.message)
    }

    @Test
    fun `the fields are added to the schema and a declared field wins`() {
        val fields = MappingReader.read(scope(controller).index, ApiModel.EMPTY).filter { it.name != "rename" && it.parent != "Subscription" }
        val schema = SchemaAssembler.assemble(
            listOf(fragment("a.graphqls", """
                type Query { me: Account! }
                type Account { id: ID! nickname: String! }
                type Reward { id: ID! }
            """)),
            emptyList(), emptyMap(), fields,
        )
        assertTrue("nickname: String!" in schema, schema)
        assertTrue("level: Int!" in schema && "ranking(" in schema && "rewards: [Reward!]!" in schema && "title: String!" in schema, schema)
        assertTrue("me: Account!" in schema, schema)
    }

    @Test
    fun `the signature of a subscription handler replaces the generated field`() {
        val fields = MappingReader.read(scope(controller).index, ApiModel.EMPTY).filter { it.parent == "Subscription" }
        val schema = SchemaAssembler.assemble(
            listOf(fragment("a.graphqls", """
                type Query { me: Account }
                type Subscription { changed: Account! other: Account! }
                type Account { id: ID! }
            """)),
            emptyList(), emptyMap(), fields,
        )
        assertTrue("changed(accountId: ID!): Account!" in schema && "other: Account!" in schema, schema)
    }
}
