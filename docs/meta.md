# Meta

A meta is an optional typed extension of an entity (the *holder*): a weapon for an item, a lifetime, the error of a payment. A holder has
at most one meta of each type, the database guarantees it with a unique `holder_id`. A meta is a JPA entity with its own table that
extends `MetaEntity<Holder>` and is marked `@Meta`:

```kotlin
// include: sp-core-example/src/main/kotlin/ru/spliterash/core/example/shop/ShopItemWeaponMeta.kt#shop-item-weapon-meta
@Entity
@Audited
@Meta(holder = ShopItem::class, mutations = true)
class ShopItemWeaponMeta : MetaEntity<ShopItem>() {
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(unique = true)
    override lateinit var holder: ShopItem

    @Input
    lateinit var weapon: String

    @Input
    var damage: Int = 0
}
```

```kotlin
// include: sp-core-example/src/main/kotlin/ru/spliterash/core/example/shop/ShopItemExpireMeta.kt#shop-item-expire-meta
@Entity
@Audited
@Meta(holder = ShopItem::class, mutations = true)
class ShopItemExpireMeta : MetaEntity<ShopItem>() {
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(unique = true)
    override lateinit var holder: ShopItem

    @Input
    var days: Int = 30
}
```

```kotlin
// include: sp-core-example/src/main/kotlin/ru/spliterash/core/example/shop/ShopPurchaseErrorMeta.kt#shop-purchase-error-meta
/** Closed and without mutations: written by the application's own code, read only with `fields.errorMeta.read` on the purchase. */
@Entity
@Meta(holder = ShopPurchase::class, restricted = true)
class ShopPurchaseErrorMeta : MetaEntity<ShopPurchase>() {
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(unique = true)
    override lateinit var holder: ShopPurchase

    lateinit var reason: String

    var reasonCode: Int = -1
}
```

`@Meta(holder, mutations = false, restricted = false)` and the rules of the build:

- the holder is an `@Api` entity; the meta declares the `holder` column with `@JoinColumn(unique = true)`;
- two metas of one holder must not give the same field name, and the name must not be a property of the holder;
- a meta of an `@Audited` holder is `@Audited` too: its revisions go to the change group of the operation on the holder;
- `mutations = true` needs `ApiMutation.UPDATE` on the holder.

## Schema

The holder gets the field `<name>Meta` (the class name without the holder's name, `ShopItemWeaponMeta` → `weaponMeta`; `null` when absent),
`metas: [<Holder>Meta!]!` over `union <Holder>Meta`, the directive `@meta(types: […])` and the filter `has<Name>Meta: Boolean`
(`hasWeaponMeta: true`, one `IN` condition of the list query). A meta has no queries and no CRUD of its own, and no permissions of
its own: it is read with its holder.

Reading is batched: a page of holders costs one query per requested meta type, `metas` one per declared type, and a holder whose meta is
not selected costs none.

## Mutations

Only with `mutations = true`: `attach<Meta>(input: { <holder>Id, ...fields of the meta })`, `update<Meta>(<holder>Id, expectedVersion, input)` and
`detach<Meta>(input: { <holder>Id, expectedVersion })` (returns the holder). All need the permission `update` of the holder, with its condition.
A second `attach` is `ValidationFailed` with `path: ["<holder>Id"]` and the code `META_ALREADY_ATTACHED`; a missing meta is
`NotFound` with the type of the meta; the version is the version of the meta, the version of the holder never changes.

## Closed meta

`@Meta(restricted = true)`: the meta is returned only to a role that has `fields.<name>Meta.read` on the holder (`fields: { errorMeta: { read: … } }`).
Without it the field is `null` with a `FORBIDDEN` error and `metas` leaves the meta out.

## From code

`MetaService` (`find`, `attach`, `update`, `detach`) works in the transaction of the caller:

```kotlin
val weapon = metas.find<ShopItemWeaponMeta>(item)
metas.attach(ShopItemWeaponMeta().also { it.holder = item; it.weapon = "bow" })
```

`MetaAttached`, `MetaUpdated` and `MetaDetached` (Spring events, synchronous, after the flush) are published by the service and by the API
mutations alike, so a listener sees every change of a meta.

## Deleting the holder

The metas are deleted with the holder through the ORM, in the same transaction, so the audit records both deletions in one revision.
