# Challazo Auth Service – Architecture

Dec 11, 2026 · lakshmi

## Overview

**challazo-auth-service** is a new, separate service that owns everything about users and login. It moves authentication out of challazo-backend (Python + Firestore) into its own Java service with its own database, so auth and the hackathon app can change and deploy independently.

### Decisions

| Topic | Decision |
|---|---|
| Repo | `learningsupport-blip/challazo-auth-service` |
| Language | Java 21, Spring Boot 4 |
| Database | PostgreSQL (Cloud SQL on GCP; Docker locally) |
| Login | Email + password, with email OTP to verify the email |
| Tokens | JWT: short access token + refresh token, signed with RS256 |
| Phone OTP | Not now. Mobile number (exactly 10 digits, saved as entered) is stored, not verified |
| Existing users | New users first; moving existing Firestore users is a later phase |
| Catalog | Products, universities and batches stay managed in Challazo (Firestore) and are synced into this service with the same IDs |

**What moves into this service:** registration, email OTP, login, logout, tokens, change password, the current user (`/me`), student profile completion, admin user management, roles and permissions, and the registration settings. Products, NIAT campuses (universities) and batches are **copied** here from Challazo (see flow 5), so sign-up and profile completion can check them locally.

**What stays in challazo-backend:** hackathons, rounds, registrations for hackathons, teams, submissions, evaluation and analysis, and managing the product and campus catalog. It stops checking passwords and just trusts the JWT.

## System overview

The auth service sits beside challazo-backend and challazo-evaluator, each with its own data.

```mermaid
flowchart LR
    FE["challazo-frontend<br/>React + Vite"]
    AUTH["challazo-auth-service<br/>Java 21 · Spring Boot<br/>users, products, campuses<br/>roles, email OTP, JWT"]
    BE["challazo-backend<br/>Python · FastAPI<br/>hackathons, teams,<br/>submissions, evaluation"]
    SQL[("Cloud SQL<br/>PostgreSQL")]
    MAIL["Email (Brevo SMTP)<br/>OTP codes"]
    FS[("Firestore<br/>hackathon data")]
    EVAL["challazo-evaluator<br/>AI evaluation"]

    FE -- auth calls --> AUTH
    FE -- API calls --> BE
    BE -- JWKS, internal lookups,<br/>catalog sync --> AUTH
    AUTH --> SQL
    AUTH --> MAIL
    BE --> FS
    BE --> EVAL
```

*Challazo services after the auth split · 3 services, 3 stores*

The frontend calls the auth service for signup, login and profile, and sends the token to challazo-backend with every API call. challazo-backend checks that token with the auth service's public key and calls it only for extra user details.

## Database tables (PostgreSQL)

Ten tables hold everything signup, login and profile need today. Ids are UUIDs (role ids are slugs); tables have `created_at` and most have `updated_at`. Flyway creates and updates them (V1–V10).

