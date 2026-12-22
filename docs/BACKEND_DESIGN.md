# SCMS Backend Design

Design for the Smart Community Management System backend, derived from:

- `SCMS_API_Specification.yaml` (OpenAPI 3.1: 104 paths, 151 operations, 124 schemas)
- `SCMS_Data_Layer_Specification` (Part A: form fields and validation; Part B: PostgreSQL design, 20 tables)

Target stack is what the repo already has: Spring Boot 4.0.5, Java 21, Gradle, JPA.

Status: proposal. Sections 9 and 10 list what the specs leave open or get wrong; those need a decision before the affected module is built.

---

## 1. Shape of the system

A **modular monolith**: one deployable Spring Boot service, one PostgreSQL database, packaged by feature. The domain is wide (12 modules) but not high-traffic per tenant, and nearly every module joins against users and units, so separate services would add cost without buying anything yet. Module boundaries are kept strict so billing or notifications can be split out later.

```
Flutter app (resident) ─┐
Guard tablet ───────────┼─► /v1 REST API ──► module services ──► PostgreSQL 15+ (RLS)
Admin web ──────────────┘        │                  │
                                 │                  ├─► object storage (S3-compatible)
Payment gateway ── webhook ──────┘                  └─► outbox ─► push / email / SMS / WhatsApp
```

| Concern | Choice |
|---|---|
| Database | PostgreSQL 15+, schema owned by Flyway migrations (`ddl-auto=validate`) |
| Persistence | Spring Data JPA / Hibernate; native SQL only for reports |
| Auth | Self-issued JWT access token + rotating opaque refresh token |
| Files | S3-compatible object storage behind a `FileStorage` interface; DB stores object keys |
| Async work | Transactional outbox table + scheduled dispatcher (no message broker yet) |
| Scheduling | Spring `@Scheduled` with a DB lock (ShedLock) so jobs are safe on more than one instance |
| Cache / rate limit | In-process (Caffeine, Bucket4j) to start; move to Redis when running more than one instance |
| Tests | JUnit + Testcontainers PostgreSQL (RLS and exclusion constraints cannot be tested on H2) |

## 2. Package layout

```
com.scms.scmsBackend
├── common
│   ├── tenant        TenantContext, tenant filter, RLS transaction hook
│   ├── security      JWT config, CurrentUser, permission checks, rate limiting
│   ├── web           error handler, pagination envelope, Jackson config
│   ├── persistence   BaseEntity, auditing, encrypted-column converter, number sequences
│   ├── storage       FileStorage + upload validation
│   ├── notification  outbox, channel senders (push/email/SMS/WhatsApp)
│   └── audit         audit log writer
├── auth              login, register, OTP, password reset, sessions
├── user              users, profiles, guard profiles, import/export
├── unit              units, residents, blocks, move-in/out applications
├── visitor           passes, walk-ins, check-in/out, QR, blacklist
├── vehicle           registration, approval, stickers, plate lookup
├── guard             incidents, SOS, patrols, shifts   (API tag "Security"; renamed to avoid clashing with Spring Security)
├── facility          facilities, availability, bookings
├── billing           fee config, invoices, payments, gateway, reports
├── maintenance       tickets, comments, defects
├── announcement      announcements, acknowledgements
├── community         forum, marketplace, events, polls
└── document          documents, versions, acknowledgements
```

Inside each module: `api` (controllers, request/response records), `domain` (entities, enums, state rules), `service`, `repository`.

Rules that keep it modular:

- A module's repositories and entities are private to it. Other modules call its service interface or reference rows by ID.
- Side effects that cross modules (notify, audit, "booking created so raise a charge") go through Spring application events handled `AFTER_COMMIT`, not direct calls.
- `unit` exposes one `UnitAccess` service ("is this user an active resident of this unit?", "which units does this user have?"). Every resident-facing endpoint uses it; nothing else re-implements ownership checks.

## 3. Multi-tenancy

