# API documentation

The web app does not call this API from the browser: it goes through its own `/bff/*` route handlers (see frontend/README.md).

Base path: `/api/v1`. JSON only. Unknown JSON fields are rejected (`400 MALFORMED_REQUEST`).
Auth: `Authorization: Bearer <accessToken>` except where marked public.
Every response carries `X-Request-Id`; send your own (8–64 chars, `[A-Za-z0-9-]`) to correlate.

## Errors
```json
{ "code": "VALIDATION_FAILED", "message": "Request validation failed",
  "fieldErrors": [{"field": "phone", "message": "must be in international format"}],
  "requestId": "…", "timestamp": "2026-12-20T18:00:00Z" }
```
Common codes: `VALIDATION_FAILED`, `MALFORMED_REQUEST`, `UNAUTHORIZED` (401), `FORBIDDEN` (403),
`NOT_FOUND` (404 — also returned when you have no access, so existence isn't revealed), `CONFLICT`,
`STALE_UPDATE` (409, reload and retry), `RATE_LIMITED` (429), `ACCOUNT_LOCKED` (423).

## Auth
| Method | Path | Auth | Notes |
| --- | --- | --- | --- |
| POST | `/auth/register` | public | `{fullName, email, phone?, password, preferredLanguage?}` → 201 tokens. Creates a FAMILY account only. Password ≥ 10 chars, not common. Rate limited 10/hour/IP. |
| POST | `/auth/login` | public | `{identifier (email or +E.164 phone), password}` → tokens. 5 failures → 15 min lock. |
| POST | `/auth/refresh` | public | `{refreshToken}` → new token pair. Old refresh token is revoked; replaying it revokes the whole session chain. |
| POST | `/auth/logout` | public | `{refreshToken}` → 204 |
| GET | `/me` | any | Current user |

Token response:
```json
{ "accessToken": "…", "accessTokenExpiresAt": "…", "refreshToken": "…", "refreshTokenExpiresAt": "…",
  "user": { "id": "…", "fullName": "…", "email": "…", "phone": null, "role": "FAMILY",
            "staffPermissions": [], "preferredLanguage": "en" } }
```

## Seniors
| Method | Path | Who | Notes |
| --- | --- | --- | --- |
| POST | `/seniors` | FAMILY | Creates profile in `PENDING_CONSENT`; caller becomes primary family member. Body: `fullName, preferredName, honorific?, dateOfBirth?, gender?, phone (+E.164), altPhone?, preferredLanguage (hi/en/hinglish), timezone? (IANA, default Asia/Kolkata), address{line1, line2?, locality?, city, state, postalCode (6 digits), latitude?, longitude?}, accessNotes?, yourRelationship`. 409 `SENIOR_PHONE_EXISTS` if the phone is already registered. |
| GET | `/seniors` | FAMILY: own; staff: recent 200 | Summaries |
| GET | `/seniors/{id}` | family member or staff | Detail incl. `version` and `myAccess`. `accessNotes` only for primary/managers/staff. Staff reads are audited. |
| PATCH | `/seniors/{id}` | primary or `canManageFamily` | Partial update; `version` required (optimistic locking). |
| GET | `/seniors/{id}/health-profile` | `canViewHealth`, or staff with `HEALTH_DATA` | Audited |
| PUT | `/seniors/{id}/health-profile` | `canViewHealth` + (primary or `canManageMedications`), or staff with `HEALTH_DATA` | `version` required after first save |

## Family
| Method | Path | Who | Notes |
| --- | --- | --- | --- |
| GET | `/seniors/{id}/family` | any member | |
| PATCH | `/seniors/{id}/family/{relationshipId}` | primary/manager | `{version, relationship?, canViewHealth, canManageMedications, canManageSchedule, canManageFamily, receivesAlerts, alertPriority?}`. Primary must keep family management and alerts. |
| DELETE | `/seniors/{id}/family/{relationshipId}` | primary/manager, or self | Primary cannot be removed. |
| POST | `/seniors/{id}/invitations` | primary/manager | `{email? , phone?, relationship, canViewHealth?, canManageMedications?, canManageSchedule?, canManageFamily?, receivesAlerts?}` → `{id, token, expiresAt, deliveryNote}`. The token is shown once; the inviter shares the link (no email/SMS provider yet). |
| GET | `/seniors/{id}/invitations` | primary/manager | With state PENDING/ACCEPTED/REVOKED/EXPIRED |
| DELETE | `/seniors/{id}/invitations/{invitationId}` | primary/manager | Revoke pending |
| POST | `/invitations/preview` | FAMILY | `{token}` → senior's preferred name, inviter, state |
| POST | `/invitations/accept` | FAMILY | `{token}`. Signed-in email/phone must match the invitation. |

## Emergency & trusted local contacts
| Method | Path | Who | Notes |
| --- | --- | --- | --- |
| GET | `/seniors/{id}/emergency-contacts` | any member | |
| POST | `/seniors/{id}/emergency-contacts` | primary/manager | `{name, phone, relationship, trustedLocalContact?, hasKeyAccess?, priority?, notes?, contactHasAgreed?}`. A trusted local contact requires `contactHasAgreed: true`. |
| DELETE | `/seniors/{id}/emergency-contacts/{contactId}` | primary/manager | Soft delete |

## Consent
| Method | Path | Who | Notes |
| --- | --- | --- | --- |
| GET | `/seniors/{id}/consents` | members, staff | Current state per purpose + full history |
| POST | `/seniors/{id}/consents` | OPS_AGENT/ADMIN only | `{purpose, status (GRANTED/WITHDRAWN/DENIED), grantedByType (SENIOR/LEGAL_GUARDIAN), method (VERBAL_CALL/WRITTEN), evidenceRef, scriptVersion?, guardianName? (required for guardian), notes?}`. `SCHEDULED_CALLS` GRANTED → senior ACTIVE; WITHDRAWN/DENIED → PAUSED. |

Purposes: `SCHEDULED_CALLS, CALL_RECORDING, HEALTH_DATA, FAMILY_SHARING, RESPONDER_VISITS, MARKETING`.

## Admin (`/admin/**` requires OPS_AGENT or ADMIN; most endpoints ADMIN only)
| Method | Path | Notes |
| --- | --- | --- |
| POST | `/admin/staff` | ADMIN. `{fullName, email, phone?, password, role (OPS_AGENT/ADMIN), permissions? [HEALTH_DATA, RESPONDER_VERIFY]}` |
| PATCH | `/admin/users/{id}/status` | ADMIN. `{status ACTIVE/SUSPENDED, reason}`. Suspension takes effect immediately and revokes sessions. |
| PUT | `/admin/users/{id}/permissions` | ADMIN. Staff only. |
| GET | `/admin/audit-logs?seniorId=&limit=` | ADMIN |

## Health
`GET /actuator/health` (public) — liveness/readiness groups at `/actuator/health/liveness` and `/readiness`.
