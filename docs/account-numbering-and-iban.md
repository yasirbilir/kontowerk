# Account numbering and IBAN generation

> **Simulation only.** KontoWerk is a learning and portfolio project. The bank code below is
> fictional and the generated IBANs, while mathematically valid, are **not** real, assignable
> bank accounts and must not be used with actual banks or payment systems.

## Customer number vs. account number

| | Identifies | Cardinality |
|---|---|---|
| Customer number | a customer (person or company) | one per customer |
| Account number | a bank account | one per account; a customer may own many accounts |

The two are independent. The customer number is never used as the account number, otherwise a
customer could not own a second account and account numbers would leak customer identity.
Customer numbers have 10 digits and come from their own sequence (`customer_number_seq`, starting at
`1000000000`) in the customer module. Accounts reference their owner by the technical
`UUID customerId`, not by the customer number. That customer must exist and be `ACTIVE` when the
account is opened.

## KontoWerk numbering configuration

| Setting | Value |
|---|---|
| Country code | `DE` |
| Bank code (BLZ) | `10020030` (fictional, not an assigned bank code) |
| Branch code | `001` |
| Account number length | 10 digits |

Account number = **3-digit branch code + 7-digit serial number**

```text
branch 001 + serial 0000001  →  account number 0010000001
branch 001 + serial 0000002  →  account number 0010000002
```

The serial number range per branch is `1..9,999,999`. Exceeding it fails with an
`IllegalStateException`; numbers are never wrapped around or reused.

## German IBAN structure

```text
DE  66  10020030  0010000001
│   │   │         └─ account number (10 digits)
│   │   └─ bank code / BLZ (8 digits)
│   └─ check digits (2 digits, MOD-97)
└─ country code
```

The BLZ and the account number together form the BBAN (18 digits). Total IBAN length: 22.

## MOD-97 check-digit calculation (ISO 13616)

Example: BLZ `10020030`, account number `0010000001`.

1. BBAN = BLZ + account number = `100200300010000001`
2. Append country code and placeholder check digits `00`: `100200300010000001DE00`
3. Replace letters with numbers (A=10 … Z=35, so D=13, E=14): `100200300010000001131400`
4. Remainder of that number modulo 97 = `32`
5. Check digits = 98 − 32 = `66` (always padded to two digits)
6. IBAN = `DE` + `66` + BBAN = **`DE66100200300010000001`**

Verification works the other way round: move the first four characters to the end, replace
letters, and the remainder modulo 97 must be `1`. The `Iban` value object performs this
verification on every IBAN, including generated ones. The calculation uses `BigInteger`;
floating-point types are never used.

## Code structure

| Responsibility | Class | Layer |
|---|---|---|
| Ask for a new IBAN | `IbanGenerator` (port) | application |
| Validate an IBAN | `Iban` | domain |
| Hand out unique serial numbers | `AccountNumberSequence`; `InMemoryAccountNumberSequence` (default profile), `JdbcAccountNumberSequence` (`postgres` profile) | infrastructure |
| BLZ, branch code, account-number format and range | `BankNumberingPolicy` | infrastructure |
| MOD-97 check digits | `GermanIbanCalculator` | infrastructure |
| Combine the above | `KontoWerkIbanGenerator` (adapter) | infrastructure |
| Spring wiring | `AccountConfiguration`; `PostgresPersistenceConfiguration` (`postgres` profile) | infrastructure |

`OpenAccountService` only knows the `IbanGenerator` port. It does not know the BLZ, the branch
rules, MOD-97 or how serial numbers are allocated.

## Why allocation must be atomic

Two account-opening requests that run at the same time must never receive the same serial
number. A non-atomic "read current value, add one, write back" would let both requests read
the same value and produce the same account number and IBAN. The in-memory sequence uses
`AtomicLong.getAndIncrement()`, which hands out each value exactly once across threads.

`OpenAccountService` additionally checks `existsByIban` and the repository rejects a second
account with an already assigned IBAN. These checks are a defensive layer, not the primary
uniqueness mechanism.

## Why the `postgres` profile uses a PostgreSQL sequence

The in-memory sequence guarantees uniqueness only **inside one running JVM**:

- it restarts at `1` after every application restart, so numbers would be reused once
  accounts are persisted;
- several application instances each have their own counter, so they would hand out the
  same numbers.

With persistence, allocation therefore moves to the database: in the `postgres` profile,
`JdbcAccountNumberSequence` calls `nextval('account_number_serial_seq')`, which is atomic,
durable and shared by all instances, backed by the unique constraint on the IBAN column.
Only the `AccountNumberSequence` implementation changes; the generator, the application layer
and the domain stay as they are. `nextval` is not transactional, so a failed account opening
leaves a gap in the numbers, which is acceptable. When the sequence reaches `9999999` it is
exhausted (`NO CYCLE`) and `nextValue()` throws `IllegalStateException`. The default profile
keeps the in-memory sequence.

