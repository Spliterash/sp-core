package ru.spliterash.core.example.shop

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import ru.spliterash.core.example.api.ApiTest
import ru.spliterash.core.test.GraphQlHarness
import java.util.UUID

/** The state machine of a purchase through the API: the schema, the events as mutations, the refusal, the journal and its permission. */
class ShopPurchaseTest : ApiTest() {
    private fun shop(): String =
        graphql.execute("mutation { createShop(input: { name: \"corner\" }) { __typename ... on Shop { id } } }").expectMember("Shop", "createShop")["id"] as String

    private fun purchase(shopId: String, customer: UUID, by: GraphQlHarness = graphql): String {
        val result = by.execute(
            "mutation(\$i: CreateShopPurchaseInput!) { createShopPurchase(input: \$i) { __typename ... on ShopPurchase { id } } }",
            mapOf("i" to mapOf("shopId" to shopId, "customerId" to customer.toString(), "total" to 500)),
        )
        return result.expectMember("ShopPurchase", "createShopPurchase")["id"] as String
    }

    private fun state(id: String) = graphql.execute("{ shopPurchase(id: \"$id\") { state stateEnteredAt stateDeadline } }").get("shopPurchase")

    private fun fire(action: String, id: String, by: GraphQlHarness = graphql) =
        by.execute("mutation { $action(input: { id: \"$id\" }) { __typename ... on ShopPurchase { state } ... on IllegalTransition { event from failedGuards } } }")

    @Test
    fun `a new purchase is in the initial state with its deadline, and the machine fields are not in the input`() {
        val customer = seed { newAccount("buyer") }.id
        val id = purchase(shop(), customer)
        val row = state(id) as Map<*, *>
        assertThat(row["state"]).isEqualTo("NEW")
        assertThat(row["stateEnteredAt"]).isNotNull()
        assertThat(java.time.Instant.parse(row["stateDeadline"] as String)).isAfter(java.time.Instant.parse(row["stateEnteredAt"] as String).plusSeconds(29 * 60))
        for (input in listOf("CreateShopPurchaseInput")) {
            val fields = graphql.execute("{ __type(name: \"$input\") { inputFields { name } } }").get("__type.inputFields") as List<*>
            assertThat(fields.map { (it as Map<*, *>)["name"] }).doesNotContain("state", "stateEnteredAt", "stateDeadline").contains("shopId", "total")
        }
    }

    @Test
    fun `an event is a mutation, a repeated one is ignored and a refused one is IllegalTransition with the state it was in`() {
        val id = purchase(shop(), seed { newAccount("buyer") }.id)
        val refused = fire("deliverShopPurchase", id)
        assertThat(refused.expectMember("IllegalTransition", "deliverShopPurchase")).containsEntry("event", "Deliver").containsEntry("from", "NEW").containsEntry("failedGuards", emptyList<String>())
        assertThat(fire("payShopPurchase", id).expectMember("ShopPurchase", "payShopPurchase")).containsEntry("state", "PAID")
        assertThat(fire("payShopPurchase", id).expectMember("ShopPurchase", "payShopPurchase")).describedAs("a repeated Pay is ignore()").containsEntry("state", "PAID")
        assertThat(fire("deliverShopPurchase", id).expectMember("ShopPurchase", "deliverShopPurchase")).containsEntry("state", "DELIVERED")
    }

    @Test
    fun `IllegalTransition is in the result of the mutations that fire an event and only there`() {
        fun members(union: String) = (graphql.execute("{ __type(name: \"$union\") { possibleTypes { name } } }").get("__type.possibleTypes") as List<*>).map { (it as Map<*, *>)["name"] }
        assertThat(members("PayShopPurchaseResult")).contains("IllegalTransition")
        assertThat(members("DeliverShopPurchaseResult")).contains("IllegalTransition")
        assertThat(members("CreateShopResult")).doesNotContain("IllegalTransition")
        assertThat(members("CreateShopPurchaseResult")).doesNotContain("IllegalTransition")
    }

    @Test
    fun `the state field carries the machine in the schema`() {
        val directive = (graphql.execute("{ __type(name: \"ShopPurchase\") { fields { name } } }").get("__type.fields") as List<*>).map { (it as Map<*, *>)["name"] }
        assertThat(directive).contains("state", "stateEnteredAt", "stateDeadline", "transitions")
        val committed = javaClass.getResource("/META-INF/sp-core/schema.graphqls")!!.readText()
        assertThat(committed).contains("directive @stateMachine(initial: String!, name: String!, terminal: [String!]!) on FIELD_DEFINITION")
        assertThat(committed).contains("@stateMachine(initial : \"NEW\", name : \"ShopPurchaseMachine\", terminal : [\"CANCELLED\", \"DELIVERED\"])")
    }

    @Test
    fun `the journal lists the executed transitions of the purchase, newest first, and an ignored event writes nothing`() {
        val id = purchase(shop(), seed { newAccount("buyer") }.id)
        fire("payShopPurchase", id)
        fire("payShopPurchase", id) // ignored
        fire("deliverShopPurchase", id)
        fire("touchShopPurchase", id) // refused from DELIVERED: not journaled either
        val response = graphql.execute("{ shopPurchase(id: \"$id\") { transitions { totalCount nodes { event fromState toState machine } } } }")
        assertThat(response.errors).describedAs(response.toString()).isEmpty()
        val nodes = response.get("shopPurchase.transitions.nodes") as List<*>
        assertThat(nodes.map { (it as Map<*, *>).let { n -> "${n["event"]}:${n["fromState"]}>${n["toState"]}" } }).containsExactly("Deliver:PAID>DELIVERED", "Pay:NEW>PAID")
    }

    @Test
    fun `the journal needs the relation grant, so the owner reads it and another customer does not`() {
        val (ownerId, owner) = account("customer")
        val (otherId, other) = account("customer")
        seed { newAccount("owner", id = ownerId); newAccount("other", id = otherId) }
        val id = purchase(shop(), ownerId)
        fire("payShopPurchase", id, owner)
        val own = owner.execute("{ shopPurchase(id: \"$id\") { transitions { totalCount } } }")
        assertThat(own.errors).isEmpty()
        assertThat(own.get("shopPurchase.transitions.totalCount")).isEqualTo(1)
        val foreign = other.execute("{ shopPurchase(id: \"$id\") { id transitions { totalCount } } }")
        assertThat(foreign.get("shopPurchase")).describedAs("another customer does not even see the purchase").isNull()
        val none = anonymous.execute("{ shopPurchase(id: \"$id\") { transitions { totalCount } } }")
        assertThat(none.get("shopPurchase.transitions")).isNull()
    }
}
