# Development status

Last updated: 2026-12-24

## Phase overview
| Phase | Status |
| --- | --- |
| 1 — Design (PRD, architecture, schema, journeys, threat model, plan) | **Done** (awaiting founder review) |
| 2 — Identity & care core | **Done** (API + web, unit/integration + browser end-to-end tests) |
| 3 — Calling & medication | **In progress**: 3a (check-ins, retries, simulator) and 3b (medicines) done. Remaining: real telephony/STT/TTS/LLM adapters (need credentials; free trial paths first). |
| 4 — Escalation, notifications, family dashboard, incidents | **In progress**: 4a done (incidents, escalation ladder, in-app + optional email alerts, family dashboard, care-team console). Next: SMS/WhatsApp/push channels, automated family call, configurable rules per senior. |
| 5 — Responders & marketplace | **In progress**: 5a done (verified responders, nearest-first welfare-visit dispatch, visit outcomes). Next: documents/background check upload, paid service requests (marketplace), ratings. |
| 6 — Admin dashboard, subscriptions, payments | Not started |
| 7 — Hardening & launch readiness | Not started |

## Completed modules
- **Identity**: register (family), login, refresh-token rotation with reuse detection, logout, `/me`, bcrypt, lockout, rate limiting, immediate suspension.
- **Home, menu and mood check-in** (CareCircle 2.0, PR 2): family accounts start at `/home` with a bottom menu on phones (Home, Health, BreakFree, Profile) and the same links in the header on larger screens. Connect is added when its first feature works. Private mood check-in for adults who agree first; `/support` lists crisis lines without sign-in; `/profile` erases mood data.
- **BreakFree** (CareCircle 2.0, PR 3): `/breakfree` has small daily tasks, a 15/25/45-minute focus timer with a break, habits ticked for the last 7 days, a self-reported social media and reels goal, and a summary of the last four weeks. Home shows today's tasks and habits. Private, for adults who agree first, erased from `/profile`. No streaks.
- **Roles & permissions**: FAMILY / SENIOR / RESPONDER / OPS_AGENT / ADMIN; staff permissions `HEALTH_DATA`, `RESPONDER_VERIFY`; relationship-scoped family permissions.
- **Senior profiles**: create (PENDING_CONSENT), list, view, update with optimistic locking, minimal health profile.
- **Family management**: members, permission edits, removal rules, invitations (hashed, expiring, single-use, identity-matched).
- **Emergency / trusted local contacts** with recorded agreement.
- **Consent**: append-only per-purpose records, staff-recorded with evidence, guardian support, drives ACTIVE/PAUSED.
- **Audit**: append-only log for every write and sensitive read; admin viewer.
- **Admin**: create staff, suspend/reactivate users, set staff permissions, bootstrap first admin.

- **Web app** (Next.js 16): register/sign in, family home, add a parent, parent page (status explained honestly, consent state, family circle with invitations, neighbours & emergency contacts, health notes when permitted), accept invitation, care-operations list and consent recording. Tokens are kept server-side in httpOnly cookies (BFF).

- **Phase 3a: check-ins in free test mode**
  - Durable Postgres job queue (SKIP LOCKED claims, leases, backoff, dead state); the scheduler polls every second.
  - Default schedule (9:00, 14:00, 20:00 IST) created when calling consent is granted; family managers can edit it. Check-ins are planned 36 h ahead.
  - Retry ladder: 0/10/25/45 minutes. Handles no answer, busy, rejected, switched off, network failure, voicemail, invalid number (never retried), answered but silent, and a missing provider status (counted as failure, never success). Consent is re-checked right before each dial.
  - After the last failed attempt the check-in becomes "Could not reach" and goes to the care team's **Needs attention** list. (Family notifications arrive in Phase 4.)
  - Scripted Hindi / Hinglish / English check-in conversation (`scripted-v1`, free, no LLM): feeling, sleep / lunch / day, medicines, help needed. Medicine answers are recorded as taken / not taken / unsure / unable to confirm; never assumed.
  - Deterministic safety rules run on every utterance before anything else: fall, chest pain, breathing trouble, "bachao", bleeding and similar → **possible emergency** flagged immediately, mid-call. Concern words (dizzy, fever, lonely…) → follow-up. The AI never diagnoses or gives medicine advice.
  - Parent can ask to stop calls or to talk to a human; both are flagged for the team.
  - Transcripts are stored only with recording consent; summaries are shown to family members with health access only.
  - **Phone simulator** (`/ops/simulator`, staff only, clearly labelled SIMULATION): you play the parent — answer, ignore, busy, switched off, etc.; talk by typing or by voice (browser speech recognition and speech output, free); skip retry waits; simulate a telephony outage. The simulator refuses to start when the `prod` profile is active.
  - Web: check-in history and schedule on the family and ops senior pages; Needs attention list on the ops home.

