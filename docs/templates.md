# Templates

A template makes a set of entities from a few parameters: the levels of a battle pass from a start, a period and an end; the items of a kit
from a prefix and a count. The entities it made are *generated*: they stay ordinary entities (their own CRUD, rules, filters, audit), and
the template only remembers which node of its graph each of them came from. Editing a generated entity by hand is allowed and is kept
as an *override*; applying the template again never destroys it unasked.

The pieces:

- a **template** (`@Template` on a `TemplateDefinition<Params, Settings>`): the code that turns parameters and settings into a graph of
  nodes with stable keys;
- an **instance** (`<Name>TemplateInstance`): a row with the parameters of one use of the template, with a status `NEVER_APPLIED`,
  `UP_TO_DATE` or `STALE`; saving it writes none of the generated entities;
- the **settings** of the template (`<Name>TemplateSettings`): one versioned row per template with the values every instance shares;
- a **templated entity** (`@Templated` with a `TemplateLink`): the type the template generates;
- the **plan** (`templatePlan`) and the **apply** (`applyTemplate`): what would change, and the change itself.

## Declaring

```kotlin
// include: sp-core-example/src/main/kotlin/ru/spliterash/core/example/shop/ShopTier.kt#shop-tier
/** A level of a shop: what the templates `ShopTierRepeat` and `ShopTierExpire` generate. */
@Entity
@Audited
@Api(mutations = [ApiMutation.CREATE, ApiMutation.UPDATE, ApiMutation.DELETE, ApiMutation.RESTORE], bulk = true)
@Templated
class ShopTier : BaseEntity() {
    @Input
    @Audited(targetAuditMode = RelationTargetAuditMode.NOT_AUDITED)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
        lateinit var shop: Shop

    @Input
    var level: Int = 0

    @Input
    var content: String = ""

    @Input
    var condition: String? = null

    @Embedded
    var templateLink = TemplateLink()
}
```

```kotlin
// include: sp-core-example/src/main/kotlin/ru/spliterash/core/example/shop/ShopTierRules.kt#shop-tier-rules
@Component
class ShopTierRules : ru.spliterash.core.validation.Rules<ShopTier>({
    text(ShopTierPaths.content) { it.notBlank() }
})
```

```kotlin
// include: sp-core-example/src/main/kotlin/ru/spliterash/core/example/shop/TierRepeatParams.kt#tier-repeat-params
data class TierRepeatParams(
    @EntityReference(target = Shop::class) val shopId: UUID,
    val startLevel: Int,
    val period: Int,
    val endLevel: Int,
    val content: String,
)
```

```kotlin
// include: sp-core-example/src/main/kotlin/ru/spliterash/core/example/shop/TierRepeatSettings.kt#tier-repeat-settings
data class TierRepeatSettings(val condition: String = "none")
```

```kotlin
// include: sp-core-example/src/main/kotlin/ru/spliterash/core/example/shop/TierRepeatTemplate.kt#tier-repeat-template
/** A level every `period` levels; `content` is the parameter of the instance, `condition` the setting of the template. */
@Component
@Template(name = "ShopTierRepeat", revision = 1, generates = [ShopTier::class])
class TierRepeatTemplate : TemplateDefinition<TierRepeatParams, TierRepeatSettings> {
    override fun defaultSettings() = TierRepeatSettings()

    override fun GraphBuilder.desiredGraph(params: TierRepeatParams, settings: TierRepeatSettings) {
        for (level in params.startLevel..params.endLevel step params.period) node<ShopTier>("level:$level") {
            matchBy(ShopTier::shop, ShopTier::level)
            set(ShopTier::shop, lookup(Shop::id to params.shopId))
            set(ShopTier::level, level)
            bind(ShopTier::content, TierRepeatParams::content)
            bind(ShopTier::condition, TierRepeatSettings::condition)
        }
    }

    override fun violations(params: TierRepeatParams) =
        if (params.period <= 0) listOf(Violation(listOf("period"), "positive", "the period must be positive")) else emptyList()
}
```

```kotlin
// include: sp-core-example/src/main/kotlin/ru/spliterash/core/example/shop/TierExpireParams.kt#tier-expire-params
data class TierExpireParams(@EntityReference(target = Shop::class) val shopId: UUID, val levels: List<Int>, val content: String)
```