| Table | Main columns | Notes |
|---|---|---|
| `users` | `id`, `email` (unique), `password_hash`, `first_name`, `last_name`, `role`, `custom_role_id`, `approval_status`, `is_active`, `email_verified_at`, `phone_verified`, `last_login_at`, `product_id`, `is_nxtwave_student`, `university_id`, `batch_id`, `university_name`, `university_location`, `batch_name`, `college_type`, `niat_id` (unique), `college_id` (unique), `mobile_no` (unique), `employee_id` (unique), `profile_completed`, `created_by`, `legacy_uid` (unique), `firebase_password_hash`, `firebase_salt`, `imported_from_firebase` | `role` uses challazo-backend's values: `super_admin`, `admin`, `custom` (staff with a custom role), `evaluator`, `student`. `approval_status`: `pending`, `approved`. Campus and batch names are copied so a profile keeps them if the campus is deleted. Users imported from Firebase: `legacy_uid` is their Firebase user ID; `password_hash` (BCrypt) stays empty and the Firebase hash and salt are kept until their first login |
| `products` | `id`, `name` (unique), `category`, `associate_all_niat_campuses`, `profile_verification_enabled`, `is_active` | `category`: NIAT, NON_NIAT, GENERAL. Only one GENERAL product |
| `universities` | `id`, `name`, `location`, `college_type`, `total_students` (nullable), `is_active`, `created_by` | NIAT campuses. Inactive: removed in Challazo but still used, hidden from sign-up |
| `batches` | `id`, `university_id` (FK), `name`, `total_students` (nullable), `is_active`, `created_by` | Unique (`university_id`, `name`) |
| `roles` | `id` (= `key`, a slug of the name), `name`, `built_in`, `assignable`, `summary`, `created_by` | Built-in `admin` and `student`, plus custom staff roles. Renaming changes the id; users follow by `ON UPDATE CASCADE` |
| `role_permissions` | `role_id` (FK), `permission_key` | The permission keys are a fixed list in code |
| `verification_sessions` | `id` (the `session_id`), `purpose`, `role`, `user_id`, `email`, `email_verified`, `code_hash`, `code_expires_at`, `attempts`, `last_sent_at`, `phone`, `expires_at` | `purpose`: `register`, `staff_profile`, `student_profile`, `password_reset`. 30 minutes. Code is stored hashed |
| `otp_send_log` | `email`, `sent_at` | For the "5 codes per email per hour" limit |
| `refresh_tokens` | `id`, `user_id` (FK), `token_hash`, `expires_at`, `revoked_at`, `replaced_by`, `user_agent` | One row per refresh token; refresh rotates it, logout revokes it |
| `app_settings` | `key`, `value` (JSON), `updated_by` | Registration config: email/mobile flags for student, evaluator and application access |

**Rules carried over from today:** a batch must belong to its university; NIAT ID, college ID and mobile number are unique; a product that has users can't be deleted or change category; the GENERAL product can't be removed.

**Not in this service:** team fields (`team_name`, `team_members`) and anything about hackathons stay in challazo-backend, linked by `user_id`.

## API endpoints

Paths stay the same as challazo-backend's today, so the frontend only changes the base URL. Errors keep the same shape: `{"detail": {"code": "...", "message": "..."}}`.

### Public (no login)

| Method | Path | Purpose |
|---|---|---|
| GET | `/products` | Active products for the signup dropdown |
| GET | `/universities`, `/universities/{id}/batches` | Campuses and batches for profile completion |
| GET | `/auth/registration-config` | Which verifications are on |
| POST | `/auth/register/start` | Start signup with an email |
| POST | `/auth/email/send-otp`, `/auth/email/verify-otp` | Email OTP (sign-up, staff profile and password reset) |
| POST | `/auth/register/complete` | Create a student account (name, email, product, password) |
| POST | `/auth/register/evaluator/complete` | Evaluator signup (needs admin approval) |
| POST | `/auth/forgot-password/start`, `/auth/forgot-password/reset` | Forgot password with the email OTP |
| POST | `/auth/login` | Email + password → access token + refresh token |
| POST | `/auth/refresh` | New access token from the refresh token |
| GET | `/.well-known/jwks.json` | Public key so other services can check tokens |

### Logged-in user

| Method | Path | Purpose |
|---|---|---|
| GET / PATCH | `/auth/me` | Read or edit own profile |
| POST | `/auth/student-profile/start`, `/auth/student-profile/complete` | First-login profile for students |
| POST | `/auth/profile/start`, `/auth/profile/complete` | First-login profile for staff created by Super Admin |
| POST | `/auth/change-password` | Change password |
| POST | `/auth/logout` | Revoke the refresh token |

### Admin (by permission)