- **Phase 3b: medicines**
  - Add / edit / stop medicines (primary family member, or a member allowed to manage medicines, with health access; staff need `HEALTH_DATA`). Dose and instructions are stored exactly as entered from the prescription; the system never computes, changes or suggests doses.
  - Each medicine is tied to morning / afternoon / evening check-ins, with start and optional end date. An optional "spoken name" (e.g. "BP ki goli") is what the AI says on the call.
  - On each check-in the AI asks about every medicine due in that slot, one by one, and records a per-dose answer: taken (confirmed), not taken, not sure, skipped on doctor's instruction (as reported, flagged to verify), couldn't confirm.
  - Never assumed: a medicine not asked about (call ended early) or an unclear answer is "couldn't confirm"; an unreachable check-in marks that slot's medicines "couldn't confirm".
  - Missed / unconfirmed medicines make the check-in "Completed, needs follow-up" with the medicine named.
  - Family can record a dose they verified themselves; the AI never overwrites it.
  - Web: Medicines section on the family and ops parent pages with the last 7 days of answers.

- **Phase 4a: incidents, family alerts, dashboard**
  - Incidents with a reference (INC-000123), category, priority, trigger source, assignee, family response, full timeline and resolution. At most one unresolved incident per senior per category (database-enforced): repeats and concurrent workers join it.
  - Possible emergency on a call → critical incident, straight to the care team, family alerted with "call 112 if it's a medical emergency".
  - Words about suicide or self-harm on a call → the call answers with Tele-MANAS 14416 and 112, drops the usual questions, and opens a critical "unusual distress" incident for the family and care team. No helper is asked automatically; the family or care team can request a visit. The phrase list can't catch every sentence and still needs clinical and native-speaker review.
  - All retries failed → welfare incident, family alerted first; if nobody responds in 20 minutes (configurable) the care team takes over. A second failure while open escalates at once.
  - Help or a human requested on a call → incident.
  - Family responses: "I spoke to them, they're okay" (closes non-critical alerts; critical ones stay with the care team), "call again" (starts a follow-up call and postpones escalation), "send someone" and "it's an emergency" (both go to the care team at once). Family can also ask for a check without an alert.
  - Care-team console: open incidents by priority, "I'll handle this", notes, close only with an outcome and a note.
  - Notifications: in-app inbox; optional email over any SMTP account (a free Gmail app password works) or Brevo's HTTPS API (free 300/day; preferred when set, and required on Render's free plan, which blocks SMTP ports), sent by a retried job; marked "not set up" when no account is configured and "sent" only when the provider accepted it. Alert text has no health details. Delivery status per person is shown on the incident.
  - Family dashboard: per parent, a status built only from evidence: confirmed okay by a person / check-in completed / not yet contacted today / unable to verify / help requested / possible emergency / check-ins not running. Plus today's counts and timeline.

