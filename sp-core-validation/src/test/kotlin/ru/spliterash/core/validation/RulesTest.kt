package ru.spliterash.core.validation

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import ru.spliterash.core.annotations.ApiPath

private class Category(val name: String?, val order: Int?)

private object Category_ {
    val name = ApiPath<Category, String?>(listOf("name")) { it.name }
    val order = ApiPath<Category, Int?>(listOf("order")) { it.order }
}

private class CategoryRules : Rules<Category>({
    text(Category_.name) { it.notBlank() }
    int(Category_.order) { it.greaterThanOrEqual(0) }
})

class RulesTest {
    @Test
    fun `every violation of one entity is reported with a path and a code`() {
        val violations = CategoryRules().violations(Category("", -1))
        assertEquals(listOf(listOf("name"), listOf("order")), violations.map { it.path })
        assertEquals(listOf("notBlank", "greaterThanOrEqual"), violations.map { it.code })
    }

    @Test
    fun `a valid entity has no violations`() {
        assertEquals(emptyList<Any>(), CategoryRules().violations(Category("x", 0)))
    }

    @Test
    fun `yavi names with list indexes become path segments`() {
        assertEquals(listOf("rewards", "2", "amount"), Rules.pathOf("rewards[2].amount"))
    }
}
