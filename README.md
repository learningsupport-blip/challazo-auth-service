# challazo-auth-service

Users, sign-up, login and tokens for Challazo. Java 21, Spring Boot 4, PostgreSQL.
The full plan is in [docs/architecture.md](docs/architecture.md).

**Status:** phases 1–7 are built: catalog, sign-up with email OTP, login with JWT, profile completion,
admin, and the internal API. Paths, JSON fields, rules and error codes follow challazo-backend.
Not deployed yet.

## Run locally (Windows)

Needs JDK 21 and Docker Desktop. Maven is not needed; use the wrapper.

```powershell
copy .env.example .env        # local values: Super Admin login, internal secret, Mailpit
docker compose up -d          # PostgreSQL on localhost:5433, Mailpit SMTP on :1025, inbox at http://localhost:8025
.\mvnw spring-boot:run        # app on http://localhost:8090 with the "local" profile
```

- Health: http://localhost:8090/actuator/health
- Swagger UI: http://localhost:8090/swagger-ui.html
- OTP emails: http://localhost:8025 (the code is also written to the app log)

The `local` profile (turned on by `mvnw spring-boot:run`):

- makes a throwaway RSA key pair for tokens (tokens stop working after a restart),
- logs OTP codes,
- sends the refresh cookie without `Secure` and with `SameSite=Lax`, so it works on http://localhost,
- seeds a Super Admin `superadmin@challazo.local` / `SuperAdmin123` and uses the internal secret
  `local-internal-secret`, unless `.env` sets other values.

Compose maps Postgres to host port **5433** so it doesn't clash with a Postgres already on 5432.

## Configuration

Settings come from environment variables. For local runs, copy `.env.example` to `.env`; the app and
Docker Compose both read it, and real env vars win. On Cloud Run use env vars and Secret Manager.

| Env var | Default | Notes |
|---|---|---|
| `PORT` | `8090` | |
| `DB_URL` | `jdbc:postgresql://localhost:5433/challazo_auth` | |
| `DB_USERNAME` / `DB_PASSWORD` | `challazo` / `challazo` | |
| `SMTP_HOST` / `SMTP_PORT` | `localhost` / `1025` | Mailpit locally; Brevo (or other SMTP) in production |
| `SMTP_USERNAME` / `SMTP_PASSWORD` | empty | |
| `SMTP_AUTH` / `SMTP_STARTTLS` | `false` / `false` | `true` / `true` for Brevo on port 587 |
| `SMTP_FROM` / `SMTP_FROM_NAME` | `no-reply@challazo.local` / `Challazo` | |
| `MAIL_LOG_OTP` | `false` | Also log OTP codes. Local only |
| `OTP_PEPPER` | `drop-otp` | Mixed into OTP hashes. **Set a long random value in production** |
| `JWT_PRIVATE_KEY` / `JWT_PUBLIC_KEY` | empty | RS256 PEM keys (PKCS#8 private, X.509 public). **Required in production**: outside the local profile the app won't start without them |
| `JWT_KEY_ID` | empty | Key id in the token header and JWKS. Required with the keys |
| `JWT_ISSUER` | `challazo-auth-service` | `iss` claim |
| `COOKIE_SECURE` | `true` | Refresh cookie `Secure` flag |
| `COOKIE_SAME_SITE` | `None` | `None` when the front end is on another site, else `Lax` |
| `SUPER_ADMIN_EMAIL` / `SUPER_ADMIN_PASSWORD` | empty | First Super Admin, created at startup when none exists. Empty = skip |
| `SUPER_ADMIN_FIRST_NAME` / `SUPER_ADMIN_LAST_NAME` | `Super` / `Admin` | |
| `INTERNAL_API_SECRET` | empty | Shared secret for `/internal/**`. Empty = internal API off (503) |
| `ALLOWED_ORIGINS` | empty | Browser origins allowed to call the API with cookies (CORS), comma separated. Empty = none |
| `SWAGGER_ENABLED` | `true` | `false` turns off `/v3/api-docs` and `/swagger-ui.html` |
| `CATALOG_MANAGED_EXTERNALLY` | `false` | `true`: products, universities and batches come from Challazo through `/internal/catalog`, and the admin create/update/delete endpoints for them return 409 `CATALOG_MANAGED_EXTERNALLY`. Reads keep working |
| `STAFF_MANAGED_EXTERNALLY` | `false` | `true`: roles, staff and evaluators are edited in Challazo and arrive through `/internal/roles` and `/internal/users`. The `/admin/access` role and staff create/update/delete endpoints and `/admin/evaluators` approve/delete return 409 `STAFF_MANAGED_EXTERNALLY`. Reads keep working |
| `FIREBASE_HASH_SIGNER_KEY` / `FIREBASE_HASH_SALT_SEPARATOR` / `FIREBASE_HASH_ROUNDS` / `FIREBASE_HASH_MEM_COST` | empty | Challazo's Firebase password hash parameters (Firebase console: Authentication, Users, "Password hash parameters"), to check the passwords of users imported from Firebase. **Secrets**, never logged. All four or none (the app won't start with only some). Without them imported users can't log in with their Firebase password |

Make a key pair for production:

```bash
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out jwt-private.pem
openssl rsa -in jwt-private.pem -pubout -out jwt-public.pem
```

Put the file contents in `JWT_PRIVATE_KEY` / `JWT_PUBLIC_KEY` (real newlines or `\n` both work). Never commit keys.

## Tests

```powershell
.\mvnw verify
```

Integration tests start a real PostgreSQL with Testcontainers, so Docker must be running. Emails go to an
in-memory test sender instead of SMTP.

## Postman

`postman/challazo-auth-service.postman_collection.json` with `postman/local.postman_environment.json`.

1. `docker compose up -d` and `.\mvnw spring-boot:run` (see above).
2. In Postman, import both files and pick the **challazo-auth-service local** environment.
3. Run the whole collection in order (Run collection). It goes: registration config → products →
   register start → send OTP → read the OTP from Mailpit → verify OTP → register complete → login → me →
   refresh → profile start/complete → admin calls as the seeded Super Admin → internal API (including a
   one-user import from Firebase) → catalog sync → staff and roles (put and sync a role, create a custom-role
   staff user who logs in, update and set their password, rename the role, then delete both) → forgot password
   for the imported user (start, reset code from Mailpit, verify OTP, reset, login with the new password) → logout →
   registration switches (turn the student email check off through `/internal/settings/registration`, sign up a
   student without a code, turn it back on and see the same sign-up refused with `NOT_VERIFIED`).
   The admin folder creates and deletes a role and a staff user through `/admin/access`; against a server with
   `STAFF_MANAGED_EXTERNALLY=true` those requests return 409. Each run uses a new email and mobile number; tokens and ids are passed along in variables.
   The catalog sync folder puts, then deletes, one product, university and batch with fixed Challazo-style IDs.

