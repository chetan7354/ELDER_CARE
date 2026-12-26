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
| PATCH | `/admin/users/{id}/status` | ADMIN. `{status ACTIVE/SUSPENDED, reason}`. Suspension takes effect immediately and revokes sessions. 409 `ACCOUNT_IN_USE` while they have a live emergency or are helping someone. |
| PUT | `/admin/users/{id}/permissions` | ADMIN. Staff only. |
| GET | `/admin/overview` | ADMIN. Counts for the owner's panel: families, parents, helpers and hospitals (verified / waiting), on duty, blocked, live emergencies, open alerts |
| GET | `/admin/accounts?kind=FAMILY\|HELPER\|HOSPITAL\|TEAM&q=&show=ALL\|PENDING\|BLOCKED&page=` | ADMIN. 20 per page. Search covers name, email, phone, city, hospital and a family's parents |
| GET | `/admin/accounts/{id}/deletion` | ADMIN. What deleting would do: `blockers`, `parentsErased`, `handOvers` |
| POST | `/admin/accounts/{id}/deletion` | ADMIN. `{reason, parentsErased: [ids shown to the owner]}`. 204; 409 `ACCOUNT_IN_USE` (live emergency, visit or open alert) or `DELETION_CHANGED` (family changed since the preview). Can't be undone; not for your own account |
| GET | `/admin/audit-logs?seniorId=&limit=` | ADMIN |

## Medicines (health data: VIEW_HEALTH to read, EDIT_HEALTH to change; staff need HEALTH_DATA)
| Method | Path | Notes |
| --- | --- | --- |
| GET | `/seniors/{id}/medications` | Active and stopped medicines |
| POST | `/seniors/{id}/medications` | `{name, spokenName?, dosageText?, instructions?, prescriberName?, prescriberPhone?, slots [MORNING/AFTERNOON/EVENING], startDate, endDate?}` → 201. Dose text is stored as entered. |
| PUT | `/seniors/{id}/medications/{medId}` | Same body plus `version` (optimistic lock → 409 `STALE_UPDATE`) |
| POST | `/seniors/{id}/medications/{medId}/stop` | `{reason}` |
| GET | `/seniors/{id}/medications/history?days=7` | Per-dose answers (max 90 days): `status` TAKEN_CONFIRMED / NOT_TAKEN / UNSURE / SKIPPED_PER_DOCTOR / UNABLE_TO_CONFIRM, `source` AI_CALL / FAMILY / STAFF / SYSTEM |
| POST | `/seniors/{id}/medications/{medId}/doses` | `{doseDate, slot, status, note?}`: record what a person verified; replaces the AI answer for that dose; future dates → 400 `FUTURE_DOSE` |

## Incidents and alerts
| Method | Path | Who | Notes |
| --- | --- | --- | --- |
| GET | `/family/dashboard` | FAMILY | Per parent: `safety {code, text, at}` (CONFIRMED_SAFE, CHECKIN_COMPLETED, NOT_YET_CONTACTED, UNABLE_TO_VERIFY, HUMAN_ASSISTANCE_REQUESTED, EMERGENCY_IN_PROGRESS, NOT_ACTIVE), counts, `medicines` (null without health access), next check-in, today's timeline |
| GET | `/me/notifications?limit=30` | any | In-app inbox |
| POST | `/me/notifications/{id}/read` | recipient | 204 |
| GET | `/seniors/{id}/incidents?days=30` | members, staff | Open + recently closed |
| POST | `/seniors/{id}/incidents/visit-request` | FAMILY | `{note}` → HIGH incident, care team alerted |
| GET | `/incidents/{id}` | members, staff | Summary, `detail` (health access only, else `detailHidden`), timeline, per-person delivery status |
| POST | `/incidents/{id}/family-response` | FAMILY | `{action: CONTACTED_SAFE / REQUEST_CALL_AGAIN / REQUEST_VISIT / ESCALATE_EMERGENCY, note?}`. CONTACTED_SAFE closes non-critical incidents only. |
| GET | `/ops/incidents` | staff | Unresolved, most urgent first |
| POST | `/incidents/{id}/assign` | staff | Assign to me (also escalates if still with the family) |
| POST | `/incidents/{id}/notes` | staff | `{note}` |
| POST | `/incidents/{id}/resolve` | staff | `{outcome: SAFE_CONFIRMED_BY_STAFF / HELP_ARRANGED / EMERGENCY_SERVICES_INVOLVED / FALSE_ALARM / OTHER, note}` (note required) |

