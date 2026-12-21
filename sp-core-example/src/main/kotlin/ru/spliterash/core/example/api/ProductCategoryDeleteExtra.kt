package ru.spliterash.core.example.api

import ru.spliterash.core.annotations.ApiExtra
import ru.spliterash.core.annotations.ApiMutation

@ApiExtra(ProductCategory::class, mutations = [ApiMutation.DELETE])
data class ProductCategoryDeleteExtra(
    val reason: String? = null,
)