## How login works

- `POST /auth/login` returns an **access token** in the body (RS256 JWT, 15 minutes) and sets a
  **refresh token** cookie (`refresh_token`, httpOnly, path `/auth`, 7 days). Send the access token as
  `Authorization: Bearer <token>`.
- `POST /auth/refresh` uses the cookie and returns a new access token. The refresh token is rotated;
  using an old one again revokes all of that user's refresh tokens. `POST /auth/logout` revokes it.
- Access token claims: `sub` (user id), `role`, `permissions`, `product_id`, `product_category`,
  `university_id`, `batch_id`, `profile_completed`, `legacy_uid` (the Firebase user ID of a user imported
  from Firebase, which challazo-backend uses as their Firestore ID) (empty ones are left out), plus `iss`,
  `iat`, `exp`, `jti`. Other services check it with the public key from `GET /.well-known/jwks.json`.
- A user imported from Firebase logs in with their Firebase password. When it is right, it is saved as
  BCrypt and the Firebase hash and salt are deleted (the same happens on change password).
- While `profile_completed` is false, only `/auth/me` and the profile endpoints work; everything else
  that needs login returns 403 `PROFILE_INCOMPLETE`. Profile completion returns new tokens.
- Pending evaluators (403 `EVALUATOR_PENDING`) and disabled accounts (403 `ACCOUNT_DISABLED`) can't log in.
- `verification_due` in the login, refresh and `/auth/me` responses says whether the "Verify your account" popup
  must show: `email` is true only for a released account (see Verify your account); `mobile` is always false.

## Forgot password

The same email OTP as sign-up, with a reset session instead of a sign-up session:

1. `POST /auth/forgot-password/start` with `{"email"}`. If the account exists and is active, it opens a
   30-minute reset session and emails the code straight away (subject "Your Challazo password reset code")
   → `{session_id, message}`. An unknown email is 404 `ACCOUNT_NOT_FOUND`, as in challazo-backend, so the
   frontend can fall back to the old login system. A disabled account is 403 `ACCOUNT_DISABLED`.
2. `POST /auth/email/verify-otp` with `{session_id, code}`. `POST /auth/email/send-otp` with
   `{session_id, email}` sends a new code. The OTP rules and limits are the sign-up ones (10 minutes, 5 wrong
   tries, 60 s between codes, 5 codes per email per hour); calling start again counts as a send, and it
   replaces the earlier reset session.
3. `POST /auth/forgot-password/reset` with `{session_id, new_password, confirm_password}` (sign-up password
   rules). Needs a verified reset session (403 `NOT_VERIFIED` otherwise). The password is saved as BCrypt,
   any Firebase hash and salt are deleted, every refresh token is revoked and the session is deleted →
   `{email, message: "Password reset successfully. Please log in."}`. No login cookies: the user logs in again.

It works for users imported from Firebase, including those imported without a password. Sign-up endpoints
refuse reset sessions and reset refuses sign-up and profile sessions (400 `PURPOSE_MISMATCH`).

## Endpoints

JSON fields are snake_case and timestamps are IST (`+05:30`). Full request/response details are in Swagger UI.

### Public (no login)

| Method | Path | Notes |
|---|---|---|
| GET | `/products` | Active products for sign-up (never GENERAL) |
| GET | `/universities`, `/universities/{id}`, `/universities/{id}/batches` | Campuses and batches. The lists leave out inactive ones; each item has `is_active` |
| GET | `/auth/registration-config` | The stored verification flags per kind of account. `email_verification_enabled`, `mobile_verification_enabled` and `student_signup_email_verification_required` repeat the student flags. See Registration switches from Challazo |
| POST | `/auth/register/start` | `email` and/or `mobile_number`, `role` (`student` default, or `evaluator` with an `@nxtwave.co.in` email), optional `session_id` to change the email. → `{session_id}`. 30-minute session |
| POST | `/auth/email/send-otp` | `session_id`, `email`. 6-digit code, valid 10 minutes, 60 s between sends, 5 sends per email per hour |
| POST | `/auth/email/verify-otp` | `session_id`, `code`. 5 wrong tries, then send a new code |
| POST | `/auth/register/complete` | Student: `session_id`, `first_name`, `last_name`, `email`, `is_nxtwave_student`, `product_id` (when true), `password`, `confirm_password`. `false` puts them on the GENERAL product. Needs a verified email while the student email switch is on. Returns the login body + refresh cookie, `profile_completed: false` |
| POST | `/auth/register/evaluator/complete` | `session_id`, `first_name`, `last_name`, `employee_id`, `email`, `mobile_number`, `password`, `confirm_password`. Needs a verified email while the evaluator email switch is on. The account waits for approval; no tokens |
| POST | `/auth/forgot-password/start` | `email` → `{session_id, message}` and the code is emailed. 404 `ACCOUNT_NOT_FOUND` for an unknown email. See Forgot password |
| POST | `/auth/forgot-password/reset` | `session_id` (verified), `new_password`, `confirm_password` → `{email, message}`. Signs out every device; no tokens |
| POST | `/auth/login` | `email`, `password` |
| POST | `/auth/refresh` | Refresh cookie |
| POST | `/auth/logout` | `{"message": "Logged out successfully"}` |
| GET | `/.well-known/jwks.json` | Public key |

Passwords: 8–128 characters with at least one letter and one number, stored with BCrypt. Checked when a
password is set (student and evaluator sign-up, change password, forgot password, staff users made by the
Super Admin), not at login. Too short: 422 `password: Password must be at least 8 characters` (`new_password: ...` on
change password).

### Signed-in user

