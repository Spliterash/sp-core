package ru.spliterash.core.example.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

class ExtraAndPredicateTest : ApiTest() {
    @Autowired
    lateinit var hooks: ProductCategoryHooks

    @Test
    fun `virtual @ApiExtra flags drive update and delete hooks with full lifecycle and restricted writes`() {
        val id = category("gadgets", 1)
        hooks.events.clear()

        val (_, bargain) = account("bargain")
        // Bargain can update ProductCategory and use the public virtual flag bumpPosition.
        val bumped = bargain.execute(
            "mutation { updateProductCategory(id: \"$id\", input: { name: \"tools\", bumpPosition: true }) { __typename ... on ProductCategory { name position version } } }",
        )
        assertThat(bumped.get("updateProductCategory.__typename")).isEqualTo("ProductCategory")
        assertThat(bumped.get("updateProductCategory.name")).isEqualTo("tools")
        assertThat(bumped.get("updateProductCategory.position")).isEqualTo(11)
        assertThat(hooks.events).containsExactly(
            "beforeLoadUpdate:$id",
            "beforeApplyUpdate:gadgets:nameSet=true",
            "beforeUpdate:gadgets->tools",
            "afterUpdate:1:bump=true",
        )

        // Restricted virtual flag forceUpperCase is denied for bargain, allowed for admin.
        val denied = bargain.execute("mutation { updateProductCategory(id: \"$id\", input: { forceUpperCase: true }) { __typename } }")
        assertThat(denied.classification).isEqualTo("FORBIDDEN")
        assertThat(denied.extension("permission")).isEqualTo("ProductCategory.fields.forceUpperCase.write")

        val upper = graphql.execute("mutation { updateProductCategory(id: \"$id\", input: { forceUpperCase: true }) { __typename ... on ProductCategory { name } } }")
        assertThat(upper.get("updateProductCategory.name")).isEqualTo("TOOLS")

        // Delete with virtual reason extra passes through beforeLoadDelete -> beforeDelete -> afterDelete.
        hooks.events.clear()
        val deleted = graphql.execute("mutation { deleteProductCategory(input: { id: \"$id\", reason: \"retired\" }) { __typename ... on Deleted { id } } }")
        assertThat(deleted.get("deleteProductCategory.__typename")).isEqualTo("Deleted")
        assertThat(hooks.events).containsExactly(
            "beforeLoadDelete:$id:reason=retired",
            "beforeDelete:TOOLS:reason=retired",
            "afterDelete:TOOLS:reason=retired",
        )
    }

    @Test
    fun `custom @ApiSecurityPredicate works directly and through to-one joins in SQL lists, reads and mutations`() {
        val (euOpen, usOpen, euClosed) = seed {
            val open = Warehouse().also { it.name = "main"; em.persist(it) }
            val closed = Warehouse().also { it.name = "closed"; em.persist(it) }
            fun parcel(region: String, code: String, w: Warehouse) =
                Parcel().also { it.region = region; it.code = code; it.label = code; it.barcode = "bc-$code"; it.warehouse = w; em.persist(it) }.id.toString()
            Triple(parcel("EU", "p1", open), parcel("US", "p2", open), parcel("EU", "p3", closed))
        }
        val (cheapOk, expensive, cheapFrozen) = seed {
            val active = newCategory("active")
            val frozen = newCategory("frozen")
            Triple(
                newProduct("deal", 250, active).id.toString(),
                newProduct("luxury", 1500, active).id.toString(),
                newProduct("icy", 200, frozen).id.toString(),
            )
        }
        val (_, bargain) = account("bargain")

        // SQL CriteriaCompiler path (list + single read)
        val list = bargain.execute("{ parcels { nodes { id code } } }")
        @Suppress("UNCHECKED_CAST")
        val ids = (list.get("parcels.nodes") as List<Map<String, Any?>>).map { it["id"] as String }
        assertThat(ids).containsExactly(euOpen)
        assertThat(bargain.execute("{ parcel(id: \"$euOpen\") { code } }").get("parcel.code")).isEqualTo("p1")
        assertThat(bargain.execute("{ parcel(id: \"$usOpen\") { code } }").get("parcel")).isNull()
        assertThat(bargain.execute("{ parcel(id: \"$euClosed\") { code } }").get("parcel")).isNull()

        // In-memory Evaluator path (mutation authorization with direct + chained predicate)
        assertThat(bargain.execute("mutation { updateProduct(id: \"$cheapOk\", input: { title: \"hot deal\" }) { __typename ... on Product { title } } }").get("updateProduct.title")).isEqualTo("hot deal")
        assertThat(bargain.execute("mutation { updateProduct(id: \"$expensive\", input: { title: \"nope\" }) { __typename } }").classification).isEqualTo("FORBIDDEN")
        assertThat(bargain.execute("mutation { updateProduct(id: \"$cheapFrozen\", input: { title: \"nope\" }) { __typename } }").classification).isEqualTo("FORBIDDEN")
    }
}
