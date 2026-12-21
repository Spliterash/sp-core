package ru.spliterash.core.example.api

import ru.spliterash.core.annotations.ApiExtra
import ru.spliterash.core.annotations.ApiMutation
import ru.spliterash.core.annotations.Restrict
import ru.spliterash.core.annotations.Restricted

@ApiExtra(ProductCategory::class, mutations = [ApiMutation.UPDATE])
data class ProductCategoryUpdateExtra(
    val bumpPosition: Boolean = false,
    @Restricted(Restrict.WRITE)
    val forceUpperCase: Boolean = false,
)
