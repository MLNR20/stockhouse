# Stockwise

A warehouse management system: products and stock, customer orders, supplier reorders, shipments and storage layout, with role-based access and live updates.

## Features

| Area | What you can do |
|---|---|
| Stock | One record per product, with available and on-hold quantities, calculated stock levels and a history of every change |
| Orders | Order items in any unit; shipping takes stock, returns are held until resent or cancelled |
| Purchasing | Suppliers, the products they supply, and reorders (several products at once) that add stock when received |
| Catalog | Products, categories, units of measure in a five-level hierarchy, and unit conversions |
| Delivery | Shipments, trucks and warehouse employees |
| Storage | Warehouses, aisles, shelves, rows, containers and what each container holds |
| Insight | Dashboard, a projection of orders against inventory, PDF reports and global search |
| Access | Users, roles, per-area permissions, page assignment, password reset and an audit history |
| Live | Notifications and stock changes appear on open screens without a refresh |

## Tech stack

| Part | Built with |
|---|---|
| Backend (`warehouse-proj/`) | Java 27, Spring Boot 4.2, Spring Security with JWT, Spring Data JPA, Flyway, WebSocket (STOMP), OpenPDF |
| Frontend (`client/`) | React 19, TypeScript, Vite, Tailwind CSS 4, React Router, Axios, Zod |
| Database | PostgreSQL |

## Run with Docker

The quickest way to see the whole application. It needs only Docker, and brings its own database. From the repository root:

```powershell
Copy-Item .env.example .env
```