Shared database, shared schema, `tenant_id` on every table, as the data spec says. Enforced in two independent layers so a bug in one does not leak data:

1. **Application layer.** Entities carry Hibernate `@TenantId`; Hibernate adds the `tenant_id` predicate to every query and sets it on insert.
2. **Database layer.** Row-level security on every tenant table. At the start of each transaction the app runs `select set_config('app.current_tenant', :tenantId, true)`. This is transaction-local, which matters: a session-level `SET` (as shown in the spec) would leak the previous request's tenant through the connection pool.

Requirements for RLS to actually hold:

- The app connects as a role (`scms_app`) that does **not** own the tables and has no `BYPASSRLS`. Flyway runs as the owner role. Tables use `FORCE ROW LEVEL SECURITY`.
- Policies cover child tables too. The spec omits `tenant_id` on `invoice_items` and `payment_allocations`; add it.
- With the setting unset, `current_setting('app.current_tenant')` raises an error. Keep that: it fails closed.

**Where the tenant comes from.** After login it is the `tid` claim in the JWT. If the `X-Tenant-ID` header is sent it must equal the claim, otherwise 403; the header is never trusted on its own. Unauthenticated endpoints (`/auth/login`, `/auth/register`, forgot/reset password) need the header, because email and phone are only unique per tenant. See open question 9.1.

**Outside a request.** Scheduled jobs loop over active tenants and open one tenant-scoped transaction per tenant. The payment webhook resolves the tenant from the payment reference it created earlier, through a narrowly scoped lookup function. `super_admin` and tenant onboarding are a platform concern: a separate `/platform` API using a separate DB role, built after v1.

## 4. Authentication and authorisation

**Keycloak is the identity provider** (decided after the first draft; this replaces self-issued tokens).

- Keycloak (realm `scms`, client `scms-backend`) stores passwords and issues tokens. The backend stores no password hash; `users.keycloak_id` links a local user to the Keycloak account.
- The apps keep their native login form. `POST /auth/login` looks up the tenant's user, then exchanges the credentials with Keycloak (direct access grant) and returns Keycloak's tokens with the profile. Every other request is validated as a Keycloak JWT (resource server).
- Access token: 15 minutes, claims `sub` (Keycloak user id), `tenant_id` (user attribute), `realm_access.roles`, `sid`.
- Refresh token: 24 hours, or a 30-day offline token with `remember_me`. `POST /auth/logout` ends the Keycloak session, which kills its refresh token; the access token dies within 15 minutes.
- Lockout is enforced by the backend (it sees every attempt), because Keycloak does not report a locked account distinctly on this grant.
- Limits: emails are unique across the realm, so one email cannot belong to two condos until tenants get separate realms or Keycloak Organizations. The direct access grant is deprecated in OAuth 2.1; moving the apps to Authorization Code + PKCE later would change only the login call.
- Still to build on Keycloak's admin API: registration, OTP, password reset/change, session list.

**Account rules from the spec**

- Password: min 8, upper/lower/digit/special, not in the last 3 (needs a `password_history` table). Hash with Argon2id.
- Lockout: `failed_login_count` reaching 5 sets `locked_until` for 15 minutes and returns 423. Thresholds are my proposal; the spec only defines the columns and status code.
- OTP: 6 digits, 5 minutes, stored hashed, max 5 attempts, resend throttled (429). Expired returns 410.
- Reset token: 1 hour, single use, stored hashed, 410 when expired.
- Guards: login from a tablet must match `guard_profiles.device_bound` when one is set.
- Phone change in profile requires OTP before the new number is saved.

**Authorisation** is two questions on every request:

1. *Role*: may this role call this operation? Declared with `@PreAuthorize` on the service method.
2. *Scope*: for residents, is the target row tied to one of their units (or created by them)? Answered by `UnitAccess`. A resident asking for another unit's invoice gets 404, not 403, so IDs cannot be probed.

