package ru.spliterash.core.example.api

import ru.spliterash.core.annotations.DomainErrorException

/** Domain error of the product hooks: code `CATEGORY_FROZEN`, type `CategoryFrozen`. */
class CategoryFrozenException(val category: String) : DomainErrorException("Category $category does not accept products")
