# challazo-auth-service

Users, login and tokens for Challazo. Java 21, Spring Boot 4, PostgreSQL.
The full plan is in [docs/architecture.md](docs/architecture.md).

**Status:** Phase 2 (catalog): products, universities (NIAT campuses) and batches. Login comes in a later phase.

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

## Endpoints

Paths, fields and error codes match challazo-backend's product and university APIs. JSON fields are
snake_case and timestamps are IST (`+05:30`). Full details are in Swagger UI.

### Public (no login)

| Method | Path | Returns |
|---|---|---|
| GET | `/products` | Active products for the sign-up dropdown (never GENERAL): `id`, `name`, `category` |
| GET | `/universities` | All universities, by name then location. Use `display_label` (`"name, location"`) as the option text |
| GET | `/universities/{id}` | One university |
| GET | `/universities/{id}/batches` | That university's batches, by name |

### Admin

These need a login with role ADMIN or SUPER_ADMIN, or a staff role with the permission shown.
Until JWT login is added (phase 4), they return **401** `UNAUTHORIZED`. A logged-in user without the
permission gets **403** `FORBIDDEN`.

| Method | Path | Permission | Notes |
|---|---|---|---|
| GET | `/products/admin` | `product_management` | Every product, active first |
| POST | `/products` | `product_management` | `name`, `category` (NIAT, NON_NIAT, GENERAL), optional `associate_all_niat_campuses`, `profile_verification_enabled`, `is_active`. 201 |
| PATCH | `/products/{id}` | `product_management` | Any of the fields above. Send `is_active: false` to hide it from sign-up |
| DELETE | `/products/{id}` | `product_management` | `{"message": "Product deleted successfully"}` |
| POST | `/universities` | `university_management` | `name`, `location`, optional `college_type` (`NIAT` (default) or `Non NIAT`), optional `total_students` (NIAT only). 201 |
| PATCH | `/universities/{id}` | `university_management` | Any of the fields above. Omitting `total_students` keeps it; `null` clears it |
| DELETE | `/universities/{id}` | `university_management` | Also deletes its batches |
| POST | `/universities/{id}/batches` | `batch_management` | `name`, `total_students`. 201 |
| PATCH | `/universities/{id}/batches/{batchId}` | `batch_management` | `name`, optional `total_students` |
| DELETE | `/universities/{id}/batches/{batchId}` | `batch_management` | `{"message": "Batch deleted successfully"}` |

### Catalog rules and error codes

| Code | Status | When |
|---|---|---|
| `PRODUCT_NOT_FOUND` | 404 | Unknown product id |
| `PRODUCT_EXISTS` | 409 | Product name taken (case ignored) |
| `GENERAL_PRODUCT_EXISTS` | 409 | A second GENERAL product |
| `GENERAL_PRODUCT_LOCKED` | 409 | Deleting, deactivating or changing the category of the GENERAL product |
| `ASSOCIATE_ALL_NIAT_ONLY` | 400 | `associate_all_niat_campuses` on a non-NIAT product |
| `PRODUCT_HAS_USERS` | 409 | Deleting or changing the category of a product students use. *Not active yet: the users table comes in phase 3 (see the TODO in `ProductService.countUsers`)* |
| `UNKNOWN_UNIVERSITY` | 404 | Unknown university id |
| `UNIVERSITY_EXISTS` | 409 | Name + location taken (case ignored) |
| `UNKNOWN_BATCH` | 404 | Unknown batch, or (on delete) a batch of another university |
| `BATCH_EXISTS` | 409 | Batch name taken in this university (case ignored) |
| `BATCH_UNIVERSITY_MISMATCH` | 409 | Updating a batch through another university's path |
| `VALIDATION_ERROR` | 422 | Bad request body: invalid JSON, an unknown enum value, a wrong type, or a rule such as `total_students` on a Non NIAT university. The message names the field, for example `category: must be one of NIAT, NON_NIAT, GENERAL` |

The default products (NIAT, NxtWave Academy, NxtWave Launchpad, General) are seeded by the `V3` migration.

### Try it locally

```powershell
docker compose up -d
.\mvnw spring-boot:run
curl.exe http://localhost:8090/products
curl.exe http://localhost:8090/universities
curl.exe http://localhost:8090/universities/<id>/batches
curl.exe -i -X POST http://localhost:8090/products   # 401 until login exists
```

There are no universities until an admin creates one. To add test data before login exists, insert it in
the local database:

```powershell
docker compose exec postgres psql -U challazo -d challazo_auth -c "INSERT INTO universities (name, location) VALUES ('NIAT Test Campus', 'Hyderabad') RETURNING id;"
docker compose exec postgres psql -U challazo -d challazo_auth -c "INSERT INTO batches (university_id, name, total_students) SELECT id, '2024-2028', 60 FROM universities WHERE name = 'NIAT Test Campus';"
```

## Errors

Every error response has the shape `{"detail": {"code": "...", "message": "..."}}`.
Without login: 401 `UNAUTHORIZED`. Without permission: 403 `FORBIDDEN`.
To return a business error, throw `AppException(HttpStatus, code, message)`.
`GlobalExceptionHandler` (in `common`) formats it. Request validation errors, unreadable JSON and wrong value types (such as an unknown enum value) return 422 `VALIDATION_ERROR` with the field name in the message,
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