| Module | Resident / tenant | Guard | Supervisor | Finance officer | Management admin |
|---|---|---|---|---|---|
| Users | own profile | own profile | own profile | own profile | full |
| Units | own units, read | read (lookup) | read | read | full |
| Visitors | own unit's passes, approve walk-ins | walk-in, scan, check-in/out, active list | + override `block` flag | none | full, blacklist |
| Vehicles | own unit's vehicles | plate lookup | plate lookup | none | approve, sticker |
| Incidents / SOS | trigger SOS, see own | report, acknowledge, resolve | + assign | none | full |
| Patrols / shifts | none | own | all guards | none | read |
| Facilities | book, cancel own | booking check-in | read | read | full, approve |
| Billing | own unit's invoices, pay | none | none | full | read, adjust |
| Maintenance | create, comment, confirm own | none | none | read | full |
| Announcements / documents | read targeted, acknowledge | read | read | read | full |
| Community | post, vote, RSVP, list | none | none | none | moderate, events, polls |

This matrix is inferred from the "(Admin only)", "(Guards)" and "(Residents)" hints in the endpoint summaries. The API spec has no per-operation role definitions, so treat the table as a draft to confirm.

## 5. API conventions

- Base path `/v1`. JSON is `snake_case` (set globally in Jackson). IDs are UUIDs.
- Lists return `{ "data": [...], "meta": { current_page, per_page, total_pages, total_count } }`; `page` starts at 1, `limit` max 100.
- Timestamps are ISO-8601 UTC. Plain dates and times (`visit_date`, `start_time`, `booking_date`) are in the tenant's timezone (`tenants.timezone`, default `Asia/Kuala_Lumpur`); convert at the service boundary, never in controllers.
- Errors: one `@RestControllerAdvice` producing the spec's `Error` (`code`, `message`, `details`) and `ValidationError` (`errors[] { field, message }`). The message text per field comes from the "Error Message" column of the data spec.
- Status codes used by the spec beyond the usual: 409 duplicates and booking conflicts, 410 expired OTP/reset token, 423 locked account, 429 throttling.
- Validation in two tiers: shape rules as Bean Validation on request records (custom `@MalaysianPhone`, `@MyKad`, `@MalaysianPlate`, `@StrongPassword`); cross-field and database rules (unit has capacity, quota not exceeded, "required if other") in the service.
- `Idempotency-Key` header accepted on `POST /payments/pay`, `/payments/manual`, `/security/sos` and booking creation, so mobile retries on a bad connection do not double-charge or double-book. This is an addition to the spec.
- Rate limits per the spec: 100 req/min standard, 10 req/min for import/export/bulk; tighter per-IP limits on `/auth/*`.
- Uploads: 23 operations take `multipart/form-data`. One shared validator checks size, extension and real content type (magic bytes) against the per-field limits in the data spec. Files are private; responses carry short-lived signed URLs.

## 6. Data model

### 6.1 Tables in the spec that are kept (with fixes)

`tenants, users, units, unit_residents, visitor_passes, blacklist, incidents, panic_alerts, vehicles, invoices, invoice_items, payments, payment_allocations, facilities, facility_bookings, announcements, maintenance_tickets, audit_logs, notification_logs, user_sessions`