```kotlin
// include: sp-core-example/src/main/kotlin/ru/spliterash/core/example/shop/TierExpireSettings.kt#tier-expire-settings
data class TierExpireSettings(val condition: String = "expire")
```

```kotlin
// include: sp-core-example/src/main/kotlin/ru/spliterash/core/example/shop/TierExpireTemplate.kt#tier-expire-template
/** The listed levels with one content; it competes with `ShopTierRepeat` for the same places. */
@Component
@Template(name = "ShopTierExpire", revision = 1, generates = [ShopTier::class])
class TierExpireTemplate : TemplateDefinition<TierExpireParams, TierExpireSettings> {
    override fun defaultSettings() = TierExpireSettings()

    override fun GraphBuilder.desiredGraph(params: TierExpireParams, settings: TierExpireSettings) {
        for (level in params.levels) node<ShopTier>("level:$level") {
            matchBy(ShopTier::shop, ShopTier::level)
            set(ShopTier::shop, lookup(Shop::id to params.shopId))
            set(ShopTier::level, level)
            bind(ShopTier::content, TierExpireParams::content)
            bind(ShopTier::condition, TierExpireSettings::condition)
        }
    }
}
```

```kotlin
// include: sp-core-example/src/main/kotlin/ru/spliterash/core/example/shop/ItemKitParams.kt#item-kit-params
data class ItemKitParams(val prefix: String, val count: Int)
```

```kotlin
// include: sp-core-example/src/main/kotlin/ru/spliterash/core/example/shop/ItemKitSettings.kt#item-kit-settings
data class ItemKitSettings(val weapon: String = "sword", val damage: Int = 10)
```

```kotlin
// include: sp-core-example/src/main/kotlin/ru/spliterash/core/example/shop/ItemKitTemplate.kt#item-kit-template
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
```

- `@Template(name, revision, generates)`: the name is the API name (`ShopTierRepeat` gives `ShopTierRepeatTemplateInstance`,
  `ShopTierRepeatTemplateParams`, `ShopTierRepeatTemplateSettings`); raise `revision` when the code of the template changes the graph, and
  every applied instance of the old revision becomes `STALE` on the next start. A parameter or setting class must not be called
  `<Name>TemplateSettings` or `<Name>TemplateParams`: the generated types have these names.
- the parameters and the settings are data classes; an id of an entity is marked `@EntityReference` and checked when the instance is saved;
  `violations(params)` and `settingsViolations(settings)` are the rules of the template (path `params…` or `settings…`).
- `generates` lists `@Templated` `@Api` entities; the build fails otherwise, with the names of the template and the class.
- the graph: `node<Type>(key) { … }` with `set(property, value)` (a value computed by the template), `bind(property, Params::field)` (a value read
  from a parameter or a setting: only these can be pushed back, see below), `lookup(Type::property to value)` (an existing entity),
  `ref(key)` (another node of the instance), `matchBy(...)` (the natural key by which a manual entity of the same place is found) and
  `meta<Meta> { … }`. A key must be unique in the instance and computed only from the parameters and the settings, so changing
  `endLevel` keeps the keys of the levels that stay. A duplicate key, a cycle of `ref`, a type outside `generates` and a missing
  `ref` fail the plan with the name of the template and the key. Creation follows the references, deletion goes the other way.

The generated entities carry `@Embedded var templateLink = TemplateLink()`: the instance, the key and the list of overridden fields.
The static SQL of the build makes the link all or nothing and a key unique within an instance (`templated_<table>.sql`).

## Settings

Every template has one settings row, written on the first start with `defaultSettings()` and left alone afterwards. They are read and
changed like any entity (`updateShopTierRepeatTemplateSettings(id, expectedVersion, input)`); a change makes every applied
instance of the template `STALE` in the change group of the change itself.

## Instances

`create|update<Name>TemplateInstance` and `delete<Name>TemplateInstance(input: { id, expectedVersion, mode })`; the rules of the template run when it is saved
and a violation has the path `["params", …]`. Changing the parameters of an applied instance makes it `STALE`; a hand edit of a generated
entity does not. `delete` with `UNLINK` keeps the entities without the template, with `DELETE_GENERATED` removes them and their metas, and answers
`TemplateConflict` with the keys when one of them has overrides.