| Method | Path | Notes |
|---|---|---|
| GET | `/auth/me` | The user (works before the profile is done), including `verification_due` |
| PATCH | `/auth/me` | `first_name`, `last_name`, optional `employee_id` (staff and evaluators) |
| POST | `/auth/verification/start` | "Verify your account" for a released user → `{session_id, email, email_required: true}`. Then send-otp / verify-otp. See Verify your account |
| POST | `/auth/verification/complete` | `session_id` (verified). Saves the verified email; returns the user as `/auth/me` does |
| POST | `/auth/change-password` | `current_password`, `new_password`, `confirm_new_password`. Signs out every device |
| POST | `/auth/student-profile/start` | `mobile_number` → `{session_id, mobile_number, mobile_verification_required: false, product_category}` |
| POST | `/auth/student-profile/complete` | `session_id`, `mobile_number`; NIAT also `university_id`, `batch_id`, `niat_id`. Returns the user + new tokens |
| POST | `/auth/profile/start` | Staff made by the Super Admin: `email` (their login email), `mobile_number` → `{session_id}`. Then send-otp / verify-otp |
| POST | `/auth/profile/complete` | `session_id`, `email`, `mobile_number`, `employee_id`. Returns the profile + new tokens |

Mobile numbers are exactly 10 digits (`9876543210`): no `+91`, spaces, dashes or letters. They are saved
as sent. Anything else is 422 `mobile_number: Mobile number must be exactly 10 digits`. This applies to
register/start (when a mobile is sent), evaluator sign-up, and both profile start/complete pairs. The
number is stored but not OTP-verified (phone OTP is not part of this service).

### Admin

Admin and Super Admin can call everything below except the Super Admin rows. A custom role needs the
permission shown. Without it: 403 `ADMIN_ACCESS_REQUIRED` ("Admin access required"), or
403 `SUPER_ADMIN_REQUIRED` ("Super admin access required") on Super Admin rows.

| Method | Path | Permission | Notes |
|---|---|---|---|
| GET | `/admin/overview` | `overview` | `total_users`, `student_count`, `evaluator_count`, `pending_count`, newest 5 `pending_evaluators` |
| GET | `/admin/users` | `student_management` or `overview` | No `page`: every student and evaluator. With `page`: `{items, total, page, page_size}`; filters `role`, `q`, `university_id`, `product_id`; `page_size` 1–100 (default 15) |
| GET | `/admin/users/export` | `student_management` | CSV, same filters, `role` defaults to student |
| GET / PATCH | `/admin/user/{id}` | `student_management` | PATCH body `{name}` |
| DELETE | `/admin/user/{id}` | Super Admin | Students only. Also removes their refresh tokens and sign-up / profile sessions |
| GET | `/admin/evaluators`, `/admin/evaluators/pending` | `evaluator_management` or `overview` | `?approval_status=pending` or `approved` |
| GET | `/admin/evaluators/{id}` | `evaluator_management` | |
| POST | `/admin/evaluators/{id}/approve` | `evaluator_management` | |
| DELETE | `/admin/evaluators/{id}` | Super Admin | |
| GET | `/admin/access/permissions` | Super Admin | The 12 assignable permissions |
| GET / POST | `/admin/access/roles` | Super Admin | POST `{name, permissions}`; the id is a slug of the name. 201 |
| PATCH / DELETE | `/admin/access/roles/{id}` | Super Admin | Renaming changes the id; its users follow |
| GET / POST | `/admin/access/users` | Super Admin | Staff accounts. POST `{first_name, last_name, email, password, role_id}` (`admin` or a custom role id). 201. They complete a staff profile on first login |
| PATCH / DELETE | `/admin/access/users/{id}` | Super Admin | PATCH `{first_name, last_name, role_id}` (no `role_id` for a Super Admin) |
| GET / PUT | `/super-admin/settings/registration` | Super Admin | Email/mobile flags for `student`, `evaluator`, `application_access`. Only the email flags have an effect. Replies include `pending_count` and `released_count` (see Verify your account). Challazo sets the same flags with `PUT /internal/settings/registration` |
| GET | `/products/admin` | `product_management` | Every product, active first |
| POST / PATCH / DELETE | `/products`, `/products/{id}` | `product_management` | |
| POST / PATCH / DELETE | `/universities`, `/universities/{id}` | `university_management` | Deleting a university deletes its batches |
| POST / PATCH / DELETE | `/universities/{id}/batches`, `/universities/{id}/batches/{batchId}` | `batch_management` | |

