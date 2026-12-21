package ru.spliterash.core.example.api

import org.springframework.stereotype.Component
import ru.spliterash.core.annotations.DeleteHooks
import ru.spliterash.core.annotations.Patch
import ru.spliterash.core.annotations.UpdateHooks
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

@Component
class ProductCategoryHooks :
    UpdateHooks<ProductCategory, ProductCategorySnapshot, UpdateProductCategoryInput>,
    DeleteHooks<ProductCategory, DeleteProductCategoryInput> {

    val events = CopyOnWriteArrayList<String>()

    override fun beforeLoadUpdate(id: UUID, input: UpdateProductCategoryInput) {
        events += "beforeLoadUpdate:$id"
    }

    override fun beforeApplyUpdate(entity: ProductCategory, input: UpdateProductCategoryInput) {
        events += "beforeApplyUpdate:${entity.name}:nameSet=${input.name is Patch.Set}"
    }

    override fun beforeUpdate(entity: ProductCategory, before: ProductCategorySnapshot, input: UpdateProductCategoryInput) {
        if (input.extra.bumpPosition) entity.position += 10
        if (input.extra.forceUpperCase) entity.name = entity.name.uppercase()
        events += "beforeUpdate:${before.name}->${entity.name}"
    }

    override fun afterUpdate(entity: ProductCategory, before: ProductCategorySnapshot, input: UpdateProductCategoryInput) {
        events += "afterUpdate:${entity.version}:bump=${input.extra.bumpPosition}"
    }

    override fun beforeLoadDelete(id: UUID, input: DeleteProductCategoryInput) {
        events += "beforeLoadDelete:$id:reason=${input.extra.reason}"
    }

    override fun beforeDelete(entity: ProductCategory, input: DeleteProductCategoryInput) {
        events += "beforeDelete:${entity.name}:reason=${input.extra.reason}"
    }

    override fun afterDelete(entity: ProductCategory, input: DeleteProductCategoryInput) {
        events += "afterDelete:${entity.name}:reason=${input.extra.reason}"
    }
}
