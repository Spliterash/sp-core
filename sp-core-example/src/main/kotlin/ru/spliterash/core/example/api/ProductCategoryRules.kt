package ru.spliterash.core.example.api

import org.springframework.stereotype.Component
import ru.spliterash.core.validation.Rules

@Component
class ProductCategoryRules : Rules<ProductCategory>({
    text(ProductCategoryPaths.name) { it.notBlank().lessThanOrEqual(100) }
    int(ProductCategoryPaths.position) { it.greaterThanOrEqual(0) }
})