| Issue in the spec DDL | Fix |
|---|---|
| `invoice_number`, `payment_number`, `booking_number`, `ticket_number`, `incident_number` are globally `UNIQUE` but numbered per tenant, so two tenants collide on `INV-202601-00001` | `UNIQUE (tenant_id, number)` |
| Invoice number trigger uses `MAX(...) + 1`; two concurrent inserts get the same number | `number_sequences (tenant_id, kind, period, last_value)` incremented with an upsert that locks the row |
| `UNIQUE (tenant_id, unit_number, block)` does not stop duplicates when `block` is null (landed property) | `UNIQUE NULLS NOT DISTINCT` |
| `UNIQUE (tenant_id, email)` blocks re-registering an email after soft delete | partial unique index `WHERE deleted_at IS NULL` |
| IC numbers are "encrypted" yet indexed and matched (`idx_blacklist_ic`, uniqueness) | AES-GCM encrypted column plus `ic_hash` (HMAC-SHA256 with a server key) used for lookup and uniqueness |
| `blacklist` references `incidents` before that table exists | order the migration correctly |
| `visitor_passes` has one `check_in_time`/`check_out_time`, but `multi_entry` passes are valid up to 7 days | add `visitor_entries` (one row per entry/exit); pass columns hold the latest |
| No guard against double-booking a facility | exclusion constraint on `(facility_id, time range)` for live statuses (needs `btree_gist`); range includes `buffer_minutes` |
| Audit trigger cannot record who made the change | write audit rows from the application (it knows user, IP, session); keep DB trigger only on `payments` and `invoices` as a tamper backstop |
| `audit_logs` "insert-only" is a comment | revoke `UPDATE`/`DELETE` from `scms_app` |
| Soft delete (`deleted_at`) exists on 3 tables only | keep it for users, units, and add to documents, posts, listings; everything else uses status |
| URL columns (`*_url VARCHAR(500)`, `VARCHAR[]`) | store object keys; URLs are signed at read time |
| No optimistic locking | `version` column on invoices, bookings, tickets, passes |
| `monthly_maintenance_fee` (DDL) vs `monthly_fee` (form), `incident_id` vs `incident_reference`, `owner_relationship` vs `relationship` | API names win in JSON; DDL names stay in the DB; mapped in DTOs |

### 6.2 Tables the API needs but the data spec does not define

The DDL covers 20 tables; the API cannot be implemented without roughly 30 more.

| Module | New tables |
|---|---|
| Auth | `otp_requests`, `password_reset_tokens`, `password_history`, `refresh_tokens` (or columns on `user_sessions`) |
| Users | `guard_profiles` (form 2.3) |
| Units | `move_applications` (move-in and move-out, with document keys and approval status) |
| Visitors | `visitor_entries`, `blacklist_overrides` (supervisor override of `block`) |
| Vehicles | `vehicle_stickers` (history; the spec keeps only the current sticker on `vehicles`) |
| Security | `patrol_sessions`, `patrol_checkpoints`, `patrol_checkpoint_logs`, `guard_shifts`, `guard_posts` |
| Facilities | `facility_closures` (ad-hoc closures beyond `maintenance_days`) |
| Billing | `billing_configs` (form 8.1), `fee_structures` (form 8.2), `invoice_adjustments` (form 8.5), `number_sequences`, `idempotency_keys` |
| Maintenance | `ticket_comments`, `ticket_status_history`, `defect_reports` |
| Announcements | `announcement_acknowledgements`, `announcement_reads` |
| Community | `forum_posts`, `forum_comments`, `forum_votes`, `forum_reports`, `marketplace_listings`, `events`, `event_rsvps`, `polls`, `poll_options`, `poll_votes` |
| Documents | `documents`, `document_acknowledgements` |
| Shared | `outbox_events`, `shedlock` |

All follow the spec's conventions: UUID `id`, `tenant_id`, `created_at`/`updated_at`, snake_case plural names, a `tenant_id`-leading index on every filter column.

## 7. Module notes: the parts with real logic

Most operations are tenant-scoped CRUD. These are the places that need care.

**Visitors.** Status: `pending → active → checked_in → checked_out`, with `expired` and `cancelled` as exits. The QR payload is only a random token (no personal data in the code). Every create, scan, walk-in and check-in runs the blacklist check by `ic_hash` and plate: `watch` allows and alerts guards, `block` returns 403 unless a supervisor override is recorded, `ban` always returns 403. Walk-ins stay `pending` until the resident approves through push; they time out if unanswered. A job expires passes past `valid_until`.

**Facility bookings.** Creation is one transaction: lock the facility row, check operating hours, maintenance days, advance window, `max_consecutive_slots`, role eligibility, weekly quota per unit and (if `auto_restrict_access`) arrears, then insert. The exclusion constraint is the final arbiter; a violation maps to 409. Cancellation computes the fee from `cancellation_hours` and `cancellation_fee_percent`. A job marks `no_show` and completes past bookings.