| Method | Path | Purpose |
|---|---|---|
| GET | `/admin/overview` | Overview counts |
| GET / PATCH / DELETE | `/admin/users`, `/admin/users/export`, `/admin/user/{id}` | Users list, CSV export, edit, delete |
| GET / POST / DELETE | `/admin/evaluators`, `/admin/evaluators/pending`, `/admin/evaluators/{id}`, `/admin/evaluators/{id}/approve` | Evaluator approval |
| GET / POST / PATCH / DELETE | `/products`, `/products/admin`, `/products/{id}` | Product Management |
| POST / PATCH / DELETE | `/universities`, `/universities/{id}`, `/universities/{id}/batches/{batchId}` | NIAT Campus Management |
| GET / POST / PATCH / DELETE | `/admin/access/permissions`, `/admin/access/roles`, `/admin/access/users` | Roles, permissions and staff users (Super Admin). With `STAFF_MANAGED_EXTERNALLY=true` only the reads work (flow 8) |
| GET / PUT | `/super-admin/settings/registration` | Registration config (Super Admin) |

### Internal (service to service, not for the browser)

| Method | Path | Purpose |
|---|---|---|
| GET | `/internal/users/{id}` | One user's details for challazo-backend. `{id}`: this service's ID or challazo-backend's user ID (`legacy_uid`) |
| POST | `/internal/users/lookup` | Many users at once (for exports and lists) |
| POST / PATCH | `/internal/users`, `/internal/users/{id}` | Create or change an account edited in Challazo (staff, evaluators, students) |
| PUT | `/internal/users/{id}/password` | Set a user's password |
| DELETE | `/internal/users/{id}` | Delete any account except a Super Admin (refresh tokens and sessions go too). `{id}` as for GET. 404 `USER_NOT_FOUND`, 409 `SUPER_ADMIN_DELETE_LOCKED` |
| POST | `/internal/users/import` | Import up to 500 Challazo users from Firebase, keeping their password and Firebase user ID |
| PUT / DELETE | `/internal/roles/{id}` | Create, update or delete a staff role, with challazo-backend's role id |
| POST | `/internal/roles/{id}/rename`, `/internal/roles/sync` | Rename a role (new id); send every role at once |
| PUT / DELETE | `/internal/catalog/products/{id}`, `/internal/catalog/universities/{id}`, `/internal/catalog/batches/{id}` | Challazo creates, updates or removes one catalog item, with its own ID |
| POST | `/internal/catalog/sync` | Challazo sends its whole catalog; what is missing is removed |

Internal calls carry the shared secret in the `X-Internal-Secret` header (`INTERNAL_API_SECRET`), never a user token.

## Main flows

### 1. Student signup (email OTP)

1. Frontend calls `POST /auth/register/start` with the email. The service checks the email isn't taken and returns a `session_id`.
2. `POST /auth/email/send-otp`: the service saves a hashed 6-digit code (10 minutes, 5 tries, 60 s resend cooldown) and emails it.
3. `POST /auth/email/verify-otp` marks the session verified.
4. `POST /auth/register/complete` with name, email, password, Yes/No and product. The service checks the session is verified for this email, hashes the password (BCrypt), creates the user with `profile_completed = false`, and returns tokens.

Evaluators use the same session (`role: evaluator`, NxtWave email) and `POST /auth/register/evaluator/complete`. They wait for admin approval and can't log in until then.

### 2. Login and tokens

1. `POST /auth/login` with email + password.
2. The service returns an **access token** (JWT, about 15 minutes) and a **refresh token** (about 7 days, in an httpOnly cookie, stored hashed in `refresh_tokens`).
3. When the access token expires, the frontend calls `POST /auth/refresh` to get a new one. Logout revokes the refresh token.

The access token carries: `sub` (user id), `role`, `permissions`, `product_id`, `product_category`, `university_id`, `batch_id`, `profile_completed`, and `legacy_uid` for users imported from Firebase.

### 3. Profile completion (first login)

