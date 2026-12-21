package ru.spliterash.core.example.shop

import org.springframework.stereotype.Component
import ru.spliterash.core.annotations.Template
import ru.spliterash.core.templates.GraphBuilder
import ru.spliterash.core.templates.TemplateDefinition

// region:item-kit-template
/** Items with a weapon meta; the weapon and its damage are settings of the template. */
@Component
@Template(name = "ShopItemKit", revision = 1, generates = [ShopItem::class])
class ItemKitTemplate : TemplateDefinition<ItemKitParams, ItemKitSettings> {
    override fun defaultSettings() = ItemKitSettings()

    override fun GraphBuilder.desiredGraph(params: ItemKitParams, settings: ItemKitSettings) {
        for (n in 1..params.count) node<ShopItem>("item:$n") {
            set(ShopItem::title, "${params.prefix} $n")
            meta<ShopItemWeaponMeta> {
                bind(ShopItemWeaponMeta::weapon, ItemKitSettings::weapon)
                bind(ShopItemWeaponMeta::damage, ItemKitSettings::damage)
            }
        }
    }
}
// endregion:item-kit-template