## Check-ins and schedules
| Method | Path | Who | Notes |
| --- | --- | --- | --- |
| GET | `/seniors/{id}/call-schedules` | members, staff | Morning/afternoon/evening slots (IST) |
| PUT | `/seniors/{id}/call-schedules` | primary/manager, staff | Array of `{slot, localTime "HH:mm", daysOfWeek [1-7], enabled}`. Re-plans future check-ins. |
| GET | `/seniors/{id}/checkins?days=3` | members, staff | Check-ins with state, attempts and outcomes. `summary`, `wellbeing`, `medicines`, `concerns` only for members with health access or staff with `HEALTH_DATA`; otherwise `summaryHidden: true`. |
| GET | `/ops/attention` | OPS_AGENT/ADMIN | Unresolved check-ins needing a human (unreachable, possible emergency, completed with concern) |
| POST | `/ops/attention/{checkinId}/resolve` | OPS_AGENT/ADMIN | `{note}`; audited |

States: `SCHEDULED, CALLING, IN_CONVERSATION, RETRY_WAIT, COMPLETED, COMPLETED_WITH_CONCERN, EMERGENCY_FLAGGED, UNREACHABLE, SKIPPED_NO_CONSENT, SKIPPED_PAUSED`. None of them means "safe".

## Phone simulator (test mode only — `APP_PROVIDERS_TELEPHONY=simulator`; staff only; 404 when another provider is configured)
| Method | Path | Notes |
| --- | --- | --- |
| GET | `/simulator/status` | `{mode: "SIMULATOR", telephonyOutage, note}` |
| GET | `/simulator/calls` | Calls currently ringing or connected |
| POST | `/simulator/calls/{callId}/events` | `{event, eventId?}` — `ANSWERED, NO_ANSWER, BUSY, REJECTED, SWITCHED_OFF, NETWORK_FAILURE, INVALID_NUMBER, VOICEMAIL, COMPLETED`. Goes through the same idempotent path as a real provider webhook; a repeated `eventId` is ignored. |
| POST | `/simulator/calls/{callId}/conversation` | Starts the AI conversation on an answered call; returns `{aiText, ended, emergency, matchedPhrases}` |
| POST | `/simulator/calls/{callId}/say` | `{text}` — what the parent says; returns the AI's next turn |
| POST | `/simulator/checkins` | `{seniorId, slot}` — start a check-in now |
| POST | `/simulator/checkins/{checkinId}/fast-forward` | Run this check-in's waiting retry/timeout jobs now |
| PUT | `/simulator/outage` | `{down: true/false}` — simulate the telephony provider being down |

## Forgot password
| Method | Path | Who | Notes |
| --- | --- | --- | --- |
| POST | `/auth/password-reset/request` | public (rate-limited: 10/IP/h, 3/email/h) | `{email}` → always 202 with the same message, whether or not the account exists. Sends a link `…/reset-password#token=…` valid 30 min, if email is configured. |
| POST | `/auth/password-reset/confirm` | public (rate-limited) | `{token, newPassword}` → 204. Single use; a newer request retires older links; ends every session; clears lockout. 400 `RESET_LINK_INVALID` / `WEAK_PASSWORD`. |
| GET | `/auth/password-reset/availability` | public | `{emailAvailable}`: lets the page say honestly when no email can be sent. |

