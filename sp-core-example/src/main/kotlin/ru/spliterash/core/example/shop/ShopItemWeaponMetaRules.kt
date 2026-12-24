package ru.spliterash.core.example.shop

import org.springframework.stereotype.Component

@Component
class ShopItemWeaponMetaRules : ru.spliterash.core.validation.Rules<ShopItemWeaponMeta>({
    text(ShopItemWeaponMetaPaths.weapon) { it.notBlank() }
})