With `CATALOG_MANAGED_EXTERNALLY=true` the product, university and batch POST / PATCH / DELETE rows return
409 `CATALOG_MANAGED_EXTERNALLY` ("Products, universities and batches are managed in Challazo. Make this
change there."). The permission check still comes first.

With `STAFF_MANAGED_EXTERNALLY=true` the `/admin/access` role and staff POST / PATCH / DELETE rows and
`/admin/evaluators/{id}/approve` and `DELETE /admin/evaluators/{id}` return 409 `STAFF_MANAGED_EXTERNALLY`
("Roles, staff and evaluators are managed in Challazo. Make this change there."). The lists keep working.

### Internal (service to service)

Header `X-Internal-Secret: <INTERNAL_API_SECRET>`, no user token. 401 `INVALID_INTERNAL_SECRET` when wrong.

| Method | Path | Notes |
|---|---|---|
| GET | `/internal/users/{id}` | The user (same fields as `/auth/me`, including `custom_role_id`, `employee_id`, `approval_status`, `email_verified`, `phone_verified`) plus `is_active`, `mobile_number` (the same value as `mobile_no`) and `legacy_uid`. `{id}`: this service's user ID or challazo-backend's user ID (`legacy_uid`) |
| GET | `/internal/users/by-email?email=...` | The same body as `GET /internal/users/{id}`. The email is matched case-insensitively (spaces around it are ignored). 404 `USER_NOT_FOUND`; 422 `VALIDATION_ERROR` when `email` is missing or blank |
| POST | `/internal/users/lookup` | `{"user_ids": [...]}` (up to 500). Found users, in the order asked |
| POST | `/internal/users` | Create an account edited in Challazo; see Staff and roles from Challazo. `legacy_uid` optional. 201 with the user, including its `id` |
| PATCH | `/internal/users/{id}` | Change any of the fields listed there. Returns the user |
| PUT | `/internal/users/{id}/password` | `{"password"}`. 204 |
| DELETE | `/internal/users/{id}` | Delete any account except a Super Admin, with its refresh tokens and sessions. 204; 404 `USER_NOT_FOUND`; 409 `SUPER_ADMIN_DELETE_LOCKED` |
| POST | `/internal/users/import` | `{"users": [...]}` (up to 500). Import Challazo's users from Firebase; see User migration from Firebase |
| PUT | `/internal/roles/{id}` | `{"name", "permissions"}`. Create (201) or update (200) the role with exactly this id |
| POST | `/internal/roles/{id}/rename` | `{"new_id", "name"}` (`name` optional). Its users and permissions follow |
| DELETE | `/internal/roles/{id}` | 204. 409 `ROLE_IN_USE` while users have it, 409 `ROLE_BUILTIN` for Admin and Student |
| POST | `/internal/roles/sync` | `{"roles": [{"id", "name", "permissions"}]}` (up to 500) → `{total, created, updated, skipped, problems}` |
| GET | `/internal/settings/registration` | The stored switches with `pending_count`, `released_count` and `released_now: 0` |
| PUT | `/internal/settings/registration` | The registration switches. Same body as `PUT /super-admin/settings/registration`; replies like GET. See Registration switches from Challazo |
| POST | `/internal/settings/registration/release` | `{"batch_size": 1-500, "released_by": "<email>"}`. Asks the oldest waiting accounts to verify; replies like GET with `released_now`. See Verify your account |
| POST | `/internal/users/verification-required` | `{"emails": [...]}` (up to 1000). One-time copy of the accounts challazo-backend already released → `{updated, not_found}` |
| GET | `/internal/settings/profile-password` | `{configured, is_default}`. See Profile Password |
| POST | `/internal/settings/profile-password/verify` | `{"password"}` → `{valid}`. 429 `PROFILE_PASSWORD_LOCKED` after 5 wrong answers in 15 minutes |
| PUT | `/internal/settings/profile-password` | `{"current_password", "new_password", "changed_by"}` → `{configured: true, is_default: false}` |
| POST | `/internal/settings/profile-password/import` | `{"salt", "hash", "iterations", "is_default"}` → `{imported: true}`. One-time copy from challazo-backend |
| PUT | `/internal/catalog/products/{id}` | Create or update the product with exactly this ID |
| PUT | `/internal/catalog/universities/{id}` | Same for a university |
| PUT | `/internal/catalog/batches/{id}` | Same for a batch. Its `university_id` must exist here |
| DELETE | `/internal/catalog/products/{id}`, `/universities/{id}`, `/batches/{id}` | Delete; while users use it, mark it inactive. `{"id", "result": "deleted" \| "deactivated"}`. 404 when unknown |
| POST | `/internal/catalog/sync` | `{"products": [...], "universities": [...], "batches": [...]}`, the whole catalog. Counts per kind |

`/internal/users/{id}` has what challazo-backend needs for its current user: `id`, `email`, `first_name`,
`last_name`, `name`, `role`, `product_id`, `product_category`, `university_id`, `batch_id`, `niat_id`,
`mobile_number`, `profile_completed`, `approval_status`, `is_active`.

`DELETE /internal/users/{id}` removes the user with their refresh tokens, their profile and reset sessions
and any sign-up session for their email, so they can't refresh, log in or finish a sign-up afterwards. An
access token they already hold keeps a valid signature until it expires (about 15 minutes), but there is no
user behind it: `/auth/me` returns 404.

#### Staff and roles from Challazo

Roles, staff and evaluators are edited in Challazo (challazo-backend) and sent here; staff log in here. Turn on
`STAFF_MANAGED_EXTERNALLY` so this service's own edits can't drift from Challazo's.

**Roles** keep **challazo-backend's id exactly as sent**; it is never re-slugged, so `custom_role_id` means the
same role in both services. Ids are 1–80 characters. `admin` and `student` are built in (409 `ROLE_BUILTIN`);
`super_admin`, `evaluator` and `custom` are reserved (409 `ROLE_RESERVED`). `permissions` replaces the role's
list and must use the 12 assignable keys (`GET /admin/access/permissions`); any other key is 400
`UNKNOWN_PERMISSION` and nothing is saved. In `POST /internal/roles/sync`, built-in and reserved ids, unknown
keys and blank ids or names are listed in `problems` (`{"id", "result": "skipped", "reason"}`) and skipped; the
other roles are still saved. Roles missing from the list are left alone. After a role change, tokens already
issued keep the old permissions until they expire (about 15 minutes); the next refresh has the new ones.

**`POST /internal/users`**:

```json
{"legacy_uid": "<challazo-backend user ID>", "email": "staff@example.com", "first_name": "Sita",
 "last_name": "Rao", "role": "custom", "custom_role_id": "campus-team", "approval_status": null,
 "profile_completed": false, "password": "optional"}
```

- `legacy_uid`: optional (up to 128 characters). When sent, it must be free (409 `LEGACY_UID_TAKEN`) and works
  as `{id}` in the other `/internal/users` calls. Without it (or blank), the user is known by this service's own
  `id`, which the 201 reply returns; use that `id` in later calls. The token then has no `legacy_uid` claim.
- `role`: `super_admin`, `admin`, `custom`, `evaluator` or `student`. `custom` needs `custom_role_id`, an existing
  role (404 `ROLE_NOT_FOUND`; the built-in `student` role can't be given). `custom_role_id` alone means `custom`;
  `custom_role_id: "admin"` makes an Admin. 400 `INVALID_ROLE`, `CUSTOM_ROLE_ID_REQUIRED`.
- `approval_status`: `pending` or `approved`, for evaluators (default `pending`) and students (default
  `approved`). Staff have none; it is ignored for them.
- `profile_completed`: default `false` for admin, custom-role staff and students (they complete their profile at
  first login), `true` for Super Admins and evaluators. Those two have no profile setup, so `false` is 400
  `PROFILE_NOT_REQUIRED`.
- `password`: optional, sign-up rules. Without one the user sets it with forgot password.
- 409 `EMAIL_TAKEN` or `LEGACY_UID_TAKEN`.

**`PATCH /internal/users/{id}`**: any of `first_name`, `last_name`, `role`, `custom_role_id`, `approval_status`,
`profile_completed`, `employee_id`, `mobile_number`, `email_verified`, `phone_verified`, `is_active`. Fields left
out (or `null`) stay; `""` clears `employee_id` or `mobile_number`.

- Role rules as above. A Super Admin's role can't be changed (409 `SUPER_ADMIN_ROLE_LOCKED`). Moving to staff
  drops the approval status; moving to evaluator gives `pending` unless one is sent, and marks the profile
  complete.
- Approving an approved evaluator succeeds.
- `employee_id` and `mobile_number` must be free (409 `EMPLOYEE_ID_TAKEN`, `PHONE_TAKEN`); `mobile_number` is 10
  digits, `+91` in front is removed.
- `email_verified: true` marks the email verified now; `false` clears it.
- `is_active: false` disables the account and revokes its refresh tokens; login then gives 403 `ACCOUNT_DISABLED`.

**`PUT /internal/users/{id}/password`** saves BCrypt, deletes any Firebase hash and revokes every refresh token.

Staff log in with `POST /auth/login` like everyone else. The token carries `role`, `permissions`,
`profile_completed` and `legacy_uid` (when the user has one); `custom_role_id`, `custom_role_name` and `approval_status` are in the login
response body and in `GET /internal/users/{id}`, not in the token. `/auth/refresh` works while
`profile_completed` is false.

#### Registration switches from Challazo

The Super Admin turns the email and mobile checks on or off in Challazo; challazo-backend sends them here with
`PUT /internal/settings/registration` (header `X-Internal-Secret`). Without that call the stored flags stay on.

```json
{"student":            {"email_verification_enabled": false, "mobile_verification_enabled": false},
 "evaluator":          {"email_verification_enabled": true,  "mobile_verification_enabled": false},
 "application_access": {"email_verification_enabled": true,  "mobile_verification_enabled": false}}
```

- All three blocks are required (422 `VALIDATION_ERROR`); a flag left out inside a block means on. The reply is
  the saved flags with the counts below, as from `GET /internal/settings/registration`.
- `student` email off: `POST /auth/register/start` works as usual and sends no code; skip send-otp and
  verify-otp and call `POST /auth/register/complete` with the session. The student is saved with the email not
  verified. With it on, complete without a verified email is 403 `NOT_VERIFIED`.
- `evaluator` email: the same for `POST /auth/register/evaluator/complete`.
- `application_access` email: whether Admin and custom-role staff verify their email during profile setup.
- Mobile flags are stored and shown, but have no effect: phone OTP is not built in this service.
- `GET /auth/registration-config` shows the stored flags, so the sign-up screens know whether to ask for the code.

#### Verify your account

Existing accounts whose email was never verified are asked to verify it at login, a batch at a time. This service
is the only place for it (challazo-backend's Firestore flow moved here, with the same rules and codes).

An account counts when its role is student, evaluator, admin or custom (never super_admin), the email switch for
that role is on, and `email_verified_at` is empty. It is **waiting** until released, then **released**
(`verification_required` true).

- **Release** (`POST /internal/settings/registration/release`): marks the oldest `batch_size` waiting accounts
  (by `created_at`, then id) with `verification_required`, `verification_released_at` and `verification_released_by`.
  No email is sent. The reply has the switches, `pending_count` (still waiting), `released_count` (released, not
  verified yet) and `released_now`. 400 `INVALID_BATCH_SIZE` outside 1–500; 400 `EMAIL_VERIFICATION_OFF`
  ("Turn email verification on before sending it to users") when no role has the email switch on.
- **Popup**: for a released account with its role's switch on, `verification_due.email` is true in login, refresh
  and `/auth/me`. Turning the switch off hides it again; the account stays released.
- **Verify** (signed in, same token as `/auth/me`; while `profile_completed` is false these return
  `PROFILE_INCOMPLETE`, as in challazo-backend):
  1. `POST /auth/verification/start` → `{session_id, email, email_required: true}` for the account's own email.
     403 `VERIFICATION_NOT_REQUIRED` when the role doesn't use it or the account wasn't released; 400
     `ALREADY_VERIFIED` when nothing is due. Starting again replaces the earlier session.
  2. `POST /auth/email/send-otp` and `/auth/email/verify-otp` with that session, with the usual limits (60 s between
     codes, 5 per email per hour, 5 wrong tries). An existing evaluator without an `@nxtwave.co.in` email can verify.
  3. `POST /auth/verification/complete` `{session_id}`: checked in this order: 400 `PURPOSE_MISMATCH` (not an
     account verification session), 403 `SESSION_INVALID` (another account's), 400 `ALREADY_VERIFIED`, 403
     `NOT_VERIFIED` (code not verified, or another email). Then `email_verified_at` is set,
     `verification_required` cleared, the session deleted, and the user returned as `/auth/me` shows it.
- **One-time copy** (`POST /internal/users/verification-required`): for accounts challazo-backend released before
  the move. Each known email (case ignored) that is not verified gets `verification_required` true; `updated`
  counts them, `not_found` lists emails with no account. The release date and releaser are left empty.

#### Profile Password

The Super Admin's second password. It is never used to sign in; Challazo asks for it before dangerous actions
such as Reset Database and Delete hackathon. It moved here from challazo-backend's `app_settings/security`.

- Stored in `app_settings` under `profile_password` as `{"hash": "<BCrypt>", "is_default": true|false}`, plus
  `"legacy"` while a copied backend hash is held. The plain password is never stored or logged. No migration
  was needed.
- **Default**: at startup, when there is no `profile_password` row, the default `12345678` is stored with
  `is_default: true` (as challazo-backend's seeder does). verify and change also store it if the row is missing.
  `GET` only reads, so it shows `configured: false` when the row is missing.
- **Verify** (`POST .../verify`): `{valid: true|false}`.
- **Change** (`PUT`): 400 `PROFILE_PASSWORD_INCORRECT` when `current_password` is wrong. 400
  `PROFILE_PASSWORD_INVALID` when `new_password` is shorter than 6 characters or longer than 72 bytes (BCrypt
  reads only 72). Then the new BCrypt hash is saved with `is_default: false`. `changed_by` becomes the row's
  `updated_by` when it is this service's user id or a user's `legacy_uid`; otherwise it is left empty.
- **Wrong answers**: every wrong password in verify or change counts. After 5 in 15 minutes (from the first one),
  verify and change return 429 `PROFILE_PASSWORD_LOCKED` until the 15 minutes are over. A right answer resets the
  count. The count is kept in `app_settings` under `profile_password_attempts`, so it is shared by every instance.
- **Import** (`POST .../import`): challazo-backend's `profile_password_salt`, `profile_password_hash` (hex),
  the PBKDF2 iterations it used (`PROFILE_PASSWORD_PBKDF2_ITERATIONS`, 120000 by default) and
  `is_default_profile_password`. Allowed while the stored password is still the default or missing; otherwise
  409 `PROFILE_PASSWORD_ALREADY_SET`. It is kept as `legacy` and checked the backend's way: PBKDF2-HMAC-SHA256
  over the password with the salt text's UTF-8 bytes, as a hex digest. The first right answer replaces it with a
  BCrypt hash and removes `legacy`.

#### Catalog sync from Challazo

Products, universities (campuses) and batches are managed in Challazo (challazo-backend, Firestore) and
copied here with the **same IDs**. Challazo's IDs are 32 hex characters without hyphens; the hyphenated
UUID form is accepted too, and both mean the same row. Responses show the hyphenated form.
The same goes for `product_id` on sign-up, `university_id` / `batch_id` on profile completion and the
admin users filters, and for IDs in URLs (for example `GET /universities/{id}/batches`), so clients can
send the IDs Challazo shows them.

Bodies are the items challazo-backend returns from its own `GET /products`, `GET /universities` and batch
list, sent as they are (`push_catalog_item` / `sync_catalog` in its `auth_service_client.py`). The fields
used are below; `id` (checked against the URL on PUT), `display_label`, `university_name`, `created_by`,
`created_at`, `updated_at` and any other field are accepted and otherwise ignored. `null` and missing
fields get the defaults shown:

| Kind | Fields |
|---|---|
| Product | `name`, `category` (`NIAT` / `NON_NIAT` / `GENERAL`), `associate_all_niat_campuses`, `profile_verification_enabled`, `is_active` (default `true`) |
| University | `name`, `location`, `college_type` (`"Non NIAT"`, otherwise NIAT), `total_students` (kept only for NIAT) |
| Batch | `university_id`, `name`, `total_students` (optional) |

In `POST /internal/catalog/sync` every item also needs its `id`, and every batch's `university_id` must be in
the same request's universities. All three lists are required; an empty list means none.

- **Upsert**: the row with that ID is created or updated. On PUT a body `id`, when sent, must match the URL.
- **Same name, other ID**: a row here with the same product name, the same university name + location, or
  the same batch name in the university, but a different ID, is deleted when no user uses it, so Challazo's
  ID takes its place.
- **Seeded products**: when one of the seeded defaults (NIAT, NxtWave Academy, NxtWave Launchpad, General)
  has users and Challazo has a product with the same name (case ignored) and the same category, its users
  are moved to Challazo's product and the seeded row is deleted, in the same transaction.
- Otherwise a clash with a used row fails with 409 `CATALOG_ID_CONFLICT`, a message naming the row, both IDs
  and the user count, and nothing changes: a used product that isn't seeded, a seeded product whose
  category differs from Challazo's, a used university or batch, and a used General product when Challazo's
  GENERAL product has another name (no same-name product to move its users to).
- **Missing from a full sync**: deleted when no user uses it, otherwise marked inactive (`is_active: false`).
  Inactive universities and batches are left out of the sign-up lists and can't be picked when completing a
  profile (400 `UNIVERSITY_INACTIVE` / `BATCH_INACTIVE`); inactive products are already left out of sign-up.
  Users keep what they have.
- The sync response counts, per kind, `created`, `updated`, `replaced`, `deleted` and `deactivated` (rows
  that were already inactive are not counted again), and `users_moved` (products only).
- A full sync is one transaction: on any error nothing changes.

#### User migration from Firebase

`POST /internal/users/import` copies Challazo's existing users from Firebase, so they keep their password
and their Firebase user ID. Run the catalog sync first: products, campuses and batches must already be here.

```json
{"users": [{
  "legacy_uid": "Xq3fZ9kLmN0pQrStUvWxYz123456", "email": "asha@example.com",
  "first_name": "Asha", "last_name": "Rao", "role": "student",
  "product_id": "faaea3900f345ac680348e0941f6ba3e", "university_id": "...", "batch_id": "...",
  "niat_id": "NIAT-7", "mobile_number": "+919876543210", "profile_completed": true,
  "approval_status": "approved", "is_active": true, "employee_id": null, "phone_verified": false,
  "created_at": "2025-03-04T10:15:30+05:30",
  "firebase_password_hash": "<passwordHash from the Firebase export>", "firebase_salt": "<salt>"}]}
```

- **Roles**: `student`, `evaluator`, `admin`, `super_admin`, or a custom staff role by its name or key from
  the roles table (`"custom"` with `custom_role_id` works too). An unknown role skips the user, so send the
  roles first (`POST /internal/roles/sync`).
- **Staff fields**: `employee_id` (one another user has is left out and reported, like a NIAT ID),
  `phone_verified`, and `profile_completed` (admin and custom-role staff with `false` complete the staff profile
  at first login). Super Admins and evaluators always count as complete: they have no profile setup here.
- **Passwords**: the Firebase hash and salt (base64, as Firebase exports them) are kept until the user's first
  login, which checks them with Firebase's modified scrypt and the `FIREBASE_HASH_*` settings, then saves
  BCrypt. A user without a usable hash (for example a phone-only account) is imported without a password and
  reported; they set one with forgot password.
- **Safe to run again**: a user is found by `legacy_uid`, then by email, and updated, never duplicated. On
  update, empty fields keep their values, and a BCrypt password (the user has logged in since) is never
  replaced by the Firebase hash. The same email under another `legacy_uid` is skipped.
- **Existing users**: a user this service already had (not made by an import, for example the Super Admin)
  who matches by email keeps their password, profile and role; only `legacy_uid` is set, and the role changes
  only to `super_admin`. Reported as `matched_existing`, on every run.
- **Catalog IDs**: hex or hyphenated, and they must exist; a missing or invalid one skips the user. A batch
  must belong to the campus; a batch without a campus takes the batch's campus.
- **Mobile numbers**: `+91` is removed. If what's left isn't exactly 10 digits, or another user has the
  number, the user is saved without a mobile number and reported. A NIAT ID another user has is left out the
  same way.
- **Only a login** (no role, product or campus): imported as a student with `profile_completed: false`, so they
  complete the profile at first login.
- `created_at` (ISO-8601 with or without offset, or epoch seconds or milliseconds) is kept as the account's
  creation time. Imported users count as email verified.
- Each user is saved in a transaction of its own, so one bad row doesn't undo the others.

The response counts `created`, `updated`, `matched_existing` and `skipped`, and has one line per user that
needs a look: `{"legacy_uid", "email", "result", "reason"}`. Password hashes are never returned or logged.

## Errors

Every error has the shape `{"detail": {"code": "...", "message": "..."}}`.

| Code | Status | When |
|---|---|---|
| `VALIDATION_ERROR` | 422 | Bad body or query parameter; the message names the field |
| `NOT_AUTHENTICATED` | 401 | No access token |
| `INVALID_TOKEN` | 401 | Bad or expired access token |
| `INVALID_REFRESH_TOKEN` | 401 | Missing, expired, revoked or reused refresh token |
| `INVALID_CREDENTIALS` | 401 | Wrong email or password, or an account without a password |
| `ACCOUNT_DISABLED`, `EVALUATOR_PENDING` | 403 | Can't log in |
| `PROFILE_INCOMPLETE` | 403 | Profile not done yet |
| `ADMIN_ACCESS_REQUIRED`, `SUPER_ADMIN_REQUIRED` | 403 | Missing permission |
| `ACCOUNT_NOT_FOUND` | 404 | Forgot password for an email with no account |
| `SESSION_NOT_FOUND` / `SESSION_EXPIRED` | 404 / 400 | Unknown or expired sign-up, profile or reset session |
| `PURPOSE_MISMATCH`, `ROLE_MISMATCH` | 400 | Session used for the wrong flow |
| `SESSION_INVALID` | 403 | Profile or account verification session of another user |
| `VERIFICATION_NOT_REQUIRED` | 403 | Verify your account: the role doesn't use it, or the account wasn't released |
| `INVALID_BATCH_SIZE`, `EMAIL_VERIFICATION_OFF` | 400 | Release: `batch_size` outside 1–500, or every email switch is off |
| `PROFILE_PASSWORD_INCORRECT`, `PROFILE_PASSWORD_INVALID` | 400 | Profile Password change: wrong current password, or new one shorter than 6 characters or over 72 bytes |
| `PROFILE_PASSWORD_LOCKED` | 429 | 5 wrong Profile Passwords in 15 minutes |
| `PROFILE_PASSWORD_ALREADY_SET` | 409 | Profile Password import after it was changed |
| `EMAIL_TAKEN`, `PHONE_TAKEN`, `MOBILE_TAKEN`, `EMPLOYEE_ID_TAKEN`, `NIAT_ID_TAKEN` | 409 | Already used |
| `EMAIL_MISMATCH` | 400 / 403 | Email doesn't match the session or the account |
| `ALREADY_VERIFIED` | 400 | Email already verified, or nothing left to verify (Verify your account) |
| `RATE_LIMITED`, `RESEND_COOLDOWN` | 429 | Too many codes |
| `NO_CODE`, `EXPIRED`, `INVALID_CODE` | 400 | OTP problems |
| `TOO_MANY_ATTEMPTS` | 429 | 5 wrong codes |
| `EMAIL_SEND_FAILED` | 503 | SMTP failed |
| `NOT_VERIFIED`, `IDENTIFIER_MISMATCH` | 403 | Completing sign-up, a profile, a password reset or account verification without a verified, matching email or mobile |
| `PRODUCT_ID_REQUIRED`, `PRODUCT_NOT_SELECTABLE`, `PRODUCT_INACTIVE` | 400 | Sign-up product |
| `GENERAL_PRODUCT_MISSING` | 404 | No GENERAL product |
| `PROFILE_NOT_REQUIRED` / `PROFILE_ALREADY_COMPLETE` | 403 / 409 | Wrong profile flow, or already done |
| `CAMPUS_REQUIRED`, `BATCH_REQUIRED`, `NIAT_ID_REQUIRED`, `CAMPUS_NOT_NIAT` | 400 | NIAT profile |
| `CURRENT_PASSWORD_REQUIRED` / `CURRENT_PASSWORD_INCORRECT` | 400 / 401 | Change password |
| `EMPLOYEE_ID_REQUIRED` | 400 | Blank employee id on PATCH /auth/me |
| `USER_NOT_FOUND`, `EVALUATOR_NOT_FOUND`, `ROLE_NOT_FOUND` | 404 | |
| `NOT_A_STUDENT`, `NOT_AN_EVALUATOR` | 409 (400 on approve) | Wrong kind of user (admin endpoints) |
| `ALREADY_APPROVED` | 409 | |
| `INVALID_ROLE`, `INVALID_APPROVAL_STATUS`, `UNKNOWN_PRODUCT`, `INVALID_PRODUCT_ID`, `INVALID_UNIVERSITY_ID` | 400 | Bad admin list filter (an unknown university is 400 `UNKNOWN_UNIVERSITY` here) |
| `ROLE_RESERVED`, `ROLE_EXISTS`, `ROLE_BUILTIN`, `ROLE_IN_USE` | 409 | Roles |
| `UNKNOWN_PERMISSION`, `ROLE_ID_REQUIRED` | 400 | Roles and staff users |
| `SUPER_ADMIN_ROLE_LOCKED`, `SUPER_ADMIN_DELETE_LOCKED` | 409 | A Super Admin can't be changed or deleted |
| `CUSTOM_ROLE_ID_REQUIRED` | 400 | Internal users: role `custom` without `custom_role_id` |
| `PROFILE_NOT_REQUIRED` | 400 | Internal users: `profile_completed: false` for a Super Admin or evaluator |
| `LEGACY_UID_TAKEN` | 409 | Internal users: another account has this `legacy_uid` |
| `STAFF_MANAGED_EXTERNALLY` | 409 | Admin role, staff or evaluator change while `STAFF_MANAGED_EXTERNALLY=true` |
| `INVALID_INTERNAL_SECRET` / `INTERNAL_API_DISABLED` | 401 / 503 | Internal API |
| `UNIVERSITY_INACTIVE`, `BATCH_INACTIVE` | 400 | NIAT profile with a campus or batch Challazo removed |

Catalog codes:

| Code | Status | When |
|---|---|---|
| `PRODUCT_NOT_FOUND` | 404 | Unknown product id |
| `PRODUCT_EXISTS` | 409 | Product name taken (case ignored) |
| `GENERAL_PRODUCT_EXISTS` | 409 | A second GENERAL product |
| `GENERAL_PRODUCT_LOCKED` | 409 | Deleting, deactivating or changing the category of the GENERAL product |
| `ASSOCIATE_ALL_NIAT_ONLY` | 400 | `associate_all_niat_campuses` on a non-NIAT product |
| `PRODUCT_HAS_USERS` | 409 | Deleting or changing the category of a product students use |
| `UNKNOWN_UNIVERSITY` | 404 | Unknown university id |
| `UNIVERSITY_EXISTS` | 409 | Name + location taken (case ignored) |
| `UNKNOWN_BATCH` | 404 | Unknown batch, or a batch of another university |
| `BATCH_EXISTS` | 409 | Batch name taken in this university (case ignored) |
| `BATCH_UNIVERSITY_MISMATCH` | 409 | Batch of another university |
| `CATALOG_MANAGED_EXTERNALLY` | 409 | Admin catalog change while `CATALOG_MANAGED_EXTERNALLY=true` |
| `CATALOG_ID_CONFLICT` | 409 | Sync: a row with the same name but another ID is used by users, and its users can't be moved (see Catalog sync) |
| `BATCH_HAS_USERS` | 409 | Sync: moving a batch that students are in to another university |
| `CATALOG_CONFLICT` | 409 | Sync: the data clashes with what is stored (for example two items swapping names in one request) |
| `UNKNOWN_UNIVERSITY` | 422 | Sync: a batch whose university is not here |

To return a business error in code, throw `AppException(HttpStatus, code, message)`;
`GlobalExceptionHandler` (in `common`) formats it. Unexpected errors return 500 `INTERNAL_ERROR`.

## Database migrations

Flyway runs on startup from `src/main/resources/db/migration` (V1–V11). Add a new
`V<n>__<description>.sql` for every schema change; never edit one that has already run.

- `V11__account_verification.sql`: adds `verification_required` (default false), `verification_released_at` and
  `verification_released_by` to `users`, an index for picking the oldest waiting accounts, and the
  `account_verification` session purpose.

## Docker image

```powershell
docker build -t challazo-auth-service .
```

## Deployment (Cloud Run)

`cloudbuild.yaml` builds the Docker image, pushes it to Artifact Registry
(`asia-south1-docker.pkg.dev/$PROJECT_ID/challazo-auth-service/challazo-auth-service`, tagged with the
commit `$SHORT_SHA` and `latest`; the repository is created on the first run) and deploys the Cloud Run
service `challazo-auth-service` in `asia-south1`, open to the internet (`--allow-unauthenticated`).
Like challazo-backend, it is run by a **Cloud Build trigger** on a branch push; nothing deploys from
this repo by hand.

**One-time setup**

1. A Cloud SQL for PostgreSQL instance with a database and user for this service (defaults
   `challazo_auth` / `challazo_auth`). Flyway creates the tables on the first start.
2. A runtime service account with these roles:
   - **Cloud SQL Client** (`roles/cloudsql.client`)
   - **Secret Manager Secret Accessor** (`roles/secretmanager.secretAccessor`)
3. These secrets in Secret Manager (the deploy reads `:latest`). They never go in `cloudbuild.yaml`:

   | Secret | Value |
   |---|---|
   | `DB_PASSWORD` | The Cloud SQL user's password |
   | `SMTP_USERNAME` / `SMTP_PASSWORD` | Brevo SMTP login |
   | `JWT_PRIVATE_KEY` / `JWT_PUBLIC_KEY` | RS256 key pair (see Configuration above) |
   | `OTP_PEPPER` | A long random value |
   | `INTERNAL_API_SECRET` | A long random value, shared with the services that call `/internal/**` |
   | `SUPER_ADMIN_PASSWORD` | The first Super Admin's password (8+ characters, a letter and a number) |
   | `FIREBASE_HASH_SIGNER_KEY` / `FIREBASE_HASH_SALT_SEPARATOR` / `FIREBASE_HASH_ROUNDS` / `FIREBASE_HASH_MEM_COST` | Challazo's Firebase password hash parameters (Firebase console: Authentication, Users, "Password hash parameters"). The deploy fails until all four exist |

   If challazo-backend's secrets live in the same project, `SMTP_USERNAME` / `SMTP_PASSWORD` already exist.
4. A Cloud Build trigger on the deploy branch using `cloudbuild.yaml`, with these substitutions set:
   - `_RUNTIME_SA`: the service account email from step 2
   - `_CLOUD_SQL_INSTANCE`: the instance connection name, `PROJECT_ID:asia-south1:INSTANCE`
   - `_SUPER_ADMIN_EMAIL`: the first Super Admin (empty skips it)

   The Cloud Build service account needs to deploy Cloud Run, act as the runtime service account and
   write to Artifact Registry.

**Other substitutions** (defaults at the top of `cloudbuild.yaml`): `_SERVICE_NAME`, `_AR_REPO`,
`_DB_NAME`, `_DB_USERNAME`, `_SMTP_HOST` / `_SMTP_PORT` / `_SMTP_FROM` / `_SMTP_FROM_NAME` (Brevo),
`_ALLOWED_ORIGINS` (the same list as challazo-backend), `_SWAGGER_ENABLED` (`'true'`; set `'false'` for
production), `_JWT_ISSUER`, `_JWT_KEY_ID` (change it when the key pair changes), `_MEMORY` (`1Gi`;
`512Mi` is the least it runs in), `_MIN_INSTANCES` / `_MAX_INSTANCES` (`1` / `10`; one instance
always stays warm, so there is a small cost even with no traffic), `_CATALOG_MANAGED_EXTERNALLY`
(`'true'`: the catalog comes from Challazo, see Catalog sync above) and `_STAFF_MANAGED_EXTERNALLY` (`'true'`:
roles, staff and evaluators come from Challazo, see Staff and roles from Challazo).

**How it runs on Cloud Run**

- Database: `--add-cloudsql-instances` plus a `DB_URL` that uses the Cloud SQL connector
  (`jdbc:postgresql:///DB?cloudSqlInstance=...&socketFactory=com.google.cloud.sql.postgres.SocketFactory`).
  Locally `DB_URL` keeps its default and Docker Compose works as before.
- Plain env vars: `COOKIE_SECURE=true`, `COOKIE_SAME_SITE=none`, `MAIL_LOG_OTP=false`, `SMTP_AUTH` /
  `SMTP_STARTTLS=true`, `ALLOWED_ORIGINS`, `SWAGGER_ENABLED`, `CATALOG_MANAGED_EXTERNALLY`, `STAFF_MANAGED_EXTERNALLY`, `JWT_ISSUER`, `JWT_KEY_ID`,
  `SUPER_ADMIN_EMAIL` and the SMTP and DB values. `--set-env-vars` replaces all plain env vars on each deploy.
- `SPRING_PROFILES_ACTIVE=prod`, so the `local` profile (dev JWT keys, OTP codes in the log) is
  never on. Without real JWT keys the app refuses to start.

## CI

`.github/workflows/ci.yml` runs `./mvnw verify` and builds the Docker image on every pull request and on pushes to `main`.
