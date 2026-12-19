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

See [build pipeline](build-pipeline.md) for the rules and `sp-core-example/schema.graphqls` for the full output.

Specific exceptions (not found, version conflict, validation failed, illegal transition, has references) are *planned*:
changes `sp-core-data` and `sp-core-api`.