## Responders and welfare-visit dispatch (Phase 5a)
| Method | Path | Who | Notes |
| --- | --- | --- | --- |
| POST | `/auth/register-responder` | public (rate-limited) | `{fullName, email, password, phone, city}` → 201, account starts `PENDING` and cannot go on duty |
| GET | `/responder/me` | RESPONDER | Profile, verification, duty, location age |
| PUT | `/responder/me/availability` | RESPONDER | `{available}`; 409 `NOT_VERIFIED` until verified |
| PUT | `/responder/me/location` | RESPONDER | `{latitude, longitude, accuracyM}` from the phone; time stamped by the server |
| PUT | `/responder/me/radius` | RESPONDER | `{radiusKm}` 0.5–25 |
| GET | `/responder/visits` | RESPONDER | Open offers (area and distance only), the live visit (address, contact and access notes only while accepted/arrived), past requests |
| POST | `/responder/visits/{offerId}/accept` | RESPONDER | First accept wins; others get 409 `ALREADY_TAKEN` / `ALREADY_ON_A_VISIT` |
| POST | `/responder/visits/{offerId}/decline` | RESPONDER | `{reason?}`; the next nearest is asked at once |
| POST | `/responder/visits/{offerId}/withdraw` | RESPONDER | `{reason}`; dispatch searches again |
| POST | `/responder/visits/{offerId}/arrive` | RESPONDER | Marks arrival |
| POST | `/responder/visits/{offerId}/complete` | RESPONDER | `{outcome, note}`; note required unless `SAFE_AND_WELL` |
| GET | `/admin/responders` | staff | All responders with verification and duty |
| POST | `/admin/responders/{id}/verification` | `RESPONDER_VERIFY` | `{status, note}`; note required; audited |
| POST | `/incidents/{id}/dispatch/retry` | staff | Search again (after nobody nearby or a wrong address) |

`GET /incidents/{id}` now includes `dispatchStatus` and `dispatch` (each offer: round, responder short name such as "Ravi K.", distance, status, times). Family members never see a responder's phone; staff do.

## Health
`GET /actuator/health` (public) — liveness/readiness groups at `/actuator/health/liveness` and `/readiness`.

## Emergency booking (Phase 5b)
One tap asks nearby verified people and hospitals at the same time; the first to accept comes.

| Method | Path | Who | Notes |
| --- | --- | --- | --- |
| POST | `/sos` | FAMILY, RESPONDER | `{seniorId?, need: ANYONE / HOSPITAL_RIDE / AMBULANCE, latitude?, longitude?, accuracyM?, contactPhone?}` → 201. No `seniorId` = for me, at this phone's position. With `seniorId` (family) = the saved home. Pressing again returns the running request |
| GET | `/sos/active`, `/sos/{id}` | the person, their family, staff | Live status, how many were asked, and (while helping) the helper's name, phone, distance, position on the way, and the safety code |
| PUT | `/sos/{id}/location` | the person | Adds or corrects the position |
| POST | `/sos/{id}/cancel`, `/sos/{id}/find-another` | the person, their family, staff | Cancel; or release a helper who isn't coming and ask others again |
| GET / POST / DELETE | `/seniors/{id}/sos-button` | family (POST/DELETE: profile editors) | The parent's no-login button: status / new link token (returned once, old one stops) / switch off |
| POST | `/sos-button/view`, `/start`, `/cancel`, `/find-another` | public, token in body | The parent's phone. 404 `BUTTON_OFF` when replaced or switched off |
| GET | `/responder/sos` | RESPONDER | Requests (distance and need only) and the live job (name, place, phone only while helping) |
| POST | `/responder/sos/{offerId}/accept`, `/decline`, `/withdraw`, `/arrive`, `/to-hospital`, `/complete` | RESPONDER | 409 `ALREADY_TAKEN`, `NO_LONGER_NEEDED`, `ALREADY_ON_A_VISIT`. `to-hospital {hospitalName?}`; `complete {outcome, note?}` |
| PUT | `/responder/me/vehicle` | RESPONDER | `{hasVehicle}` |
| GET | `/ops/sos` | staff | Open requests first, then the last 24 hours |
| POST | `/ops/sos/{id}/close` | staff | `{note}`; releases the helper |

`/auth/register-responder` also takes `kind (PERSON / HOSPITAL)`, `organisationName` (required for a hospital) and `hasVehicle`.
