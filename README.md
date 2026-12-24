# Wallet Backend

REST API for a digital wallet: user accounts, deposits, peer-to-peer transfers and a full transaction ledger. Built with Spring Boot, secured with JWT, and designed so that money is never created, lost or moved twice.

| | |
|---|---|
| **Live API** | https://wallet-backend-otfy.onrender.com/api/v1 |
| **API documentation (Swagger UI)** | https://wallet-backend-otfy.onrender.com/swagger-ui/index.html |
| **Android app (APK)** | [Download from Google Drive](https://drive.google.com/file/d/1b3rQdH9Spz9n3rPeXaA8FVgsNI0V_sSn/view?usp=drive_link) |

> The API runs on a free Render instance. If it has been idle, the first request can take up to a minute while the instance starts.

## Contents

- [Features](#features)
- [Technology](#technology)
- [Architecture](#architecture)
- [API reference](#api-reference)
- [How money stays consistent](#how-money-stays-consistent)
- [Running locally](#running-locally)
- [Configuration](#configuration)
- [Demo data](#demo-data)
- [Testing](#testing)
- [Deployment](#deployment)

## Features

- Registration and login with email or phone number; stateless JWT authentication.
- One wallet per user, created at registration with a unique account number (`WAL-` followed by ten digits).
- Deposits and transfers between wallets, each protected by an idempotency key.
- Recipient lookup, so a client can show the recipient's name before a transfer is confirmed.
- Immutable ledger: every balance change is recorded with the resulting balance.
- Consistent JSON response envelope and error handling.
- Interactive API documentation with Swagger UI.
- Demo data seeded automatically into an empty database.
- Docker image and Docker Compose setup.

## Technology

| Area | Choice |
|---|---|
| Language and runtime | Java 17 |
| Framework | Spring Boot 4.2 (Web MVC, Data JPA, Security, Validation) |
| Persistence | Hibernate 7, MySQL-compatible databases (TiDB Cloud in production, MySQL 8 or MariaDB locally) |
| Authentication | JWT (jjwt 0.12), BCrypt password hashing |
| Documentation | springdoc-openapi 3 (OpenAPI 3, Swagger UI) |
| Build | Maven Wrapper |
| Deployment | Docker on Render, TiDB Cloud Starter |

## Architecture

The code is organised by feature rather than by layer:

```
src/main/java/com/fintech/wallet/wallet_backend
├── auth        Registration, login, request and response models
├── wallet      Wallet entity, deposits, transfers, recipient lookup, ledger queries
├── ledger      Transactions and ledger entries (the financial record)
├── user        User entity and repository
├── security    JWT filter and service, Spring Security configuration
├── config      OpenAPI setup, demo data seeder, database dialects
├── exception   Business exceptions and the global error handler
└── common      Response envelope, auditing base entity, health endpoint
```

Each request flows through a controller, a transactional service and Spring Data repositories. Controllers stay thin; all rules about money live in the services.

### Data model

| Table | Purpose |
|---|---|
| `users` | Account holders. Email and phone number are unique. |
| `wallets` | One per user. Balance, currency, status and an optimistic-lock version. |
| `transactions` | One row per deposit or transfer, with a unique reference code and a unique idempotency key. |
| `ledger_entries` | Credit and debit lines for each transaction, with the wallet balance after the entry. |

## API reference

All endpoints are under `/api/v1`. Full request and response schemas are available in [Swagger UI](https://wallet-backend-otfy.onrender.com/swagger-ui/index.html).

| Method | Endpoint | Auth | Description |
|---|---|---|---|
| `POST` | `/auth/register` | Public | Create a user and their wallet. Returns a token. |
| `POST` | `/auth/login` | Public | Log in with email or phone number. Returns a token. |
| `GET` | `/wallets/me` | Bearer | Current user's wallet and balance. |
| `GET` | `/wallets/me/ledger` | Bearer | Ledger entries of the current wallet, newest first. |
| `GET` | `/wallets/recipients/{accountNumber}` | Bearer | Name of the account holder, before a transfer. |
| `POST` | `/wallets/deposit` | Bearer | Add funds. Requires an `Idempotency-Key` header. |
| `POST` | `/wallets/transfer` | Bearer | Send funds to another wallet. Requires an `Idempotency-Key` header. |
| `GET` | `/ping` | Public | Lightweight health check; does not touch the database. |

### Authentication

Send the token returned by `/auth/register` or `/auth/login` in the `Authorization` header:

```
Authorization: Bearer <token>
```

In Swagger UI, use the **Authorize** button and paste the token.

### Response format

Every response uses the same envelope:

```json
{
  "success": true,
  "message": "Transfer completed",
  "data": { },
  "timestamp": "2026-12-24T04:56:21.758Z"
}
```

Errors set `success` to `false`, explain the problem in `message`, and use the matching HTTP status:

| Status | Meaning |
|---|---|
| `400` | Invalid input or a rejected operation, for example insufficient balance or a transfer to your own wallet |
| `401` | Missing, invalid or expired token |
| `403` | The account is disabled |
| `404` | Wallet or recipient not found |
| `409` | Email or phone number already registered, a wallet that is not active, or an idempotency key reused for a different request |

### Example: transfer

```http
POST /api/v1/wallets/transfer
Authorization: Bearer <token>
Idempotency-Key: 6f1c2a9e-4b7d-4f1e-9a0c-2d3b5e7f8a10
Content-Type: application/json

{
  "targetAccountNumber": "WAL-9972177726",
  "amount": 250.00,
  "description": "Dinner"
}
```

## How money stays consistent

- **Idempotency.** Deposits and transfers require an `Idempotency-Key`. Repeating a request with the same key returns the original result instead of moving money again. The key is stored with a hash of the request, so reusing a key for a different request is rejected with `409`.
- **Row locking.** A transfer locks both wallets with `SELECT ... FOR UPDATE`, always in the same order (by account number), which prevents lost updates and deadlocks between opposite transfers.
- **Optimistic locking.** Wallets also carry a version column as a second line of defence.
- **Ledger.** Each transaction writes ledger entries with the balance after the change, so any balance can be traced back to the operations that produced it.
- **Exact amounts.** Money is stored as `DECIMAL(19,4)` and handled with `BigDecimal`.

## Running locally

### Option 1: Docker Compose

Requires Docker. Starts the API together with a MySQL 8 database.

```bash
cp .env.example .env    # optional: adjust values
docker compose up --build
```

The API is available at `http://localhost:8080` and Swagger UI at `http://localhost:8080/swagger-ui.html`.

### Option 2: Maven

Requires Java 17 and a MySQL-compatible server on `localhost:3306` (for example XAMPP). The defaults expect a `root` user without a password and create the `fintech_wallet` schema tables on startup.

```bash
./mvnw spring-boot:run
```

On Windows use `mvnw.cmd spring-boot:run`.

## Configuration

Settings are read from environment variables, or from a local `.env` file in the project root (not committed). See [`.env.example`](.env.example) for a complete template.

| Variable | Default | Description |
|---|---|---|
| `DB_URL` | local MySQL on port 3306 | JDBC URL. TiDB Cloud requires TLS (`sslMode=VERIFY_IDENTITY`). |
| `DB_USERNAME` | `root` | Database user. |
| `DB_PASSWORD` | empty | Database password. |
| `DB_DIALECT` | `XamppMariaDbDialect` | `TiDbDialect` for TiDB, `org.hibernate.dialect.MySQLDialect` for MySQL 8. |
| `DB_POOL_SIZE` | `5` | Maximum database connections. |
| `DDL_AUTO` | `update` | Hibernate schema mode. |
| `JWT_SECRET` | development key | Hex-encoded secret of at least 32 bytes. Always set in production. |
| `JWT_EXPIRATION_MS` | `1800000` | Token lifetime (30 minutes). |
| `SEED_DEMO_DATA` | `true` | Seed demo accounts when the database has no users. |
| `SEED_DEMO_PASSWORD` | generated | Password of the demo accounts. When empty, one is generated and written to the startup log once. |
| `SWAGGER_ENABLED` | `true` | Serve the OpenAPI document and Swagger UI. |
| `SHOW_SQL` | `true` | Log SQL statements. |
| `PORT` | `8080` | HTTP port. Set automatically by Render. |

Generate a JWT secret with:

```bash
openssl rand -hex 32
```

## Demo data

When the application starts with an empty database, it creates two demo accounts through the regular services, so balances and ledger entries are consistent:

| Account | Email | Starting state |
|---|---|---|
| Sara Ahmed | `sara@demo.wallet` | Deposit of 1,000.00, then a transfer of 150.00 to Omar |
| Omar Ali | `omar@demo.wallet` | Receives 150.00 from Sara |

Seeding runs in a single transaction and is skipped as soon as any user exists.

## Testing

Integration tests run against a separate `fintech_wallet_test` database, which is created and dropped automatically:

```bash
./mvnw test
```

The suite covers registration and login, deposits, transfers, rejected transfers, frozen wallets, recipient lookup, idempotent retries, concurrent transfers (including opposite transfers and duplicate keys), error responses, the health endpoint, Swagger availability and demo seeding.

## Deployment

The production setup uses free tiers:

1. **Database.** A TiDB Cloud Starter cluster. Its connection details go into `DB_URL`, `DB_USERNAME` and `DB_PASSWORD`, with `DB_DIALECT=com.fintech.wallet.wallet_backend.config.TiDbDialect`. The custom dialect is required because TiDB does not accept the `FOR UPDATE OF <alias>` syntax that Hibernate generates for MySQL 8.
2. **API.** A Render Web Service built from the [`Dockerfile`](Dockerfile), in a region close to the database, with the variables above and the health check path `/api/v1/ping`.
3. **Keep-alive.** An external scheduler (for example cron-job.org) calls `/api/v1/ping` every 10 minutes so the free instance does not go to sleep.

The Docker image uses a multi-stage build and limits JVM memory to fit a 512 MB instance.
