# Errors

API errors are exceptions. Their classes are the single source of truth for the GraphQL error contract.

```
ApiException (sealed)
  CommonErrorException    standard errors, GraphQL interface CommonError
  DomainErrorException    errors of the business domain, GraphQL interface DomainError
```

Every error type implements `ApiError` (`code: String!`, `message: String!`). A direct subclass of `ApiException` outside
the module does not compile (`SealedApiExceptionTest`).

## Naming

The GraphQL type name is the class simple name without the `Exception` suffix; the code is the type name in UPPER_SNAKE.
The rules are covered by `ErrorNamesTest` on `error-names.csv`:

| Class | Type | Code |
| --- | --- | --- |
| `NoMoneyException` | `NoMoney` | `NO_MONEY` |
| `HTTPTimeoutException` | `HTTPTimeout` | `HTTP_TIMEOUT` |
| `Nested.Inner` | `Inner` | `INNER` |

## Example

From `sp-core-example`:

```kotlin
class NoMoneyException : DomainErrorException("Not enough money")
class WalletNotFoundException : CommonErrorException("Wallet not found")

operator fun invoke(walletId: UUID, amount: Int): Wallet {
    val wallet = wallets.find(walletId) ?: throw WalletNotFoundException()
    if (wallet.balance < amount) throw NoMoneyException()
    ...
}
```

The mutation `charge` calls this case and declares nothing. The pipeline derives:

```graphql
union ChargeResult = Wallet | NoMoney | WalletNotFound

type NoMoney implements ApiError & DomainError { code: String! message: String! }
```

See [build pipeline](build-pipeline.md) for the rules and `sp-core-example/build/sp-core/schema.graphqls` (the output of `spCoreAssembleSchema`) for the full output.

## Standard errors

| Class | Type | Fields |
| --- | --- | --- |
| `NotFoundException(type, id)` | `NotFound` | `type`, `id` |
| `VersionConflictException(type, id, currentVersion)` | `VersionConflict` | `currentVersion`, `current` |
| `ValidationFailedException(violations)` | `ValidationFailed` | `violations { path code message }` |
| `HasReferencesException(groups)` | `HasReferences` | `references { type field count ids }` |
| `BulkFailedException(items)` | `BulkFailed` | `items { id error }` |
| `IllegalTransitionException` | `IllegalTransition` | `event`, `from`, `failedGuards` |

Unions are inferred, not declared: the Gradle plugin follows the bytecode from each mutation through the generated code, hooks,
actions and cases, collecting every `ApiException` that can be thrown (`catch` that does not rethrow removes it; abstract types
are a build error). `build/sp-core/error-inference.txt` shows the members of every operation; a `throw` of a value the analysis cannot
resolve to a class is a build warning.

At runtime a thrown `ApiException` that is in the union of its operation is returned as the member and the transaction rolls
back. One that is not (the analysis could not see it) is logged at ERROR with the stack trace and returned as
`INTERNAL_ERROR`; `FORBIDDEN`, `UNAUTHORIZED`, `BAD_REQUEST`, `INVALID_CURSOR` and `QUERY_TOO_COMPLEX` are ordinary GraphQL errors.
A custom error gets its fields from a generated `ErrorFields` serializer (no reflection).