## Why this is a simulation

Real IBANs are derived from account numbers that a licensed bank allocates under its own,
officially assigned BLZ, often with a bank-specific account-number check method
(*Prüfziffernverfahren*). KontoWerk has no assigned BLZ and implements no bank-specific check
method. Its IBANs demonstrate the structure and the MOD-97 algorithm only.

## REST API: open an account

`POST /accounts` opens a new account through `OpenAccountService` and returns it.
Every request needs an access token from `POST /login`. What each role may do, and the answers `401` and
`403`, are described in the [README](../README.md#access-rights).

### Request

```bash
curl -i -X POST http://localhost:8080/accounts \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"customerId":"3f2c1a9e-8b4d-4e6f-9a12-5c7d8e9f0a1b"}'
```

| Field | Type | Required | Notes |
|---|---|---|---|
| `customerId` | UUID string | yes | id of the owning customer, who must exist and be `ACTIVE` |

### Successful response: `201 Created`

The `Location` header contains the path of the new account:

```http
HTTP/1.1 201 Created
Location: /accounts/24855468-9f3c-4106-b31f-f843f3b65c75
```

The body contains the account:

```json
{
  "accountId": "24855468-9f3c-4106-b31f-f843f3b65c75",
  "customerId": "3f2c1a9e-8b4d-4e6f-9a12-5c7d8e9f0a1b",
  "iban": "DE66100200300010000001",
  "balance": 0.00,
  "currency": "EUR",
  "status": "ACTIVE"
}
```

| Field | Type | Notes |
|---|---|---|
| `accountId` | UUID string | generated technical id of the account |
| `customerId` | UUID string | as sent in the request |
| `iban` | string | simulated KontoWerk IBAN without spaces (fictional BLZ, not a real bank account) |
| `balance` | JSON number | always two decimal places; `0.00` for a new account |
| `currency` | string | ISO 4217 code; always `EUR` for now |
| `status` | string | `ACTIVE`, `FROZEN` or `CLOSED`; `ACTIVE` for a new account |

### Error responses

Request errors (`400`, `409`, `415`, `422`) use RFC 9457 problem details
(`Content-Type: application/problem+json`). Unexpected server errors (`500`) use Spring Boot's
default error JSON. Neither contains stack traces. Example `400` body:

```json
{"detail":"Invalid request content.","status":400,"title":"Bad Request"}
```

| Status | When |
|---|---|
| `201 Created` | account opened |
| `400 Bad Request` | `customerId` missing or `null`, not a valid UUID, malformed JSON, or no body |
| `409 Conflict` | the request conflicted with a concurrent change; nothing was stored, so it can be retried |
| `415 Unsupported Media Type` | request body is not `application/json` |
| `422 Unprocessable Content` | the customer does not exist, is `BLOCKED` or is somebody else than the calling customer; all get the same answer, and no account number is used |
| `500 Internal Server Error` | unexpected server-side failure, e.g. the branch's account-number range is exhausted |

## REST API: get an account

`GET /accounts/{accountId}` returns an existing account in the same JSON format as `POST /accounts`.

```bash
curl -i http://localhost:8080/accounts/a5525955-6f1d-47c6-bf85-da643629fa6c \
  -H "Authorization: Bearer $TOKEN"
```

| Status | When |
|---|---|
| `200 OK` | account found; body as in the `201` response above |
| `400 Bad Request` | `accountId` is not a valid UUID |
| `404 Not Found` | no account with this id exists, or it belongs to somebody else |
| `409 Conflict` | the request conflicted with a concurrent change and can be retried |

Example `404` body (`application/problem+json`):

```json
{"detail":"Account 00000000-0000-0000-0000-000000000000 was not found","status":404,"title":"Not Found"}
```

## REST API: deposit money

`POST /accounts/{accountId}/deposits` adds money to an existing account through `DepositService`
and returns the account right after the deposit in the same JSON format as `POST /accounts`.

A deposit is independent of the numbering described above. The IBAN is generated once, when the
account is opened, and never changes; `DepositService` changes only the balance, records the deposit and uses neither
`IbanGenerator` nor `AccountNumberSequence`.

```bash
curl -i -X POST http://localhost:8080/accounts/a5525955-6f1d-47c6-bf85-da643629fa6c/deposits \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: 3b0d8f52-6c1e-4c0b-9a77-2f4e1d5c8a90' \
  -d '{"amount":25.50,"currency":"EUR"}'
```

| Field | Type | Required | Notes |
|---|---|---|---|
| `Idempotency-Key` (header) | UUID string | yes | created by the client, once per deposit; belongs to the account |
| `amount` | JSON number | yes | positive, at most 12 integer digits and 2 decimal places; never rounded |
| `currency` | string | yes | upper-case ISO 4217 code; must match the account's currency |

| Status | When |
|---|---|
| `200 OK` | money deposited, or already deposited by an earlier request with this key; the body contains the balance right after the deposit |
| `400 Bad Request` | header, `amount` or `currency` missing or invalid, malformed JSON, or `accountId` is not a valid UUID |
| `404 Not Found` | no account with this id exists, or it belongs to somebody else |
| `409 Conflict` | the request conflicted with a concurrent change; nothing was stored, so it can be retried |
| `415 Unsupported Media Type` | request body is not `application/json` |
| `422 Unprocessable Content` | the account is `FROZEN` or `CLOSED`, has another currency, or the key was already used for a deposit with another amount or currency |

Example `422` body (`application/problem+json`):

```json
{"detail":"currency mismatch: account is in EUR but amount is in USD","status":422,"title":"Unprocessable Content"}
```

## REST API: transfer money

`POST /accounts/{accountId}/transfers` moves money from the account in the path to another KontoWerk
account through `TransferService`. The target is found by its IBAN; other banks cannot be reached.
Both balances and the transfer record are stored in one transaction.

```bash
curl -i -X POST http://localhost:8080/accounts/a5525955-6f1d-47c6-bf85-da643629fa6c/transfers \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: 7c1f0c1e-6f0b-4f0e-9d55-0f6f7f0f2a11' \
  -d '{"targetIban":"DE39100200300010000002","amount":25.50,"currency":"EUR"}'
```

| Header or field | Type | Required | Notes |
|---|---|---|---|
| `Idempotency-Key` (header) | UUID string | yes | created by the client, once per transfer; belongs to the source account |
| `targetIban` | string | yes | valid German IBAN; spaces and lower case are allowed |
| `amount` | JSON number | yes | positive, at most 12 integer digits and 2 decimal places; never rounded |
| `currency` | string | yes | upper-case ISO 4217 code; must match both accounts |

Response body:

```json
{
  "transferId": "f9009826-17b8-4fdd-8798-c0deeb3f0a0c",
  "direction": "OUTGOING",
  "counterpartyIban": "DE39100200300010000002",
  "amount": 25.50,
  "currency": "EUR",
  "executedAt": "2026-12-27T18:46:36.232910Z"
}
```

| Status | When |
|---|---|
| `201 Created` | money transferred, or the same request was already carried out with this key; both give the same body |
| `400 Bad Request` | header or field missing or invalid, malformed JSON, or `accountId` is not a valid UUID |
| `404 Not Found` | the account in the path does not exist or belongs to somebody else |
| `409 Conflict` | the request conflicted with a concurrent change and stored nothing; send it again with the same key |
| `415 Unsupported Media Type` | request body is not `application/json` |
| `422 Unprocessable Content` | a rule rejects the transfer, see below |

| `detail` of a `422` response | Meaning |
|---|---|
| `insufficient funds` | the balance of the source account is too low |
| `cannot transfer: account is FROZEN` | the source account is not active; also with `CLOSED` |
| `currency mismatch: account is in EUR but amount is in USD` | the source account has another currency |
| `source and target account must be different` | `targetIban` is the IBAN of the source account |
| `the target account cannot receive this transfer` | the target does not exist, is not active or has another currency; deliberately not specified |
| `the idempotency key was already used for a different transfer` | same key, but another target, amount or currency |

## REST API: list transfers

`GET /accounts/{accountId}/transfers` returns the outgoing and incoming transfers of an account
through `GetTransferHistoryService`, newest first, as a JSON array in the format above. Deposits are
not included. Of the other account, only the IBAN is shown.

```bash
curl -i 'http://localhost:8080/accounts/a5525955-6f1d-47c6-bf85-da643629fa6c/transfers?page=0&size=20' \
  -H "Authorization: Bearer $TOKEN"
```

| Query parameter | Default | Allowed |
|---|---|---|
| `page` | `0` | `0` to `1000000` |
| `size` | `20` | `1` to `100` |

| Status | When |
|---|---|
| `200 OK` | list returned; `[]` if there are no transfers on this page |
| `400 Bad Request` | `accountId`, `page` or `size` is invalid |
| `404 Not Found` | no account with this id exists, or it belongs to somebody else |
| `409 Conflict` | the request conflicted with a concurrent change and can be retried |
