package ru.spliterash.core.example.api

import org.springframework.stereotype.Component
import ru.spliterash.core.validation.Rules

@Component
class CatalogProductRules : Rules<CatalogProduct>({
    text(CatalogProductPaths.title) { it.notBlank().lessThanOrEqual(200) }
    int(CatalogProductPaths.price) { it.greaterThanOrEqual(0) }
})