1. While `profile_completed` is false, the frontend shows the profile popup.
2. NIAT: mobile + campus + batch + NIAT ID. Other products: mobile only.
3. `POST /auth/student-profile/complete` saves it and returns **new tokens**, so the claims (campus, batch, profile_completed) are up to date at once.
4. Staff created by the Super Admin do the same through `/auth/profile/start` and `/auth/profile/complete`: verify their login email with the OTP, add mobile and employee ID.
5. Until then, every signed-in endpoint except `/auth/me` and these profile endpoints returns 403 `PROFILE_INCOMPLETE`.

### 4. How challazo-backend trusts a user

1. The frontend sends the access token to challazo-backend as `Authorization: Bearer <token>`.
2. challazo-backend checks the signature with the auth service's public key (from `/.well-known/jwks.json`, cached), and the expiry.
3. It reads role, permissions, product, campus and batch from the token. No call to the auth service on each request.
4. It calls `AUTH_SERVICE_URL/internal/...` only when it needs details not in the token, for example names and emails for a registrations export. `GET /internal/users/{id}` has everything its current user needs: `id`, `email`, `first_name`, `last_name`, `name`, `role`, `product_id`, `product_category`, `university_id`, `batch_id`, `niat_id`, `mobile_number`, `profile_completed`, `approval_status`, `is_active`, and for staff `custom_role_id`, `employee_id`, `email_verified`, `phone_verified`.

### 5. Catalog sync from Challazo

Admins keep managing products, campuses and batches in Challazo. Its documents are copied into this service with the **same IDs** (32 hex characters, which PostgreSQL UUID columns accept), so a `product_id`, `university_id` or `batch_id` means the same thing in both services.

1. When an admin saves or deletes an item, challazo-backend calls `PUT` or `DELETE /internal/catalog/{products|universities|batches}/{id}` with the item as its own list endpoints return it (`id` included).
2. To catch up (first run, or after a missed call) it sends everything with `POST /internal/catalog/sync`.
3. Removing an item that users still use marks it inactive instead of deleting it. Inactive campuses and batches drop out of the sign-up lists; users keep what they have.
4. A row here with the same name but another ID is replaced by Challazo's when no one uses it. A seeded default product (NIAT, NxtWave Academy, NxtWave Launchpad, General) that users are on is replaced too: its users move to Challazo's product with the same name and category, in the same transaction. Any other clash with a used row fails with `CATALOG_ID_CONFLICT` and changes nothing.
5. With `CATALOG_MANAGED_EXTERNALLY=true` (set in `cloudbuild.yaml`) this service's own admin create, update and delete endpoints for the catalog return 409 `CATALOG_MANAGED_EXTERNALLY`, so the two copies can't drift. Reads keep working.

### 6. User migration from Firebase

Challazo's existing users move here once, keeping their password and their Firebase user ID.

1. Run the catalog sync first, so every product, campus and batch a user points to exists here.
2. Send the users, up to 500 per request, to `POST /internal/users/import`, with their Firebase password hash and salt from the Firebase export. Each user is saved in a transaction of its own; running it again updates instead of duplicating (match by `legacy_uid`, then email).
3. An existing user of this service with the same email (for example the Super Admin) keeps their password, profile and role; only `legacy_uid` is set (and the role changes only to `super_admin`).
4. At a migrated user's first login, the password is checked with Firebase's modified scrypt (`FIREBASE_HASH_*` settings, from Secret Manager). When it is right it is saved as BCrypt and the Firebase hash is deleted.
5. The access token carries `legacy_uid`, so challazo-backend keeps finding the user's Firestore documents. `GET` and `DELETE /internal/users/{id}` accept it in place of this service's ID.
6. Users without a password hash (for example phone-only accounts) are imported without a password and reported; they set one with forgot password (flow 7).

### 7. Forgot password

The sign-up email OTP, with a reset session (`purpose = password_reset`, `user_id` set) instead of a sign-up session.

