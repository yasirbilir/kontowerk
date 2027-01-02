# KontoWerk

**A banking backend built the way real ones are structured: a modular monolith with clean architecture, rich domain objects and a REST API.**

![Java 21](https://img.shields.io/badge/Java-21-orange)
![Spring Boot 4.2](https://img.shields.io/badge/Spring%20Boot-4.2-brightgreen)
![Maven](https://img.shields.io/badge/build-Maven-blue)
![Tests](https://img.shields.io/badge/tests-JUnit%205%20%7C%20Testcontainers-success)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-17-blue)

KontoWerk is a learning and portfolio project. It focuses on getting the fundamentals of a
banking system right: money arithmetic without floating point, validated IBANs, explicit
account lifecycles, atomic account numbering and strict boundaries between business logic
and frameworks.

> **Simulation only.** KontoWerk uses a fictional bank code (BLZ `10020030`). Generated IBANs
> are mathematically valid but are **not** real bank accounts and must not be used with real
> banks or payment systems.

---

## Contents

- [Features](#features)
- [Architecture](#architecture)
- [Domain model](#domain-model)
- [REST API](#rest-api)
- [Getting started](#getting-started)
- [Configuration and profiles](#configuration-and-profiles)
- [Testing](#testing)
- [Roadmap](#roadmap)
- [Further documentation](#further-documentation)

---

## Features

- **Create and get a customer:** `POST /customers` registers an individual with a system-generated 10-digit customer number; `GET /customers/{customerId}` returns it.
- **Register:** `POST /registrations` creates a customer together with a user (email and password) in one transaction. The password is stored only as a BCrypt hash.
- **Login and access control:** `POST /login` returns a signed access token (JWT). Customers see and use only their own data and accounts; employees serve all customers. Failed logins are limited.
- **Open an account:** `POST /accounts` creates, for an existing `ACTIVE` customer, an `ACTIVE` EUR account with a zero balance and a system-generated IBAN, and returns its path in the `Location` header.
- **Get an account:** `GET /accounts/{accountId}` returns an existing account.
- **Deposit money:** `POST /accounts/{accountId}/deposits` adds an amount to an `ACTIVE` account. The balance, the deposit record and the ledger entries are stored together or not at all, concurrent deposits never overwrite each other, and an idempotency key makes repeated requests safe.
- **Transfer money:** `POST /accounts/{accountId}/transfers` moves money to another KontoWerk account, found by its IBAN. Both balances, the transfer record and the ledger entries are stored together or not at all, and an idempotency key makes repeated requests safe.
- **Transfer history:** `GET /accounts/{accountId}/transfers` lists outgoing and incoming transfers, newest first.
- **Double-entry ledger:** every deposit and transfer is also posted as balanced debit and credit entries that can never be changed, see [Ledger](#ledger).
- **Ledger reconciliation:** at startup and every 24 hours, the ledger is compared with all balances, deposits and transfers, and every difference is logged.
- **Money value object:** `BigDecimal` amounts, always two decimal places, banker's rounding (`HALF_EVEN`), no negative amounts, currency-safe `add` / `subtract`.
- **German IBAN value object:** normalization (whitespace, upper case with `Locale.ROOT`) and full ISO 13616 MOD-97 validation.
- **Account lifecycle:** `ACTIVE → FROZEN → CLOSED` with enforced rules: no deposits or withdrawals unless active, no overdraft, closing only with a zero balance.
- **Deterministic account numbering:** branch code + atomic serial number, German IBAN with calculated check digits, safe failure when the number range is exhausted.
- **Consistent errors:** RFC 9457 problem details (`application/problem+json`) without stack traces.

## Architecture

KontoWerk is a **modular monolith** organized **by feature**. Each module follows
**clean architecture / ports and adapters**. Dependencies always point inwards: the domain
knows nothing about Spring, JPA or HTTP.

```mermaid
flowchart LR
    client([HTTP client]) --> api

    subgraph account [account module]
        api["api<br/>AccountController, DTOs"]
        app["application<br/>OpenAccountService, GetAccountService, DepositService,<br/>TransferService, GetTransferHistoryService,<br/>ReconcileLedgerService<br/>ports: AccountRepository, DepositRepository,<br/>TransferRepository, LedgerRepository,<br/>LedgerDiscrepancyFinder, IbanGenerator, CustomerDirectory"]
        domain["domain<br/>Account, Deposit, Transfer, LedgerTransaction,<br/>Money, Iban, AccountStatus"]
        infra["infrastructure<br/>InMemoryAccountRepository, JpaAccountRepositoryAdapter<br/>InMemoryDepositRepository, JpaDepositRepositoryAdapter<br/>InMemoryTransferRepository, JpaTransferRepositoryAdapter<br/>InMemoryLedgerRepository, JpaLedgerRepositoryAdapter<br/>JdbcLedgerDiscrepancyFinder, LedgerReconciliationJob<br/>KontoWerkIbanGenerator, CustomerModuleDirectory,<br/>AccountConfiguration"]
    end

    customer["customer module<br/>same four layers<br/>Customer, CustomerNumber, CustomerStatus"]
    client --> customer
    infra -- "CustomerModuleDirectory" --> customer

    identity["identity module<br/>same four layers<br/>User, Email, PasswordHash, Role, UserStatus<br/>Spring Security, access tokens"]
    client --> identity
    identity -- "CustomerModuleRegistration" --> customer

    shared["shared<br/>TransactionRunner with its implementations,<br/>ConcurrencyConflictException, Caller, GlobalExceptionHandler"]

    api --> app
    app --> domain
    infra -. implements ports .-> app
    infra --> domain
    account --> shared
    customer --> shared
    identity --> shared
```

| Layer | Responsibility | Framework dependencies |
|---|---|---|
| `domain` | Entities, value objects and business rules | none, plain Java |
| `application` | Use cases and the ports they need | none, plain Java |
| `api` | HTTP endpoints, request/response DTOs, mapping | Spring Web, Bean Validation |
| `infrastructure` | Adapters for the ports and Spring wiring | Spring, JPA, Flyway |

### Project structure

```text
src/main/java/de/kontower/kontower
├── KontowerApplication.java
├── account
│   ├── api                     REST controller, request/response DTOs
│   ├── application             use cases, ports, application exceptions
│   ├── domain                  Account, Deposit, Transfer, ledger types, Money, Iban
│   └── infrastructure
│       ├── config              Spring bean wiring, scheduled ledger reconciliation
│       ├── customer            adapter to the customer module
│       ├── iban                account numbering and IBAN calculation
│       └── persistence         in-memory and PostgreSQL adapters
├── customer
│   ├── api                     REST controller, request/response DTOs
│   ├── application             use cases, ports, application exceptions
│   ├── domain                  Customer, CustomerNumber, CustomerStatus
│   └── infrastructure
│       ├── config              Spring bean wiring
│       └── persistence         in-memory and PostgreSQL adapters, customer numbers
├── identity
│   ├── api                     REST controller, request/response DTOs
│   ├── application             registration, login, first employee, ports, application exceptions
│   ├── domain                  User, Email, RawPassword, PasswordHash, Role, UserStatus
│   └── infrastructure
│       ├── config              Spring bean wiring
│       ├── customer            adapter to the customer module
│       ├── persistence         in-memory and PostgreSQL adapters
│       └── security            Spring Security, JWT, password hashing (BCrypt), login limits
└── shared                      used by all modules, never depends on one
    ├── application             TransactionRunner port, Caller, ConcurrencyConflictException
    ├── config                  wiring of the transaction runner
    ├── exception               global exception handler
    └── persistence             in-memory and PostgreSQL transaction runners, helpers for adapters
src/main/resources
├── application.properties              default profile (in-memory)
├── application-postgres.properties     PostgreSQL profile
└── db/migration                        Flyway migrations
```

Transfers are part of the `account` module, because a transfer changes two accounts in one
transaction. The ledger is there too, because only deposits and transfers write to it, in the same
transaction. The `customer` module knows neither accounts nor users; they refer to a customer, never
the other way round.

The `account` module asks for customers through its own port, `CustomerDirectory`, which only answers
whether a customer is active. The adapter `CustomerModuleDirectory` calls the use case
`GetCustomerService` of the `customer` module, never its repository or table. So only the
infrastructure layer of `account` depends on the other module, and the check is the same in both
profiles.

The `identity` module follows the same pattern: its port `CustomerRegistration` is implemented by
`CustomerModuleRegistration`, which calls `CreateCustomerService`. That use case joins the transaction of
the registration, so a customer and a user are stored together or not at all. Neither `customer` nor
`account` knows `identity`.

Access control is split in three, so that each rule is in the module it belongs to:

| Question | Where | Answer if not |
|---|---|---|
| Is there a valid token of an active user? | `SecurityConfiguration` in `identity`; closed by default | `401` |
| May this role do this at all? | `@PreAuthorize` at the controller method | `403` |
| Is it the caller's own data? | use case, with `Caller` from `shared` | `404`, as if it did not exist |

`Caller` only says "an employee" or "the customer with this id", and the id of the logged-in user. It is in
`shared`, because `account` and `customer` both need it and must not know `identity`.

## Domain model

### Account lifecycle

```mermaid
stateDiagram-v2
    [*] --> ACTIVE: open
    ACTIVE --> FROZEN: freeze()
    ACTIVE --> CLOSED: close() with zero balance
    FROZEN --> CLOSED: close() with zero balance
    CLOSED --> [*]
```

- Deposits and withdrawals are only allowed while the account is `ACTIVE`.
- A withdrawal or transfer can never make the balance negative.
- A transfer needs two different `ACTIVE` accounts in the same currency. All rules are checked before the first balance changes.
- `CLOSED` is final. Freezing a frozen account and closing a closed account do nothing.
- Account identity is based only on its id, so balance and status changes do not affect equality.

### Ledger

The ledger is the financial history: it shows **why** a balance is what it is. `Account.balance` stays the
current balance. All rules, such as "no overdraft", use it, and it is never calculated from the ledger. Both
are written in the same transaction, so for every account:

```text
balance = sum of CREDIT entries - sum of DEBIT entries
```

**Double entry.** One `LedgerTransaction` has at least two entries in one currency, and its debits equal its
credits. Money is never created or lost; it only moves between ledger accounts. For the bank, money in a
customer account is a debt, so `CREDIT` increases the balance of a customer and `DEBIT` decreases it.

| Type | `DEBIT` | `CREDIT` | Refers to | Initiated by |
|---|---|---|---|---|
| `DEPOSIT` | `COUNTER_CASH` | `CUSTOMER_DEPOSITS` of the account | the deposit | the employee |
| `TRANSFER` | `CUSTOMER_DEPOSITS` of the source | `CUSTOMER_DEPOSITS` of the target | the transfer | the customer |
| `OPENING_BALANCE` | `OPENING_BALANCE` | `CUSTOMER_DEPOSITS` of the account | nothing | nobody |

`COUNTER_CASH` and `OPENING_BALANCE` are technical accounts of the bank. They belong to no customer, and
the cash is simulated.

**All or nothing.** A deposit stores the new balance, the `Deposit` and the ledger transaction in one
transaction; a transfer stores both balances, the `Transfer` and the ledger transaction. If one of them
fails, all are rolled back, in both profiles. A repeated request with the same `Idempotency-Key` posts
nothing. Accounts are always saved before the ledger, so the ledger adds no new deadlock.

**Never changed.** A mistake would be corrected by another transaction in the opposite direction. In PostgreSQL:

- Triggers reject `UPDATE`, `DELETE` and `TRUNCATE` on both ledger tables.
- At commit, a deferred trigger checks the number of entries, the single currency and the balance of debits
  and credits. So nothing can be added to an old transaction either.
- Unique constraints allow only one ledger transaction per deposit and per transfer.

**Opening balances.** The ledger is younger than the accounts. Migration `V9` therefore posts one
`OPENING_BALANCE` for every account that has money at that moment, also for `FROZEN` ones. Older deposits
and transfers are not posted again, because their amounts are already included. New accounts start with
zero and need no opening balance.

**Reconciliation.** In the `postgres` profile, the application compares the ledger with all balances, deposits
and transfers when it starts and then every 24 hours. It only reads, writes every difference to the log as
`ERROR`, and never corrects anything. Older deposits and transfers, which are not in the ledger on purpose, are
marked by migration `V10` and not reported. See [Ledger reconciliation](docs/ledger-reconciliation.md).

### Customers

- A customer is an individual with a first name, a last name and a date of birth. Companies are not supported yet.
- The `UUID` is the technical identity. The **customer number** is a separate business identifier with exactly 10 digits. It comes from an atomic sequence starting at `1000000000`, is unique and can have gaps. It is easy to guess, so it never proves who somebody is.
- Names are stored without surrounding whitespace, at most 100 characters. The date of birth must be between `1900-01-01` and today (Europe/Berlin).
- A customer is `ACTIVE` or `BLOCKED`. A new customer is `ACTIVE`; there is no endpoint to change the status yet.
- A customer can exist without accounts and without a login.
- Every account belongs to exactly one customer. Only an existing `ACTIVE` customer can open an account. This is checked before an IBAN is generated, so a rejected request uses no account number.
- In PostgreSQL, the foreign key `fk_account_customer` also guarantees that the customer exists.
- Blocking a customer does not change existing accounts; they have their own status.

### Users

A user is a login, not a customer. It refers to a customer only by id.

| Role | Customer | Created by |
|---|---|---|
| `CUSTOMER` | exactly one; a customer has at most one user | self-registration |
| `EMPLOYEE` | none | the first one at startup, see [First employee](#first-employee); no endpoint yet |

- **Email:** trimmed and converted to lower case, unique in this form. **Only ASCII addresses are accepted**,
  so `jörg@example.de` is rejected. Unicode has different letters that look the same, which would make
  uniqueness unreliable. A domain with special characters can be entered in its ASCII form (`xn--...`).
- **Password:** at least 12 characters and at most 72 bytes in UTF-8, the limit of BCrypt; a letter such as
  `ü` needs two bytes. Only the BCrypt hash is stored. It is calculated before the transaction starts,
  because it is slow on purpose.
- Passwords, hashes and email addresses are hidden in `toString()`, so they do not end up in logs.

- **Status:** a `LOCKED` user and the user of a `BLOCKED` customer cannot log in, and their tokens stop
  working with the next request. Their accounts do not change. No endpoint can lock or block yet.

### Access rights

| Operation | `CUSTOMER` | `EMPLOYEE` |
|---|---|---|
| Create a customer | no | yes |
| See a customer | only themselves | yes |
| Open an account | only for themselves | yes |
| See an account and its transfers | only their own | yes |
| Deposit | no | yes |
| Transfer | only from their own accounts | no |

- **Customers cannot deposit**, because nobody checks where the money comes from. They could increase
  their own balance as they like. A deposit stands for cash at the counter.
- **Employees cannot transfer**, because a transfer is an order of the account holder. The stored transfer
  does not say who ordered it, so a transfer by an employee would look like one by the customer. It would
  also allow one person to deposit money and move it on without anybody else. Transfers on behalf of a
  customer would need their own use case that records the employee and the order, and ideally a second
  employee who approves it.

### Account numbers and IBANs

```text
Account number = branch code (3 digits) + serial number (7 digits)
                 001                     + 0000001              →  0010000001

IBAN           = DE + check digits + BLZ      + account number
                 DE   66             10020030   0010000001        →  DE66100200300010000001
```

Serial numbers come from an atomic sequence, so concurrent requests never get the same
number. The check digits are calculated with MOD-97, and every generated IBAN is validated
again by the `Iban` value object. The full explanation is in
[docs/account-numbering-and-iban.md](docs/account-numbering-and-iban.md).

## REST API

| Method | Path | Description | Success |
|---|---|---|---|
| `POST` | `/registrations` | Register as a new customer with a login | `201 Created` |
| `POST` | `/login` | Log in and get an access token | `200 OK` |
| `POST` | `/customers` | Create a customer without a login | `201 Created` |
| `GET` | `/customers/{customerId}` | Get a customer by id | `200 OK` |
| `POST` | `/accounts` | Open a new account for a customer | `201 Created` |
| `GET` | `/accounts/{accountId}` | Get an account by id | `200 OK` |
| `POST` | `/accounts/{accountId}/deposits` | Deposit money into an account | `200 OK` |
| `POST` | `/accounts/{accountId}/transfers` | Transfer money to another account | `201 Created` |
| `GET` | `/accounts/{accountId}/transfers` | List the transfers of an account | `200 OK` |

### Register

```bash
curl -i -X POST http://localhost:8080/registrations \
  -H 'Content-Type: application/json' \
  -d '{"email":"ada@example.de","password":"correct horse battery","firstName":"Ada","lastName":"Lovelace","dateOfBirth":"1990-05-17"}'
```

Creates a customer and a user in one transaction:

```json
{
  "userId": "b0c6a1de-52f7-4c8e-8d0b-6a2f4e9c7d11",
  "customerId": "3f2c1a9e-8b4d-4e6f-9a12-5c7d8e9f0a1b",
  "email": "ada@example.de",
  "role": "CUSTOMER",
  "status": "ACTIVE"
}
```

The role is always `CUSTOMER`; a `role` in the request is ignored.

### Log in

```bash
curl -i -X POST http://localhost:8080/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"ada@example.de","password":"correct horse battery"}'
```

```json
{"accessToken": "eyJhbGciOiJIUzI1NiJ9...", "tokenType": "Bearer", "expiresInSeconds": 900}
```

All requests except for registration and login need the token. In the following examples it is in the
variable `TOKEN`:

```bash
TOKEN='eyJhbGciOiJIUzI1NiJ9...'
```

The token is a JWT, signed with HS256, and contains only the user id. Role and status are read from the
database for every request. There is no refresh token; after 15 minutes the user logs in again.

An unknown address, a wrong password, a locked user and a blocked customer all get the same `401`.
Within 15 minutes, 5 logins may fail for one client and address, 50 for one client and 50 for one address.
After that the answer is `429` with `Retry-After`, without checking the password.

### Create a customer

```bash
curl -i -X POST http://localhost:8080/customers \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"firstName":"Ada","lastName":"Lovelace","dateOfBirth":"1990-05-17"}'
```

The response is `201 Created`, with the path of the new customer in the `Location` header.
`GET /customers/{customerId}` returns the same format:

```json
{
  "customerId": "3f2c1a9e-8b4d-4e6f-9a12-5c7d8e9f0a1b",
  "customerNumber": "1000000000",
  "firstName": "Ada",
  "lastName": "Lovelace",
  "dateOfBirth": "1990-05-17",
  "status": "ACTIVE"
}
```

### Open an account

```bash
curl -i -X POST http://localhost:8080/accounts \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"customerId":"3f2c1a9e-8b4d-4e6f-9a12-5c7d8e9f0a1b"}'
```

The `Location` header contains the path of the new account:

```http
HTTP/1.1 201 Created
Location: /accounts/24855468-9f3c-4106-b31f-f843f3b65c75
```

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

### Get an account

```bash
curl -i http://localhost:8080/accounts/24855468-9f3c-4106-b31f-f843f3b65c75 \
  -H "Authorization: Bearer $TOKEN"
```

The response has the same format as above.

### Deposit money

```bash
curl -i -X POST http://localhost:8080/accounts/24855468-9f3c-4106-b31f-f843f3b65c75/deposits \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: 3b0d8f52-6c1e-4c0b-9a77-2f4e1d5c8a90' \
  -d '{"amount":25.50,"currency":"EUR"}'
```

The `Idempotency-Key` header is required: a UUID that the client creates once per deposit. It belongs to
the account, so the same key for another account is another deposit.

The response is `200 OK` with the account right after the deposit:

```json
{
  "accountId": "24855468-9f3c-4106-b31f-f843f3b65c75",
  "customerId": "3f2c1a9e-8b4d-4e6f-9a12-5c7d8e9f0a1b",
  "iban": "DE66100200300010000001",
  "balance": 25.50,
  "currency": "EUR",
  "status": "ACTIVE"
}
```

The amount must be positive, with at most 12 integer digits and 2 decimal places. More decimal
places are rejected, never rounded.

If the outcome is unknown, for example after a timeout, send the same request with the same key again:

- If the first request was successful, the money is not added again and the response is the same as the
  first one. Its `balance` and `status` are those right after the deposit, even if the account changed
  since; `GET /accounts/{accountId}` shows the current ones.
- If the first request failed, nothing was stored, and the deposit is made now.
- The same key with another amount or currency gets `422`.

### Transfer money

The account in the path sends the money; the receiving account is given by its IBAN. The
`Idempotency-Key` header is required: a UUID that the client creates once per transfer.

```bash
curl -i -X POST http://localhost:8080/accounts/24855468-9f3c-4106-b31f-f843f3b65c75/transfers \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: 7c1f0c1e-6f0b-4f0e-9d55-0f6f7f0f2a11' \
  -d '{"targetIban":"DE39100200300010000002","amount":25.50,"currency":"EUR"}'
```

The response is `201 Created`:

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

**Repeating a request.** The same key with the same content returns the first transfer again, and the
money moves only once. After a `409`, a network error or a `500`, send the same request again **with
the same key**; a new key means a new transfer. The same key with different content is rejected with
`422`. Rejected transfers are not stored, so their key can be used again.

### List transfers

```bash
curl -i 'http://localhost:8080/accounts/24855468-9f3c-4106-b31f-f843f3b65c75/transfers?page=0&size=20' \
  -H "Authorization: Bearer $TOKEN"
```

The response is a list in the format above, newest first. `direction` is `OUTGOING` for sent and
`INCOMING` for received money. `size` is at most 100. Deposits are not included.

### Errors

Request errors are returned as [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) problem details:

```json
{"detail":"Account 00000000-0000-0000-0000-000000000000 was not found","status":404,"title":"Not Found"}
```

| Status | When |
|---|---|
| `400 Bad Request` | missing or invalid `email`, `password`, `firstName`, `lastName`, `dateOfBirth`, `customerId`, `amount`, `currency`, `targetIban` or `Idempotency-Key`, invalid `page` or `size`, malformed JSON, invalid UUID in the path |
| `401 Unauthorized` | the access token is missing, invalid or expired, its user is locked or its customer blocked; or a login failed |
| `403 Forbidden` | the role does not allow this operation |
| `404 Not Found` | the account or customer in the path does not exist or belongs to somebody else |
| `409 Conflict` | the request conflicted with a concurrent change; nothing was stored, so it can be retried |
| `415 Unsupported Media Type` | the request body is not JSON |
| `429 Too Many Requests` | too many failed logins; `Retry-After` says how many seconds to wait |
| `422 Unprocessable Content` | the request is valid, but a rule rejects it: the email address is already used, the `customerId` for a new account belongs to no customer, to a `BLOCKED` one or to somebody else, the account is `FROZEN` or `CLOSED` or has another currency, the balance is too low, source and target are the same account, the target cannot receive the transfer, or the idempotency key was used for a different transfer or deposit |

An unknown, inactive or otherwise unusable target account always gives the same `422` answer, so the
response does not reveal the state of someone else's account. An unknown and a `BLOCKED` customer also
get the same answer. It is `422` and not `404`, because `404` is about the resource in the path.

### Known limitations

- **Learning project:** do not store real personal data.
- **No HTTPS by itself:** passwords and tokens are only safe if a proxy in front of the application adds HTTPS.
- **Email addresses are not verified:** anybody can register with somebody else's address.
- **Login limits are in memory:** they are lost on restart and not shared between several instances. Behind a proxy all clients have the address of the proxy and share one limit of 50.
- **No logout:** a token works until it expires, unless the user is locked.
- **One employee only:** employees cannot create other employees yet, and passwords cannot be changed.
- **Registration reveals used addresses:** the `422` answer shows that an email address is registered, and the number of registrations is not limited.
- **Blocking while an account is opened:** no endpoint can block a customer yet. Once there is one, a customer who is blocked at the same moment could still get the account, because the check does not lock the customer.
- **The ledger starts with the opening balances:** it cannot show how a balance came about before migration `V9`. Deposits made before migration `V7` are not recorded anywhere.
- **Differences between ledger and balances are only logged:** the check runs every 24 hours, and nobody is notified. See [its limitations](docs/ledger-reconciliation.md#known-limitations).
- **The ledger has no endpoint:** it can only be read in the database.
- **The ledger is protected against mistakes, not against the owner of the tables:** the application uses the same database user as Flyway, and this user can disable the triggers.
- **KontoWerk accounts only:** there is no connection to other banks or to SEPA.
- **Moving pages:** a transfer made while a client reads the history page by page shifts the following pages.

## Getting started

### Prerequisites

- **JDK 21** (developed with Eclipse Temurin 21)
- No local Maven installation is needed; the Maven wrapper (`./mvnw`) is included.
- **Docker**, only for the tests: the PostgreSQL integration tests start a temporary database with Testcontainers. Running the application in the default profile does not need it.

If your default JDK is not version 21, point `JAVA_HOME` to a JDK 21 installation first. On macOS:

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
```

### Run

```bash
./mvnw spring-boot:run
```

The application starts on `http://localhost:8080` with in-memory persistence; no database is required.

### Build and test

```bash
./mvnw clean test
```

Docker must be running; otherwise the PostgreSQL integration tests fail.

## Configuration and profiles

| Profile | Activate with | Persistence |
|---|---|---|
| default | nothing | In memory. DataSource, JPA and Flyway are not started. Data is lost on restart. |
| `postgres` | `SPRING_PROFILES_ACTIVE=postgres` | PostgreSQL. Flyway (`db/migration`) creates the schema, JPA validates it (`ddl-auto=validate`); customers, users, accounts, deposits, transfers and the ledger are stored by the JPA adapters; customer and account numbers come from the PostgreSQL sequences `customer_number_seq` and `account_number_serial_seq`. Each use case runs in one database transaction. |

> **Upgrading a database:** migration `V5` adds the foreign key from accounts to customers. It fails on
> purpose, and changes nothing, if the database contains accounts whose customer does not exist.
> Correct these rows first, or start with an empty database if it only contains test data.
>
> Migration `V9` posts the opening balances of the [ledger](#ledger). **Stop all older versions of the
> application first:** they would change balances without writing to the ledger. During the migration,
> accounts can be read but not changed. It fails, and changes nothing, if the ledger is not empty.
> Migration `V10` then marks the older deposits and transfers; new ones wait until it has finished.

The `postgres` profile reads its connection settings from environment variables. No
credentials are stored in the repository.

| Variable | Required | Default |
|---|---|---|
| `KONTOWER_DB_URL` | no | `jdbc:postgresql://localhost:5432/kontower` |
| `KONTOWER_DB_USERNAME` | yes | none |
| `KONTOWER_DB_PASSWORD` | yes | none |
| `KONTOWER_JWT_SECRET` | yes | none |

`KONTOWER_JWT_SECRET` signs the access tokens. Create it with `openssl rand -base64 32`. The application
does not start without it, and accepts only the format of this command: the canonical Base64 encoding,
with padding, of exactly 32 bytes. It also rejects some obvious patterns in the decoded bytes: only
printable text, repetitions and sequences.

**These checks find mistakes; they do not prove that a secret is random.** A predictable value can have the
right format, for example typed text with the right length and ending. So never write a secret
yourself, always use a generator.

A new secret makes all issued tokens invalid. The default profile creates a random secret at every start.

The setting `kontower.ledger-reconciliation.enabled=false` switches the
[ledger reconciliation](docs/ledger-reconciliation.md#when-it-runs) off.

### First employee

Set these variables in any profile to create the first employee at startup, then remove them:

| Variable | Value |
|---|---|
| `KONTOWER_FIRST_EMPLOYEE_EMAIL` | an email address that no customer uses |
| `KONTOWER_FIRST_EMPLOYEE_PASSWORD` | at least 12 characters |

Nothing happens if there already is an employee. If only one variable is set or a value is invalid, the
application does not start. Several instances can start at the same time: a PostgreSQL advisory lock makes
sure that only one of them creates an employee.

> **Migration status:** the `postgres` profile is fully database-backed and covered by
> integration tests against a real PostgreSQL (Testcontainers). The default profile is still
> in-memory and loses its data on restart. Use cases define their transaction boundary through the
> `TransactionRunner` port: `SpringTransactionRunner` runs them in a database transaction in the
> `postgres` profile, `DirectTransactionRunner` runs them directly in the default profile.

`DirectTransactionRunner` has `synchronized` methods, so use cases run one at a time and cannot
overwrite each other's changes. It takes a snapshot of the in-memory repositories before a
read-write use case and restores it if the use case fails. This works only inside one JVM and does
not coordinate several application instances.

### Concurrent transfers in PostgreSQL

Two different problems can occur when transfers run at the same time:

| | Lost update | Deadlock |
|---|---|---|
| Problem | a transfer calculates with a balance that has changed meanwhile | A to B and B to A each hold one row and wait for the other |
| Prevented by | optimistic locking (`version` column) | a fixed order: the account with the lower id is always saved first |
| Why the other one is not enough | the order does not notice outdated data | the version check does not prevent waiting |
| If it happens anyway | rollback, `409 Conflict` | PostgreSQL cancels one transaction: rollback, `409 Conflict` |

Every use case that changes several accounts must save them in this order, and the ledger after them.

## Testing

The project has automated tests at every layer (JUnit 5, AssertJ, Spring MockMvc, Testcontainers). They cover:

- **Security:** every endpoint without a token, every row of the access table, forged and expired tokens, locked users, login limits, and that no password, hash or token is logged.
- **Domain:** money arithmetic and rounding, IBAN normalization and checksum, account rules and status transitions, balanced ledger transactions, customer data and customer numbers, email addresses, passwords and the rules for user roles.
- **Application:** all use cases, with test doubles for the ports, including duplicate-IBAN retries, transaction boundaries and input validation.
- **Infrastructure:** in-memory repository, account numbering, MOD-97 check digits, concurrent number allocation, serialized in-memory use cases with rollback and Spring wiring.
- **PostgreSQL:** Flyway migrations, JPA adapters, database sequence, transactions, optimistic locking, idempotent transfers and deposits, ledger constraints and triggers, opening balances, ledger reconciliation, rollback and deadlocks against a real PostgreSQL in Docker.
- **API:** end-to-end MockMvc tests for every endpoint, including all error responses.

## Roadmap

- [x] Account domain model, `Money` and `Iban` value objects
- [x] Open account and get account use cases
- [x] Deterministic account numbering and IBAN generation
- [x] REST API with problem-detail error responses
- [x] PostgreSQL, JPA and Flyway infrastructure with Flyway schema migrations
- [x] Validate the migrations against PostgreSQL with Testcontainers
- [x] JPA persistence adapter and database-backed account-number sequence
- [x] Transactional use cases with optimistic-locking conflicts reported as `409 Conflict`
- [x] Deposits
- [x] Idempotent transfers between accounts, with a transfer history
- [ ] PostgreSQL as the default profile
- [ ] Withdrawals
- [x] Customer module: create and get individual customers
- [x] Link accounts to existing customers
- [x] Idempotent deposits
- [x] Double-entry ledger with opening balances
- [x] Automatic comparison of ledger and balances
- [ ] Account statement with deposits and transfers
- [x] Identity module: users, roles and self-registration
- [x] Authentication and authorization: login, access tokens, roles and account ownership
- [ ] Endpoints to lock users, block customers and create employees

## Further documentation

- [Account numbering and IBAN generation](docs/account-numbering-and-iban.md): numbering policy, IBAN structure, MOD-97 calculation, why allocation must be atomic, and the full API reference.
- [Ledger reconciliation](docs/ledger-reconciliation.md): what is compared, records from before the ledger, schedule, log output, and limitations.
