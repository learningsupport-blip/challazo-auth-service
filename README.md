# challazo-auth-service

Users, login and tokens for Challazo. Java 21, Spring Boot 4, PostgreSQL.
The full plan is in [docs/architecture.md](docs/architecture.md).

**Status:** Phase 1 (project setup): Spring Boot skeleton, Docker Compose, Flyway, health check and CI. No auth endpoints yet.

## Run locally (Windows)

Needs JDK 21 and Docker Desktop. Maven is not needed; use the wrapper.

```powershell
docker compose up -d          # PostgreSQL on localhost:5433, Mailpit on :1025 (inbox at http://localhost:8025)
.\mvnw spring-boot:run        # app on http://localhost:8090
```

- Health: http://localhost:8090/actuator/health
- Swagger UI: http://localhost:8090/swagger-ui.html

Compose maps Postgres to host port **5433** so it doesn't clash with a Postgres already on 5432.

## Configuration

Settings come from environment variables. For local overrides, copy
`.env.example` to `.env`. The app and Docker Compose both read it, and real env vars take priority.

| Env var | Default (local) |
|---|---|
| `PORT` | `8090` |
| `DB_URL` | `jdbc:postgresql://localhost:5433/challazo_auth` |
| `DB_USERNAME` | `challazo` |
| `DB_PASSWORD` | `challazo` |

## Tests

```powershell
.\mvnw test      # or: .\mvnw verify
```

Integration tests start a real PostgreSQL with Testcontainers, so Docker must be running.

## Errors

Every error response has the shape `{"detail": {"code": "...", "message": "..."}}`.
To return a business error, throw `AppException(HttpStatus, code, message)`.
`GlobalExceptionHandler` (in `common`) formats it. Request validation errors return 422 `VALIDATION_ERROR`,
other Spring errors return their own status with the status name as the code (for example `NOT_FOUND`),
and unexpected errors return 500 `INTERNAL_ERROR`.

## Database migrations

Flyway runs on startup from `src/main/resources/db/migration`. Add a new
`V<n>__<description>.sql` for every schema change; never edit one that has already run.

## Docker image

```powershell
docker build -t challazo-auth-service .
```

## CI

`.github/workflows/ci.yml` runs `./mvnw verify` and builds the Docker image on every pull request and on pushes to `main`.