1. `POST /auth/forgot-password/start` with the email. If an active account has it, the service opens a reset session and emails the code at once (subject "Your Challazo password reset code"). An unknown email is 404 `ACCOUNT_NOT_FOUND`, as in challazo-backend, so the frontend can fall back to the old login system.
2. `POST /auth/email/verify-otp` (and `send-otp` for a new code) with the same rules and limits as sign-up. Calling start again counts as a send and replaces the earlier reset session.
3. `POST /auth/forgot-password/reset` with `session_id`, `new_password`, `confirm_password` (sign-up password rules). The service saves the password as BCrypt, deletes any Firebase hash and salt, revokes every refresh token and deletes the session. No login cookies: the user logs in again.

Sign-up endpoints refuse reset sessions, and reset refuses sign-up and profile sessions (`PURPOSE_MISMATCH`). It works for imported users with only a Firebase hash or no password at all.

### 8. Staff and roles from Challazo

Roles, staff and evaluators are edited only in Challazo (challazo-backend). It sends each change here, and staff log in here.

1. Roles: `PUT /internal/roles/{id}` creates or updates a role, `POST /internal/roles/{id}/rename` gives it a new id (users follow by `ON UPDATE CASCADE`), `DELETE` removes it (409 `ROLE_IN_USE` while users have it). `POST /internal/roles/sync` sends them all at once: built-in and reserved ids and unknown permission keys are reported and skipped, the rest is saved. The role id is challazo-backend's, used exactly as sent and never re-slugged, so `custom_role_id` means the same role in both services.
2. Accounts: `POST /internal/users` (with `legacy_uid`, the role, and an optional password), `PATCH /internal/users/{id}` (name, role, approval, profile flags, employee ID, mobile, verified flags, enabled), `PUT /internal/users/{id}/password`, `DELETE /internal/users/{id}`. A Super Admin can't lose the role or be deleted. Disabling or setting a password revokes the user's refresh tokens.
3. Super Admins and evaluators have no profile setup flow here, so they always count as profile complete. Admin and custom-role staff created with `profile_completed = false` complete the staff profile at first login.
4. With `STAFF_MANAGED_EXTERNALLY=true` (set in `cloudbuild.yaml`) this service's own `/admin/access` role and staff edits and `/admin/evaluators` approve / delete return 409 `STAFF_MANAGED_EXTERNALLY`, so the two copies can't drift. Reads keep working.
5. Login is the same for every role. The token carries `role`, `permissions` and `profile_completed` (not `custom_role_id` or `approval_status`, which are in the login body). After a role change, tokens already issued keep the old permissions until they expire (about 15 minutes); the next refresh, which works while the profile is incomplete, has the new ones.
6. For the one-time move, send the roles first, then import the users: an import user with an unknown role is skipped.

## Tech stack and project structure

| Part | Choice |
|---|---|
| Language, framework | Java 21, Spring Boot 4, Maven (with the Maven wrapper) |
| Security | Spring Security (OAuth2 resource server for checking tokens), BCrypt passwords, JWT signed with RS256 (Nimbus JOSE), Bouncy Castle scrypt for Firebase password hashes of migrated users |
| Database access | Spring Data JPA (Hibernate), PostgreSQL driver |
| Migrations | Flyway (`src/main/resources/db/migration`) |
| Validation | Jakarta Bean Validation |
| Email | Spring Mail over SMTP (Brevo in production, Mailpit locally); prints the OTP to the log in local dev |
| API docs | springdoc OpenAPI (Swagger UI at `/swagger-ui.html`) |
| Tests | JUnit 5, MockMvc, Testcontainers (real PostgreSQL in Docker) |
| Container | Dockerfile (multi-stage), Docker Compose for local |

### Package layout (`com.challazo.auth`)

