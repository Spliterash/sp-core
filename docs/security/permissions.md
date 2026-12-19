# Permissions

Every read and every write goes through one policy. Roles are YAML files that are checked **at build time** against the model the
code generator saw; a typo in a role fails `spCoreAssembleSchema`, not a request at night.

## The catalog

KSP generates, for every `@Api` entity, an object with one typed constant per permission, and a `GlobalPermission` for each
custom operation:

| Key | Meaning |
| --- | --- |
| `Type.read` / `Type.list` | read one row / list rows (`list` cannot depend on a row) |
| `Type.create` / `update` / `delete` | the mutations (`delete` is also checked per row) |
| `Type.history` | the Envers history of an `@Audited` entity |
| `Type.relations.<field>` | a connection to the children (unconditional) |
| `Type.queries.<name>`, `Type.subscriptions.<name>` | `@ApiQuery` / `@ApiSubscription` handlers (unconditional) |
| `Type.actions.<fn>` | an `@Action` method of the entity |
| `Type.fields.<f>.read` / `.write` | a `@Restricted` field |
| `global.<fn>` | an operation that belongs to no entity |

Code asks for a permission by constant (`AccountPermissions.UPDATE`), never by string. `@PreAuthorize`, `@PostAuthorize` and
`@Secured` are rejected by the build. The catalog has a hash; the compiled policy in `manifest.json` carries it and the application
refuses to start when the two differ.

## Roles

`src/main/resources/roles/<name>.yml`, one role per file, `role:` must equal the file name. Several roles of a caller are merged:
a grant is the OR of the roles, and an unconditional grant absorbs conditional ones. Every caller has `anonymous`.

```yaml
role: default
extends: [anonymous]
grants:
  Account:
    read: true
    update: id == $currentAccountId
    relations: { ownSettings: true }
    fields:
      mail: { read: id == $currentAccountId, write: id == $currentAccountId }
  AccountSetting:
    read: account.id == $currentAccountId
    subscriptions: { accountSettingChanged: true }
```

An admin lists every key it should have (there is no `*`), including `global:` entries such as `scheduleOperation`:

```yaml
role: admin
extends: [moderator]
grants:
  Product: { create: true, read: true, list: true, update: true, delete: true, actions: { discount: true } }
global:
  scheduleOperation: true
  cancelScheduledOperation: true
```

The build reports **all** mistakes at once, each as `roles/default.yml:26:5: unknown key 'read2' …`: duplicate keys, an unknown
role in `extends` or a cycle, an unknown entity, field or permission, a condition on a permission that cannot have one, `false`,
an empty grant, a grant for a public field, a mutation or subscription that no permission covers.

## Conditions

A condition is a boolean over the row (or the row being written):

```
account.id == $currentAccountId and active == true
price >= 100
state in ['OPEN', 'PAID']  or  owner is null
not (deletedAt is not null)
```

* operands: a path through to-one relations, a literal (string, number, boolean), `$currentAccountId`, `$now`;
* operators: `== != < <= > >=`, `in [...]`, `is null`, `is not null`, `and`, `or`, `not`, parentheses;
* the path and the types of both sides are checked against the entity model when the project is built;
* evaluation is three-valued (a null in the path makes a comparison *unknown*, and unknown denies);
* the same condition is evaluated in memory (a row already loaded) and compiled to SQL through `CriteriaBuilder` (a list, a search,
  a connection). A test runs both over the same rows on PostgreSQL and requires the same answer.

Runtime values are bound parameters, never inlined into SQL.

## What a denial looks like

An anonymous caller gets `UNAUTHORIZED`, an authenticated one `FORBIDDEN`; `extensions.permission` names the permission.
A row the caller may not read is simply not there: not in a list, not in a connection, `null` from a reference, and
`NotFound` from a mutation.

`me { id roles permissions { key conditional } }` and `availablePermissions` tell a front end what the caller can do; they are computed by the same policy.

## Closed fields

`@Restricted` on a field makes it invisible without `fields.<f>.read` (it is `null` in the response, absent from filters, orders,
aggregations and history snapshots) and, for an `@Input` field, unwritable without `fields.<f>.write`. A filter or order by a closed
field needs an **unconditional** grant, so a row-dependent grant cannot leak the value through a sort.

## Acting as an account

Work that has no request (a scheduled operation, a job) runs with `SecurityContexts.runAs(accountId) { ... }`: the account's roles are
loaded at that moment, so a revoked right stops a scheduled operation. A missing account is denied.

```kotlin
securityContexts.runAs(accountId) { updateProduct(id, input) }
```

## Keycloak (`sp-core-keycloak`)

Add the module and configure the issuer:

```yaml
spring.security.oauth2.resourceserver.jwt.issuer-uri: https://sso.example.com/realms/game
sp-core:
  keycloak:
    audience: backend            # required in the token's aud
    role-clients: [admin]        # roles of these clients count besides the realm roles
    admin:                       # optional Admin API client; no client-id, no bean
      base-url: https://sso.example.com
      realm: game
      client-id: backend
      client-secret: ${KEYCLOAK_SECRET}
```

* no token is an anonymous caller; a bad token (expired, wrong `aud`, wrong key, `sub` not a UUID) is **401** even for an operation
  anonymous may run;
* roles come from `realm_access.roles` and `resource_access.<client>.roles`; `PrincipalResolver.fromJwt` turns them into the
  principal (replace the bean to add data of your own, such as the account row);
* the WebSocket takes `{"Authorization": "Bearer …"}` from the payload of `connection_init`; an invalid token closes the connection
  with code **4401**, and so does the `exp` of a valid one;
* `KeycloakAdminClient.findUser(id)` returns `null` for 404, throws `KeycloakUnavailableException` on a timeout, a server error or
  a refused token. Tokens of the client-credentials grant are fetched by Spring Security's OAuth2 client and cached until they expire.

### `app.insecure`

`app.insecure=true` replaces the verification of tokens by reading them unsigned, so a development environment needs no Keycloak.
The application **does not start** with it unless the profile `dev` or `local` is active (the check runs before the data source and the
port). Never set it in production configuration.

## Testing

`:sp-core-test` signs tokens with its own key: `graphql.asAnonymous()` and `graphql.asAccount(id, listOf("moderator"))` run requests as
that caller. `PolicyTest`, `SecurityTest` and `ReferenceAccessTest` of `sp-core-example` are runnable examples of every rule above.