Every instance has a paged connection `generated<Type>s` on the generated types.

## Overrides

A write through the API of a generated entity (`updateX`, `bulkUpdateX`, the mutations of its metas) that changes a field the template sets adds the
field to `templateLink.overrides` (a field of a meta is `weaponMeta.damage`, a detached meta `weaponMeta`); a value equal to the template's is
not an override. `templateLink { key overrides instance fields { field value overridden reversible } }` shows the value by the template and whether
the field can be pushed back.

| Action | Does |
| --- | --- |
| `revert<Type>ToTemplate(input: { id, expectedVersion, fields })` | puts the fields (all overridden ones without `fields`) back to the value of the template |
| `bulkRevert<Type>ToTemplate(input: { items, fields })` | the same for many entities, all or none, one change group |
| `unlink<Type>FromTemplate` | the entity keeps its values and leaves the template; its key is *excluded* and the plan will not make it again |
| `push<Type>OverrideToTemplate(input: { id, expectedVersion, field })` | writes the override into the parameter or the setting the field is `bind`-ed to and makes the instances `STALE`; a field the template computes is `TEMPLATE_FIELD_NOT_REVERSIBLE` |
| `restoreTemplateKeys(input: { instanceId, expectedVersion, keys })` | the excluded keys come back into the plan |

Deleting a generated entity excludes its key too. The overrides are tracked by the generated CRUD, so a change that bypasses it (SQL, an own case that
writes the entity directly) is not an override.

## Plan and apply

`templatePlan(instanceId)` reads, writes nothing, and costs the same number of queries for 10 and for 200 nodes. Its items are `CREATE`, `UPDATE` (with the
changes `field: from → to`, an overridden field flagged), `DELETE`, `SKIP` (the only differences are overridden), `EXCLUDED` and `CONFLICT` with a reason:
`DELETE_OVERRIDDEN` (the node is gone but the entity has overrides), `SLOT_UNMANAGED` (a manual entity sits in the place, its id is `occupantId`),
`SLOT_FOREIGN` (the place belongs to another instance), `REFERENCE_MISSING`. The `fingerprint` covers the instance, the settings, the revision, the generated entities,
their metas and the lookups.

`applyTemplate(input: { instanceId, fingerprint, items })` computes the plan again in a locked transaction; another fingerprint is `VersionConflict` and nothing is written. Without
`items` the `CREATE`, `UPDATE` (but not the overridden fields) and `DELETE` run and the conflicts are skipped and listed in `skipped`. A choice per key:

| Choice | For | Does |
| --- | --- | --- |
| `skip: true` | any item | leaves it, the instance stays `STALE` |
| `overwriteFields: [...]` | `UPDATE`, `SKIP` | writes the template's value into the overridden fields and drops the override |
| `resolve: UNLINK \| DELETE` | `DELETE_OVERRIDDEN` | keeps the entity without the link, or deletes it |
| `takeover: true` | `SLOT_UNMANAGED`, `SLOT_FOREIGN` | links the entity to the instance, its differing fields become overrides; from another instance the key is excluded there |

A choice that does not fit the item is `ValidationFailed` with the path `["items", index, field]`. The writes go through the generated CRUD (rules, hooks, events and audit
run); a violation of one item is `ValidationFailed` with the path `["items", key, field]` and nothing is created. One apply is one transaction, so one change group.
`bulkApplyTemplates(input: { items })` applies many instances, all or none (`BulkFailed`).

`applyTemplate` and `bulkApplyTemplates` can be scheduled with `scheduleOperation`: the fingerprint is the guard, so an apply planned for 03:00 fails with
`VERSION_CONFLICT` when the data changed in between, and runs as its author otherwise.

## Rights

The instance has the rights of its type; `actions.apply` of the instance type is needed for the plan and the apply (and the right to create, update and delete the generated
types, as the apply writes through their CRUD); the settings have `read` and `update` of their type; `revertToTemplate`, `unlinkFromTemplate`, `pushOverrideToTemplate` are actions
of the generated type, and a push into the settings also needs `update` of them.

## Metrics and start

`sp.template.plan` and `sp.template.apply` are timers tagged `template` and `outcome` (`success`, `rejected`, `error`). The start fails when the database has a template the code does not know.
The application lists `ru.spliterash.core.templates` in `spCore.migrations.basePackages`.