- `config`: security config, password encoder, clock
- `security`: JWT keys, signing and checking, claims to authorities, the profile-incomplete filter, permission names, Firebase's password hash check
- `migration`: the user import from Firebase
- `auth`: signup, login, refresh, logout, change password, `/auth/me`, profile completion, JWKS endpoint
- `otp`: verification sessions, email OTP codes and sending
- `user`: the user entity, repository and response mapping
- `admin`: overview, users list/export/edit/delete, evaluator approval, Super Admin seed
- `product`: Product Management
- `campus`: universities and batches
- `catalog`: catalog sync from Challazo and the `CATALOG_MANAGED_EXTERNALLY` switch
- `access`: roles, permissions, staff users and the `STAFF_MANAGED_EXTERNALLY` switch
- `settings`: registration config
- `internal`: service-to-service endpoints
- `common`: error codes, exception handler, base entity

Each package follows **controller → service → repository**, with request/response DTOs separate from entities.

## Local setup, testing and deployment

### Local (Windows)

1. Install JDK 21, Docker Desktop and IntelliJ IDEA or VS Code.
2. `docker compose up -d` starts PostgreSQL (and a local mail catcher for OTP emails).
3. Run the app with `mvnw spring-boot:run`. It runs on port 8090, so it doesn't clash with challazo-backend on 8080.
4. Open Swagger at `http://localhost:8090/swagger-ui.html`.

### Testing

- Unit and integration tests with JUnit + Testcontainers: `mvnw test`.
- A **Postman collection** in the repo (`postman/challazo-auth-service.postman_collection.json`) that walks through signup → OTP → login → refresh → profile → admin calls, for review with the team lead.

### Deployment (GCP)

`cloudbuild.yaml` (run by a Cloud Build trigger, like challazo-backend) does steps 1–4; see the README's Deployment section.

1. Build the Docker image and push it to Artifact Registry.
2. Deploy to **Cloud Run** as `challazo-auth-service`, connected to a **Cloud SQL for PostgreSQL** instance through the Cloud SQL connector.
3. Secrets in **Secret Manager**: DB password, SMTP login, JWT key pair, OTP pepper, internal secret, first Super Admin password.
4. Allowed CORS origins (`ALLOWED_ORIGINS`): the Challazo frontend URLs (dev and prod) and localhost. `CATALOG_MANAGED_EXTERNALLY=true` and `STAFF_MANAGED_EXTERNALLY=true`.
5. In challazo-backend, add env vars `AUTH_SERVICE_URL` and `AUTH_JWKS_URL`, and the internal secret. It also needs to call the catalog sync endpoints when admins change products, campuses or batches, and run one full sync after the first deploy. Likewise `/internal/roles` and `/internal/users` when roles, staff or evaluators change (flow 8), with one `POST /internal/roles/sync` before the user import.
6. Deploy to **dev** first, test end to end, then production.

## Build phases and open questions

### Phases

Phases 1–7 are done (not deployed).

1. **Project setup:** repo, Spring Boot skeleton, Docker Compose, Flyway, health check, CI build.
2. **Catalog:** products, universities, batches (CRUD + rules), later synced from Challazo with the same IDs.
3. **Signup:** register start, email OTP, register complete.
4. **Login and tokens:** login, refresh, logout, JWKS, `/auth/me`.
5. **Profile completion:** student and staff.
6. **Admin:** users list/export/edit/delete, evaluator approval, roles and permissions, registration settings.
7. **Tests + Postman** review with the team lead.
8. **Deploy to dev** (Cloud Run + Cloud SQL).
9. **Connect:** challazo-backend checks JWTs; frontend points auth calls to the new service.
10. **Clean up:** remove the old auth code from challazo-backend.
11. **Migrate existing users** from Firestore (later).

### Open questions

- **Forgot password:** add a reset-password flow by email OTP? Today there is only change password.
- **Existing users' passwords:** Firebase password hashes can be exported (scrypt) and checked, or users can reset their password on first login. Decide in phase 11.
- **Token storage in the frontend:** access token in memory and refresh token in an httpOnly cookie (recommended), or both in cookies.
- **Who calls the auth service:** frontend directly (this design) or through challazo-backend. To confirm with the team lead.
- **Activity log:** do admin actions in this service need to appear in the existing activity log?
