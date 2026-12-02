# Vekivo API

Spring Boot 3 / Java 21 REST API with PostgreSQL, Flyway migrations, BCrypt passwords, short-lived JWT access tokens, and rotating hashed refresh tokens.

## Run locally (Neon database)

The API uses the Neon Postgres database. There is no local database container.

1. Create `backend/.env` (git-ignored) with these values:

   ```
   JWT_SECRET=<base64 random key, see below>
   PGHOST=<Neon host>
   PGPORT=5432
   PGDATABASE=<database name>
   PGUSER=<database user>
   PGPASSWORD=<database password>
   PGSSLMODE=require
   ```

   Use the **direct (unpooled)** host. Copy the values from `DATABASE_URL_UNPOOLED` in the project-root `.env.local` (written by `neon env pull`).

2. Generate a base64-encoded JWT key and paste it into `JWT_SECRET`:

   ```powershell
   $random = [Security.Cryptography.RandomNumberGenerator]::Create()
   $bytes = New-Object byte[] 48
   $random.GetBytes($bytes)
   $jwtSecret = [Convert]::ToBase64String($bytes)
   $random.Dispose()
   Set-Clipboard $jwtSecret
   ```

   Passwords must have at least 8 characters and include an uppercase letter, a lowercase letter, a number, and a special character. `.env` is ignored by Git; do not commit it or share its values.

### Run with Docker

Start Docker Desktop, then from this directory run:

```powershell
docker compose up --build
```

The API listens on `http://localhost:8081`. Swagger UI is at `http://localhost:8081/swagger-ui/index.html` when `OPENAPI_ENABLED=true` is set (off by default). Flyway checks the Neon schema on startup. Stop with `Ctrl+C`, or run `docker compose down` to remove the container.

### Run with Maven instead

Java 21 and Maven are required; Docker is not needed. Load `.env` into the current PowerShell session, then start the API:

```powershell
Get-Content .env | Where-Object { $_ -match '^[A-Za-z_][A-Za-z0-9_]*=' } | ForEach-Object {
    $name, $value = $_ -split '=', 2
    [Environment]::SetEnvironmentVariable($name, $value, 'Process')
}
mvn spring-boot:run
```

Anyone can create an account with POST /api/v1/auth/signup (the app's Create account screen uses it); the response includes tokens, so the user is signed in immediately. Passwords must meet the password policy described above. Never commit or share JWT secrets or database credentials.

### Deploy to Railway

Deploy this directory as the backend service (set the service root directory to `backend`). Set `PGHOST`, `PGPORT`, `PGDATABASE`, `PGUSER`, `PGPASSWORD`, and `PGSSLMODE=require` to the Neon direct (unpooled) connection values, plus a strong random `JWT_SECRET`. Set all of these as Railway variables; never put them in the repository.

Railway sits in front of the API as a proxy, so set `AUTH_RATE_LIMIT_TRUST_FORWARDED_FOR=true` as a Railway variable. Without it, every user shares the proxy's IP and the login rate limit locks everyone out after a few attempts. Only enable it behind a proxy that you control.

## Logs and observability

Each API call writes one line: method, path, status and total time, for example `http method=POST path=/api/v1/auth/login status=401 ms=1934`. Business flows (`auth.login`, `auth.signup`, `auth.refresh`, `expense.*`, `budget.*`, `dashboard.*`) write one line per timed step, so a slow step is visible, for example `flow=auth.login step=verify-password ms=401`. Every line carries `rid` (request id) and `user` (authenticated user id) when known. Request bodies, tokens and passwords are never logged.

Failed logins are logged as `result=rejected` without the email, and refresh-token reuse is logged as a warning that also ends the user's sessions.

## Security notes

- Access tokens are HS256, 15 minutes, and must carry issuer `vekivo-api`, audience `vekivo-app` and type `access`. Refresh tokens are opaque, hashed at rest and rotated on every use. Reusing a rotated token ends every session of that user.
- Changing a password ends every session of that account.
- Not yet implemented: rate limiting on `/auth/login` and `/auth/signup`. Apply it at the hosting proxy or add a limiter that trusts the real client IP.
## Endpoints

- `POST /api/v1/auth/signup` (public), `POST /api/v1/auth/login`, `/refresh`, `/logout`; authenticated `GET|PUT /api/v1/auth/me` for account details/password (self-service password changes verify the current password)
Expense and budget categories are normalized to Food, Health, Bills, Housing, Transport, Shopping, Entertainment, Education, Travel and Other (Dining, Healthcare and Utilities are folded into Food, Health and Bills).

- `GET|POST /api/v1/users/me/expenses`; `PUT|DELETE /api/v1/users/me/expenses/{id}`. A GET without `from`/`to` returns only the newest 1000 expenses (optionally filtered by `category`; `q` is a case-insensitive text search over item, category and payment platform, trimmed, at most 100 characters); pass a date range to reach older history.
- `GET|POST /api/v1/users/me/budgets`; `PUT|DELETE /api/v1/users/me/budgets/{id}`
- `GET /api/v1/users/me/budgets/alerts`; `PUT /api/v1/users/me/budgets/alerts/{id}/read` (persisted, per-budget configurable threshold notifications)
- `GET|POST /api/v1/users/me/salaries`; `PUT /api/v1/users/me/salaries/{id}`. Each regular account has one salary record; edit it instead of creating another.
- `GET /api/v1/users/me/dashboard`, `/analytics`, `/reports/expenses.csv`. Analytics accepts optional `paymentMethod` (`CASH`, `CARD`, `UPI`, `BANK_TRANSFER`) and `paymentPlatform` (`GOOGLE_PAY`, `PHONEPE`, `PAYTM`, `BHIM`, `AMAZON_PAY`, `OTHER`) filters; selecting a platform limits results to UPI.

Money fields use `BigDecimal` and are stored as PostgreSQL `NUMERIC(12,2)`. UPI expenses include a selected payment app (`GOOGLE_PAY`, `PHONEPE`, `PAYTM`, `BHIM`, `AMAZON_PAY`, or `OTHER`). Expenses, budgets, and salaries are scoped to their authenticated owner. Migration V4 retains the most recently effective salary record per account and removes older salary-history records before enforcing one record per account. Migration V5 adds configurable budget alert percentages and notification read state.
