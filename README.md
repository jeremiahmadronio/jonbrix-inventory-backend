# JONBRIX Backend

JONBRIX: A Web-Based Inventory and Sales Management System for JONBRIX Parts & Accessories.

This is the REST API that powers the system.

Live Demo: TODO: add link

Frontend Repository: [https://github.com/jeremiahmadronio/jonbrix-inventory-frontend](https://github.com/jeremiahmadronio/jonbrix-inventory-frontend)

Full project information: [https://maya-maya.vercel.app](https://maya-maya.vercel.app/)

## Overview

JONBRIX is a motorcycle repair shop that also sells parts and accessories. This system brings its daily work into one place, so the stock count, sales, repair jobs, and supplier orders stay connected. This repository is the backend. It handles authentication, business rules, and data storage.

The system covers these areas:

- Catalog and Inventory: parts, services, categories, prices, stock levels, and stock history
- Purchasing: supplier orders and receiving of goods
- Sales and Mechanics: invoices, payments, cash drawer shifts, mechanic work, and payouts
- Returns: customer returns and supplier returns
- Dashboard and Forecasting: shop summaries and forecasts

Only a logged-in staff account can call the business routes. Each account has a role. Login returns that role's permissions. Most routes check that the JWT is valid. They do not check each permission on the server. A few actions are limited to the root administrator, such as editing that account or changing system settings.

Stock changes are written to `inventory_stock_events`, and price changes are written to `product_price_history`.

## Tech Stack

| Layer | Technology |
| --- | --- |
| Language | Java 21, Python |
| Framework | Spring Boot 4.1.3, Spring Security, FastAPI |
| Database | PostgreSQL, Flyway |
| Authentication | JWT (jjwt), BCrypt |
| Forecasting | Prophet, pandas, NumPy, SciPy |
| API docs | springdoc OpenAPI |
| Testing | JUnit 5, Mockito |

Java dependencies are in `java-api/pom.xml`. Python dependencies are in `python-forecasting/requirements.txt`.

## Security

- Authentication: Passwords are hashed with BCrypt. The API uses stateless signed JWTs.
- Access control: Roles and permissions (module plus action) are stored and returned at login. Route access is "must be logged in," plus a few root-administrator checks. The server does not enforce every permission on every endpoint.
- Input: Request bodies use `@Valid`. Database access goes through Spring Data JPA.
- Data protection: Password-reset codes are stored with BCrypt. Secrets are read from environment variables.
- Network: CORS uses the origins in `CORS_ALLOWED_ORIGINS`.
- Accountability: `audit_logs`, `inventory_stock_events`, and `product_price_history`.

These routes do not need a JWT:

- `POST /api/auth/login`
- `POST /api/auth/forgot-password`
- `POST /api/auth/verify-reset-code`
- `POST /api/auth/reset-password`
- `GET /api/settings/system`
- `GET /uploads/**`
- Swagger UI and `/v3/api-docs/**`

To report a vulnerability or for inquiries, email jeremiahmadronio2003@gmail.com.

## Getting Started

Requirements: JDK 21 and PostgreSQL. Python is needed when sales forecasting is started with the API (`FORECASTING_AUTO_START=true` in `.env.example`).

This repo has no Dockerfile for the Java API. `python-forecasting/Dockerfile` is only for the forecasting service.

### 1. Clone and configure

```bash
git clone <repository-url>
cd jonbrix-inventory
copy .env.example .env
```

On macOS or Linux, use `cp .env.example .env`.

Fill in `.env`. Do not commit that file. `.gitignore` already ignores `.env`.

### 2. Start PostgreSQL

Create a database and point `DB_URL` at it. `.env.example` uses this shape:

`jdbc:postgresql://localhost:5432/database_name`

One way to start PostgreSQL, if Docker is installed:

```bash
docker run -d --name jonbrix-db -e POSTGRES_PASSWORD=yourpassword -e POSTGRES_DB=jonbrix -p 5432:5432 postgres:17
```

That command is not a script in this repo. If you use it, set `DB_URL` to `jdbc:postgresql://localhost:5432/jonbrix` and use the same password for `DB_PASSWORD`.

### 3. Run the API

From `java-api` on Windows:

```bash
mvnw.cmd spring-boot:run
```

On macOS or Linux:

```bash
./mvnw spring-boot:run
```

`application.properties` does not set `server.port`, so Spring Boot uses port 8080.

When `FORECASTING_AUTO_START=true`, the API tries to start `python-forecasting` at `FORECASTING_BASE_URL` (sample value `http://localhost:8001`).

### 4. Verify

- Swagger UI: http://localhost:8080/swagger-ui/index.html
- OpenAPI JSON: http://localhost:8080/v3/api-docs
- Login: `POST /api/auth/login`

There is no Actuator health endpoint in this project. The forecasting service, when it is running, answers `GET /health` on its own port.

Flyway applies `java-api/src/main/resources/db/migration` on startup. Hibernate is set to `validate`, so it checks the tables and does not create them.

## Environment variables

From `java-api/src/main/resources/application.properties` and `.env.example`.

| Variable | Description |
| --- | --- |
| `DB_URL` | PostgreSQL JDBC URL |
| `DB_USERNAME` | Database username |
| `DB_PASSWORD` | Database password |
| `JWT_SECRET` | Secret key for signing JWT tokens. The code uses it as an HMAC key, so it needs to be long enough for that algorithm. |
| `JWT_EXPIRY` | Token lifetime in milliseconds. `.env.example` uses `86400000`. |
| `AES_SECRET` | 32-byte key, Base64-encoded, named in `application.properties` |
| `CORS_ALLOWED_ORIGINS` | Comma-separated frontend origins. `.env.example` uses `http://localhost:5173`. |
| `TRUST_FORWARDED_HEADERS` | Optional. Defaults to `false` in `application.properties`. |
| `ROOT_ADMIN_USERNAME` | Username seeded for the root administrator |
| `ROOT_ADMIN_PASSWORD` | Password seeded for that account |
| `ROOT_ADMIN_EMAIL` | Email seeded for that account |
| `ROOT_ADMIN_EMPLOYEE_CODE` | Employee code seeded for that account |
| `ROOT_ADMIN_FULL_NAME` | Full name seeded for that account |
| `FORECASTING_BASE_URL` | Python forecasting service. `.env.example` uses `http://localhost:8001`. |
| `FORECASTING_AUTO_START` | When `true`, the API starts the Python service itself |
| `MAIL_HOST` | SMTP server. Read by the API. Not listed in `.env.example`. |
| `MAIL_PORT` | SMTP port. Not listed in `.env.example`. |
| `MAIL_USERNAME` | Mail account used for sending. Not listed in `.env.example`. |
| `MAIL_PASSWORD` | Mail password. Not listed in `.env.example`. |
| `MAIL_FROM_NAME` | Sender name shown in emails. Not listed in `.env.example`. |

## API Documentation

With the server running:

- Swagger UI: http://localhost:8080/swagger-ui/index.html
- OpenAPI JSON: http://localhost:8080/v3/api-docs

The OpenAPI title in code is "JonBrix InvenSight API", version `2.0.0`. `pom.xml` version is `0.0.1-SNAPSHOT`.

In Swagger UI, call `POST /api/auth/login`, then Authorize with `Bearer <token>`.

### Core endpoints

Routes below are the real controller paths. This is not the full list. Swagger has the rest.

| Module | Base path | Core routes | Purpose |
| --- | --- | --- | --- |
| Auth | `/api/auth` | `POST /login`, `POST /forgot-password`, `POST /verify-reset-code`, `POST /reset-password` | Staff login and password reset |
| Users | `/api/users` | `GET /`, `POST /`, `PUT /{userId}`, `PUT /{userId}/lock`, `PUT /{userId}/unlock` | Accounts and locking |
| Roles | `/api/roles` | `GET /`, `POST /`, `PUT /{roleId}`, `GET /permissions` | Roles and the permission catalog |
| Catalog | `/api/products`, `/api/categories`, `/api/suppliers`, `/api/services` | `GET /`, `POST /`, `PUT /{id}` | Parts, services, categories, suppliers, prices |
| Inventory | `/api/inventory` | `GET /`, `PUT /{inventoryId}/adjust`, `POST /bulk-adjust` | Stock levels and adjustments |
| Purchasing | `/api/orders` | `GET /`, `POST /`, `PUT /{orderId}/receive`, `PUT /{orderId}/void` | Supplier orders, receiving, and void |
| Sales | `/api/sales` | `GET /`, `GET /{invoiceId}` | Read invoices and sales lists |
| POS | `/api/pos` | `POST /checkout`, `POST /shift/start`, `PUT /shift/{shiftId}/close` | Checkout and cash-drawer shifts |
| Mechanics | `/api/mechanics` | `GET /`, `POST /`, `POST /{mechanicId}/payouts` | Mechanic records and payouts |
| Returns | `/api/orders` | `POST /customer-returns`, `POST /supplier-returns` | Customer and supplier returns |
| Dashboard | `/api/dashboard` | `GET /overview` | Shop summary |
| Reports | `/api/reports` | `GET /overview` | Report summary |
| Forecasting | `/api/forecasting` | `GET /sales`, `GET /stock-prediction`, `POST /retrain` | Forecast results and a retrain |
| Archive | `/api/archive` | `GET /products`, `PUT /products/{productId}/restore` | Archive, trash, and restore |
| Audit | `/api/audit-logs` | `GET /`, `GET /{logId}` | Audit log list and detail |

`SalesController` does not create or void an invoice. Checkout is `POST /api/pos/checkout`. Purchase-order void is `PUT /api/orders/{orderId}/void`. There is no HTTP route that lists `inventory_stock_events`.

## System Overview

Shop staff sign in through a separate web client. This repository is the API and the forecasting service. There is no AWS, Vercel, or other host named in the project files. Customers are records in the database. They do not have logins.

Click the diagram to open the full-size image.

<a href="assets/overview.png"><img src="assets/overview.png" alt="System overview diagram" width="100%"></a>

## Use Case Diagram

Click the diagram to open the full-size image.

<a href="assets/use-case-diagram.png"><img src="assets/use-case-diagram.png" alt="Use case diagram" width="100%"></a>

## Layers

The Java API is organized like this:

```mermaid
flowchart LR
    C[Client] -->|HTTPS + JWT| F[Security Filter]
    F --> CT[Controller]
    CT --> SV[Service]
    SV --> RP[Repository]
    RP --> DB[(PostgreSQL)]
    CT -.- DTO[DTO]
    SV -.- MD[Model / Entity]
```

| Layer | Role |
| --- | --- |
| Controller | Receives the request and returns the response |
| Service | Business rules and transactions |
| Repository | Database queries |
| Model | Entities mapped to tables |
| DTO | Request and response objects |

Forecasting is a separate FastAPI app in `python-forecasting/`. The Java `forecasting` package calls it.

## Database Design

The schema is the Flyway files in `java-api/src/main/resources/db/migration` (`V1` through `V11`). The images below are area diagrams. Several column names on the images do not match those SQL files. Where they differ, the migrations are the source of truth.

Click a diagram to open the file.

**Users and access**

<a href="assets/users-auth.png"><img src="assets/users-auth.png" alt="Users and access ERD" width="100%"></a>

**Catalog and inventory**

<a href="assets/catalog-products.png"><img src="assets/catalog-products.png" alt="Catalog and inventory ERD" width="100%"></a>

**Purchasing and stock**

<a href="assets/purchase-stock.png"><img src="assets/purchase-stock.png" alt="Purchasing and stock ERD" width="100%"></a>

**Sales and mechanics**

<a href="assets/sales-mechanics.png"><img src="assets/sales-mechanics.png" alt="Sales and mechanics ERD" width="100%"></a>

**Returns**

<a href="assets/return-supplier.png"><img src="assets/return-supplier.png" alt="Returns ERD" width="100%"></a>

## Project Structure

```
jonbrix-inventory/
├── assets/                         # ERD and use-case diagrams
├── java-api/
│   ├── pom.xml
│   ├── mvnw.cmd
│   └── src/main/java/com/jonbrix/inventory/
│       ├── auth/                   # Login, users, roles, profile
│       ├── catalog/                # Products, categories, suppliers
│       ├── inventory/              # Stock adjustments
│       ├── purchasing/             # Purchase orders and receiving
│       ├── sales/                  # Invoice reads, POS, cash drawer
│       ├── mechanics/              # Mechanics, services, payouts
│       ├── returns/                # Customer and supplier returns
│       ├── dashboard/              # Dashboard summary
│       ├── analytics/              # Reports and model cache entities
│       ├── forecasting/            # Proxy to the Python service
│       ├── archive/                # Archive and restore
│       └── shared/                 # Security, errors, audit, settings
└── python-forecasting/             # FastAPI + Prophet service
```

## Testing

Tests use JUnit 5 and Mockito. Two test classes are in the repo: `JonbrixInventoryApplicationTests` and `PasswordResetServiceTest`.

From `java-api` on Windows:

```bash
mvnw.cmd test
mvnw.cmd test -Dtest=PasswordResetServiceTest
```

On macOS or Linux, use `./mvnw` instead of `mvnw.cmd`.

## Author

Jeremiah D. Madronio

BS Information Technology, STI College Novaliches

## License

Copyright (c) 2026 Jeremiah D. Madronio. All Rights Reserved.

There is no `LICENSE` file in the repo.
