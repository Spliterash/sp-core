package ru.spliterash.core.meta

import jakarta.persistence.MappedSuperclass
import ru.spliterash.core.data.entity.BaseEntity

/**
 * Base class of a meta: an optional typed extension of [H], at most once per holder. The subclass declares the holder column,
 * which must be unique, and is marked `@Meta(holder = …)`:
 *
 * ```
 * @Entity @Meta(holder = Item::class, mutations = true)
 * class ItemWeaponMeta : MetaEntity<Item>() {
 *     @ManyToOne(fetch = FetchType.LAZY, optional = false)
 *     @JoinColumn(unique = true, foreignKey = ForeignKey(name = "fk_item_weapon_meta_holder"))
 *     override lateinit var holder: Item
 * }
 * ```
 */
@MappedSuperclass
abstract class MetaEntity<H : BaseEntity> : BaseEntity() {
    abstract var holder: H
}