Fill in `DB_PASSWORD`, `JWT_SECRET`, `ADMIN_EMAIL` and `ADMIN_PASSWORD` (see [Configure the backend](#2-configure-the-backend) for a way to generate the secret), and set `SEED_DATA=true` for sample data. Then:

```powershell
docker compose up --build
```

Open http://localhost:3000. The API is on http://localhost:8080, and both are reachable from this machine only. Stop with `docker compose down`; the database is kept in a volume until you run `docker compose down -v`.

This setup is for one machine over plain HTTP. Serving it to others also needs HTTPS and the public addresses in `CLIENT_URL` and `VITE_API_URL`.

## Getting started

The rest of this section runs the application without Docker, for development.

### You need

- JDK 27
- Node.js 20.19 or later 20.x, or 22.12 or later
- PostgreSQL 13 or later (tested with 17)

### 1. Create a database

Use an empty database for development. For a local PostgreSQL:

```powershell
createdb -U postgres stockwise
```

### 2. Configure the backend

```powershell
cd warehouse-proj
Copy-Item .env.example .env
```

Fill in `.env` (it is ignored by git):

```properties
DB_URL=jdbc:postgresql://localhost:5432/stockwise
DB_USERNAME=postgres
DB_PASSWORD=your_password
JWT_SECRET=a_long_random_base64_string
ADMIN_EMAIL=you@example.com
ADMIN_PASSWORD=at_least_8_characters
```

A hosted database usually needs extra URL options, as in `.env.example`.

Generate `JWT_SECRET` with `openssl rand -base64 48`, or in PowerShell:

```powershell
$b = New-Object byte[] 48; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)
```

### 3. Start the backend

From `warehouse-proj/` (use `./gradlew` on macOS or Linux):

```powershell
.\gradlew.bat bootRun
```

It listens on http://localhost:8080. On start it:

- applies any pending database migrations;
- creates the standard roles (admin, manager, staff, viewer);
- creates the first admin from `ADMIN_EMAIL` and `ADMIN_PASSWORD`, only while there are no users;
- fills a database that has no products with sample data, unless `SEED_DATA=false`.

> **Upgrading an existing database?** Migrations change data, for example by merging duplicate records. Back it up or try a copy first.

### 4. Start the frontend

In a second terminal, from the repository root:

```powershell
cd client
npm install
npm run dev
```

Open http://localhost:5173 and sign in with the admin account.

## Configuration

Backend settings are read from the environment or `warehouse-proj/.env`.

| Setting | Default | Purpose |
|---|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | required | Database connection |
| `JWT_SECRET` | required | Signs tokens; base64, at least 32 bytes |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | empty | First admin on a database with no users |
| `SEED_DATA` | `true` | Sample data on a database with no products. Set `false` in production |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:5173` | Browser origins allowed to call the API |
| `WS_ALLOWED_ORIGINS` | `http://localhost:5173` | Origins allowed to open the WebSocket |
| `CLIENT_URL` | `http://localhost:5173` | Used in password reset links |
| `REGISTRATION_ENABLED` | `false` | Allow people to sign themselves up |
| `RATE_LIMIT_PER_USER` | `300` | Requests per minute per account; `0` turns it off |
| `RATE_LIMIT_PER_ADDRESS` | `60` | Requests per minute per signed-out address; `0` turns it off |
| `LOG_RESET_LINKS` | `false` | Development only: write password reset links to the server log |

The frontend calls `http://localhost:8080`. To change it, set `VITE_API_URL` in `client/.env`.

## Health check

`GET /actuator/health` needs no sign-in. It answers `200` with `"status": "UP"`, or `503` with `"DOWN"` when the application cannot reach its database. No other actuator endpoint is exposed.

## How stock works

All quantities are counted in base units. Each record's level follows its **minimum**:

| Level | Available quantity |
|---|---|
| In stock | More than the minimum |
| Warning | At or below the minimum, but more than half of it |
| Danger | Half the minimum or less, including nothing |

A record can also be marked discontinued. People who may view inventory are notified when a level drops.

Order statuses change only as shown:

| From | To | Effect on stock |
|---|---|---|
| Pending | Confirmed or Cancelled | None |
| Confirmed | Pending or Cancelled | None |
| Confirmed | Shipped | Taken from available stock, all items or none |
| Shipped | Delivered | None |
| Shipped | Cancelled | Added back |
| Shipped or Delivered | Returned | Put on hold |
| Returned | Shipped | The held goods are sent again |
| Returned | Cancelled | The held goods become available |

- A shipment going **In transit** ships its confirmed order, or resends its returned one.
- A reorder adds stock when it moves from **Ordered** to **Received**.
- Units have a level from 1 (highest) to 5 (lowest). Conversions only go from a higher unit to a lower one.

## API

- Every route is under `/api/v1`.
- Sign in with `POST /api/v1/auth/login` (`email`, `password`), then send `Authorization: Bearer <accessToken>`. Access tokens last 15 minutes; renew them at `/api/v1/auth/refresh`.
- Only **approved** users can sign in. Accounts added on the Users page are approved by default (untick *Approved* to hold one back); self-registered accounts (`REGISTRATION_ENABLED=true`) start pending and get no tokens until an administrator approves them with **Approve** on the Users page (`PUT /api/v1/users/{id}/approval`). Sign-in by a pending account is answered with 403. Existing users were approved by the migration.
- Records carry a `version`. Send it in an `If-Match` header when updating, and a change made by someone else is not overwritten (`409`).
- Passing the rate limit returns `429` with a `Retry-After` header.
- Every sign-in attempt that gets past the sign-in limit is saved in the `submission_audit_logs` table: the email submitted, the payload (password redacted), and the date and time.
- Live updates: connect to `/ws` with STOMP, send the token in the `CONNECT` frame, and subscribe to `/user/queue/notifications` or `/user/queue/inventory`.

## Tests

From `warehouse-proj/`:

```powershell
.\gradlew.bat test
```

Most tests need nothing else. The integration tests (`integration/`) run the whole application against a throwaway PostgreSQL in Docker, so they never touch the database in `.env`. Without Docker they are skipped.

GitHub Actions runs all of these and the frontend build, and builds and starts the Docker setup, on every push and pull request.

Type-check and build the frontend from `client/`:

```powershell
npm run build
```

## Project layout

```text
client/                 React app
  src/pages/            One file per screen
  src/components/       Shared tables, forms and dialogs
  src/realtime/         The WebSocket connection
warehouse-proj/         Spring Boot API
  src/main/java/        One package per area (order, inventory, stock, ...)
  src/main/resources/db/migration/   Database migrations
docker-compose.yml      Database, API and client together
CHECKLIST.md            Progress and remaining work
```

## Known limits

- Password reset links are not emailed yet.
- Rate limits are held in memory, so they suit a single server and reset on restart.
- Returns cover whole orders only.

Planned work is tracked in [CHECKLIST.md](CHECKLIST.md).