**Billing.** All money is `BigDecimal` / `NUMERIC(12,2)`.

- Invoice generation is idempotent: `UNIQUE (tenant_id, unit_id, billing_period_start)` so re-running a month creates nothing new. Lines come from `fee_structures` (fixed, per sqft, per share unit) with unit overrides.
- Online payment: `POST /payments/pay` creates a `pending` payment and returns the gateway `redirect_url`. Card data never reaches this backend. The webhook verifies the gateway signature, is idempotent on `gateway_reference`, and in one transaction locks the invoices, writes `payment_allocations` (oldest invoice first), updates `amount_paid` / `balance_due` / `status`, then emits the receipt event.
- Never trust the redirect back to the app as proof of payment; only the webhook or a server-side status query settles it.
- Adjustments above RM100 need `approved_by`, who must be a different user from `adjusted_by`.
- Jobs: generate on `billing_day`, reminders per `reminder_days_before/after`, mark overdue, apply late fees capped at `max_late_fee`.

**Maintenance.** Status moves only along allowed transitions (`open → assigned → in_progress ↔ pending_parts / pending_resident → resolved → closed`, `cancelled` from any open state), recorded in `ticket_status_history`. `sla_due_at` is set from priority at creation; a job flags `sla_breached`. `internal_notes` never appear in resident responses: separate response records per audience, not a null-out.

**SOS.** The request does the minimum synchronously (insert, return 201) and fans out to on-duty guards via the outbox with highest priority. If nobody acknowledges within a set window, escalate to supervisors and management. Rate-limit per user, but never reject a first alert.

**Patrols and shifts.** Checkpoint logs validate GPS within 50 m of the checkpoint; clock-in/out validates inside the property boundary (needs a boundary polygon or centre+radius in `tenants.settings`).

**Polls.** `voting_method` decides the uniqueness key (`one_per_user` vs `one_per_unit`) and the weight (`units.share_units` for `weighted_by_shares`). Anonymous polls store that a unit voted separately from what it voted. Results visibility follows `show_results`. AGM resolutions check `quorum_percentage`.

**Announcements and documents.** Targeting (`all`, `owners_only`, `tenants_only`, `specific_blocks`, `specific_units`) and document `access_level` are applied in the query, not filtered after loading. A job publishes scheduled announcements and archives expired ones.

**Notifications.** A service never calls a push/SMS provider inside its transaction. It writes an outbox row in the same transaction; a dispatcher delivers it and records the result in `notification_logs`, honouring each user's `notification_preferences`. Providers sit behind interfaces so they can be stubbed locally.

## 8. Cross-cutting

- **PII and PDPA.** IC numbers, passport numbers and `mfa_secret` are encrypted at the column level with a key from the environment or a KMS, never from the repo. Responses mask IC numbers except where a guard or admin needs the full value. ID photos and visitor photos get a retention period and a purge job.
- **Audit.** Application-level audit entries for auth events, payments, adjustments, blacklist changes, approvals, role changes and user deactivation, with user, IP, session and before/after values.
- **Configuration.** Profiles `local`, `staging`, `prod`. Secrets from environment variables. `docker-compose.yml` for local Postgres and MinIO.
- **Observability.** Actuator health and metrics; structured JSON logs with request id, tenant id and user id in the MDC.
- **Testing.** Unit tests on state machines and money maths; Testcontainers integration tests per module; one dedicated suite proving tenant A cannot read or write tenant B through every repository; contract tests checking responses against the OpenAPI file so the Flutter client and backend cannot drift.

### Build changes needed

`build.gradle` currently has JPA, Security, OAuth2 client and Lombok. Needed:

- add: web MVC, validation, PostgreSQL driver, Flyway (+ PostgreSQL module), OAuth2 resource server (JWT validation and encoding), actuator, Testcontainers
- remove: `spring-boot-starter-security-oauth2-client` (that is for "log in with Google"-style flows, which the spec does not have)

Spring Boot 4 renamed several starters; confirm the exact artifact names against the Boot 4.0 documentation when adding them.

## 9. Open questions

Each has a default I would proceed with.

1. **Tenant at login.** Email is unique per tenant, so login needs to know the tenant, and the spec does not say how. Default: the app sends `X-Tenant-ID` after the user picks or scans their property; add a public `GET /tenants/lookup?code=` endpoint.
2. **Error format.** The spec description says RFC 7807, but its `Error` schema (`code`, `message`, `details`) is not 7807. Default: follow the schema, since clients are generated from it.
3. **Committee members.** "Admin/Committee" endpoints and `committee_only` access exist, but there is no committee role. Default: an `is_committee_member` flag on the user, since committee members are also residents.
4. **`resident` vs `tenant` role.** This duplicates `unit_residents.resident_type`, and one person can own one unit and rent another. Default: `unit_residents` is the source of truth for owner/tenant; the role only separates residents from staff.
5. **Payment gateway.** FPX, cards, GrabPay, TnG and Boost imply a Malaysian aggregator (for example Billplz, iPay88, Razer Merchant Services, Stripe Malaysia). The choice fixes the webhook format and refund flow. Default: build against a `PaymentGateway` interface with a fake implementation first.
6. **Providers** for object storage, push (FCM is the natural fit for Flutter), email, SMS and WhatsApp. Default: interfaces plus local stubs; pick vendors before staging.
7. **Controllers from the spec or by hand.** With 151 operations, generating API interfaces and DTOs from the YAML (openapi-generator, interface-only) guarantees conformance, but its Spring Boot 4 support needs checking first. Default: hand-written records, checked by contract tests.
8. **Dev port.** The spec lists `localhost:3000`; Spring defaults to 8080. Default: set `server.port=3000` locally to match.

## 10. Other spec inconsistencies to correct

- The data spec's payment form collects `card_number`, `card_expiry` and `card_cvv`; the API's `MakePaymentRequest` correctly does not. Card fields must go straight to the gateway's hosted page, never to this API.
- Facility booking `payment_method` (`fpx, card, ewallet, wallet_balance`) does not match the `PaymentMethod` enum; `wallet_balance` implies a wallet feature that exists nowhere else.
- `UserRole` in the API has `super_admin` and `vendor`; the create-user form offers neither. `users.tenant_id` is `NOT NULL`, which conflicts with a cross-tenant super admin.
- `X-Tenant-ID` is required in prose but not declared as a parameter on any operation.
- `unit_residents.resident_type` allows `helper`; the registration and move-in forms do not.
- Most operations declare only a 200/201 response. Standard 400/401/403/404 should be added to the spec for all of them.
- The ER diagram covers about half of the tables it should.

## 11. Build order

Each phase ends with something usable and tested.

| Phase | Scope | Why here |
|---|---|---|
| 0. Foundation | Dependencies, Flyway baseline, tenant context + RLS, JWT security, error handling, pagination, file storage, audit, outbox, Testcontainers harness, docker-compose | Everything else assumes these; the tenant-isolation tests are written now |
| 1. Identity | Auth (11 ops), users, units, residents, move-in/out | Every other module depends on users and units |
| 2. Gate | Visitors, blacklist, vehicles | Core daily use for guards and residents |
| 3. Security ops | Incidents, SOS, patrols, shifts | Builds on guard accounts and push delivery |
| 4. Facilities | Facilities, availability, bookings | Self-contained; payment hook stubbed |
| 5. Billing | Fee config, invoices, gateway, manual payments, reports | Highest risk; done once the foundation is proven |
| 6. Service | Maintenance, defects, announcements, documents | Mostly CRUD on established patterns |
| 7. Community | Forum, marketplace, events, polls | Least critical; depends on nothing later |
