# Development status

Last updated: 2026-12-20

## Phase overview
| Phase | Status |
| --- | --- |
| 1 — Design (PRD, architecture, schema, journeys, threat model, plan) | **Done** (awaiting founder review) |
| 2 — Identity & care core | **Done** (API + web, unit/integration + browser end-to-end tests) |
| 3 — Calling & medication | Not started |
| 4 — Escalation, notifications, family dashboard, incidents | Not started |
| 5 — Responders & marketplace | Not started |
| 6 — Admin dashboard, subscriptions, payments | Not started |
| 7 — Hardening & launch readiness | Not started |

## Completed modules
- **Identity**: register (family), login, refresh-token rotation with reuse detection, logout, `/me`, bcrypt, lockout, rate limiting, immediate suspension.
- **Roles & permissions**: FAMILY / SENIOR / RESPONDER / OPS_AGENT / ADMIN; staff permissions `HEALTH_DATA`, `RESPONDER_VERIFY`; relationship-scoped family permissions.
- **Senior profiles**: create (PENDING_CONSENT), list, view, update with optimistic locking, minimal health profile.
- **Family management**: members, permission edits, removal rules, invitations (hashed, expiring, single-use, identity-matched).
- **Emergency / trusted local contacts** with recorded agreement.
- **Consent**: append-only per-purpose records, staff-recorded with evidence, guardian support, drives ACTIVE/PAUSED.
- **Audit**: append-only log for every write and sensitive read; admin viewer.
- **Admin**: create staff, suspend/reactivate users, set staff permissions, bootstrap first admin.

- **Web app** (Next.js 16): register/sign in, family home, add a parent, parent page (status explained honestly, consent state, family circle with invitations, neighbours & emergency contacts, health notes when permitted), accept invitation, care-operations list and consent recording. Tokens are kept server-side in httpOnly cookies (BFF).

## Deferred from Phase 2 (blocked or later)
- Phone OTP login (blocked on DLT-registered SMS provider).
- Email delivery of invitations (blocked on email provider; inviter shares link for now).
- Senior app login (`users.role = SENIOR` linked to `elderly_profiles.user_id`) — needed for Module G.

## Known issues / limitations
- Rate limiter is in-memory: correct for one API instance only. Move to Redis before scaling out.
- No MFA for staff yet (required before production).
- Health profile and access notes are not column-encrypted yet (storage-level encryption only).
- Primary-role transfer has no endpoint (support-only for now).
- Docker image build not verified in this environment; CI does not build it yet.
- Next.js keeps recently visited pages mounted but hidden (React Activity); harmless for users, but tests must target visible elements.
- Staff list of seniors is capped at the 200 most recent (no search/pagination yet).

## Integration requirements (nothing configured yet)
See [docs/IMPLEMENTATION_PLAN.md §3](docs/IMPLEMENTATION_PLAN.md). Most urgent to start now because approvals take weeks: **Exotel business KYC + ExoPhone**, **DLT registration**, **Meta Business verification for WhatsApp**.

## Test results
28/28 backend integration tests and 2/2 browser end-to-end tests passing on 2026-12-20. Details in [TESTING.md](TESTING.md).

## Next implementation tasks
1. **Free test mode** (user has no vendor budget yet): phone simulator where you play the parent, labelled mock telephony/notifications/AI, browser speech for voice. Then optional free tiers (Twilio trial to verified numbers, Telegram bot alerts, FCM, free email tier, free LLM tier).
2. Founder review of PRD decisions A1–A11 (especially narrowed promise, escalation timings, Basic plan scope).
3. Phase 3 kickoff: durable job runner + check-in materialisation + `TelephonyProvider` interface with a labelled mock, then Exotel sandbox.