- **Free online test site** (config only, not yet deployed by the owner): `render.yaml` (API on Render free), Vercel for the web app, Supabase free Postgres, UptimeRobot keep-awake ping; public-deployment guard refuses example secrets; per-visitor rate limiting via shared proxy key; "test version" banner. Steps in [DEPLOYMENT.md](DEPLOYMENT.md#free-online-test-site-render--supabase--vercel).

- **Nearest-responder dispatch (Phase 5a)**: when the family asks for a check, or the family doesn't respond to an unreachable alert, the system finds the nearest verified, on-duty responders with a fresh location (geohash cells + exact haversine distance + k-nearest heap), offers the visit in rounds (1 person, 2 for critical) with a timeout, and the first to accept gets it (database-enforced). The address is shown only after accepting. Outcomes: safe → alert closes; needs help → high; nobody at the door or emergency services called → critical for the care team; wrong address → care team fixes it and searches again. Nobody nearby or all rounds used → care team. Responders are always shown as welfare visitors, never medical help, with "call 112 first".
- **Emergency booking (Phase 5b)**: one-tap help, booked like a ride, alongside the check-in calls. For yourself (phone's position), for a parent (saved home), or from a parent's own no-login button page. Nearest 3 people and nearest hospital are asked together, more every 30 s, first to accept comes; live distance and map, safety code, trip to hospital, cancel, find someone else. Nobody in 10 minutes is said plainly with 112 / 108. For a parent, the family and care team are alerted at once.
- **Forgot password**: link on the sign-in page; reset link by email (single use, 30 minutes, only its hash stored, same answer whether or not the account exists, signs out everywhere). Needs an email provider: on a site without one, the page says so instead of pretending to send.
- **Faster start-up**: backend image unpacks the jar, ships a class-data-sharing archive and uses the quick compiler: 13.5 s → 4.3 s on one CPU core in a local test.

## Deferred from Phase 2 (blocked or later)
- Phone OTP login (blocked on DLT-registered SMS provider).
- Email delivery of invitations (blocked on email provider; inviter shares link for now).
- Senior app login (`users.role = SENIOR` linked to `elderly_profiles.user_id`) — needed for Module G.

## Known issues / limitations
- Password reset is by email only (no SMS OTP until DLT registration). Accounts registered by phone only can't reset themselves yet. Reset emails are sent once; if the provider fails, the person asks again (the token is deliberately never stored for retries).
- Rate limiter is in-memory: correct for one API instance only. Move to Redis before scaling out.
- No MFA for staff yet (required before production).
- Health profile and access notes are not column-encrypted yet (storage-level encryption only).
- Mood notes are not column-encrypted (same as health notes); no page or API shows them to others, but someone with direct database access could read them.
- Mood notes are checked against the same fixed phrases as calls, only to show help to the writer. Nobody is alerted, and wording outside the list is missed, so the help link is always visible. A clinician should review the phrases and crisis texts before launch.
- The 18+ check for mood is the person's own statement; age is not verified. Alerting a trusted contact is not built.
- BreakFree screen time is typed in by the person; nothing measures other apps. The focus timer runs in the open page: a closed or locked phone gets no reminder, and a session noticed more than 30 minutes after its end is not counted. Days are India calendar days.
- Primary-role transfer has no endpoint of its own; it happens only when the owner deletes the primary member's account.
- Docker images are built and the full stack is started by the `docker-compose` CI job (no Docker daemon in the dev environment).
- Next.js keeps recently visited pages mounted but hidden (React Activity); harmless for users, but tests must target visible elements.
- An answered call that never gets a "completed" status stays open (no maximum call duration yet). Add a max-duration timeout before real telephony.
- Transcript expiry date is stored but no purge job deletes expired transcripts yet.
- Scripted dialogue understands a fixed set of Hindi/Hinglish/English phrases; free-form answers it doesn't recognise are recorded as "unable to confirm" / unanswered, not guessed.
- Medicine dose dates use India time (Asia/Kolkata) for history and family entries.
- Email alerts are tested with a fake provider (sent / failed-then-retried / not configured); the Brevo sender is tested against a local fake of Brevo's API. On the live test site, Gmail SMTP timed out because Render's free plan blocks SMTP ports (2026-12-25); real delivery through Brevo is still to be confirmed once a key is added.
- Responder identity documents and background checks are recorded by the care team as a note; no document upload or vendor check yet. The responder can't verify the senior's identity at the door through the app yet (no OTP).
- Responder location is shared by tapping a button, not tracked live in the background (no fake live location). Arrival estimates are straight-line distance at 15 km/h and are labelled as estimates.
- Emergency requests ring only while the helper has the responder page open (plus an email if set up). Push notifications to a locked phone are the most important next step.
- Hospitals and helpers must sign up and be verified; no hospital or 108 system is connected automatically.
- Responders get in-app and optional email notifications only; no push/SMS yet, so a responder must have the page open to see an offer quickly.
- The nearest search runs a SQL query on geohash-prefix indexes; fine up to tens of thousands of responders per city. Move to PostGIS or Redis GEO beyond that.
- Staff list of seniors is capped at the 200 most recent (no search/pagination yet).

## Integration requirements (nothing configured yet)
See [docs/IMPLEMENTATION_PLAN.md §3](docs/IMPLEMENTATION_PLAN.md). Most urgent to start now because approvals take weeks: **Exotel business KYC + ExoPhone**, **DLT registration**, **Meta Business verification for WhatsApp**.

## Test results
185/185 backend tests and 15/15 browser end-to-end tests passing on 2026-12-29. The browser tests last ran with the online settings (proxy key + public-deployment guard) on 2026-12-25. Details in [TESTING.md](TESTING.md).

## Next implementation tasks
1. Medicine reminders as push/SMS between calls (needs a notification channel, Phase 4) and day-of-week schedules for medicines (daily only today).
2. Optional free real-world paths: Twilio trial calls to your own verified number, Telegram bot alerts, FCM push, free email tier, free-tier LLM for more natural conversation (behind the same safety rules).
3. Max call duration timeout and transcript purge job.
4. Founder review of PRD decisions A1–A11.
5. Phase 4b: SMS / WhatsApp / push channels and automated family call (need provider accounts; free: Telegram bot, FCM), per-senior escalation rules. Then Phase 5 responders.
