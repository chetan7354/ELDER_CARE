# Architecture

Status: Phase 1 design. Sections marked **(built)** exist in code; everything else is design.

## 1. Shape of the system

A **modular monolith** in Spring Boot plus a separate **voice gateway**, one Next.js web app,
and PostgreSQL as the system of record.

```
                    ┌──────────────────────────────────────────────┐
  Family / Admin /  │  web (Next.js, TypeScript, Tailwind)         │
  Responder / Senior│  role-based areas: /family /ops /responder   │
  browsers ────────►│  /senior                                      │
                    └───────────────┬──────────────────────────────┘
                                    │ HTTPS (REST + SSE)
                    ┌───────────────▼──────────────────────────────┐
                    │  api (Spring Boot 4, Java 21)                │
 Exotel webhooks ──►│  modules: identity · care · consent ·        │
 Payment webhooks ─►│  scheduling · calls · medication ·           │
                    │  escalation · incidents · notifications ·    │
                    │  responders · billing · audit                │
                    │  durable job runner (Postgres SKIP LOCKED)   │
                    └──────┬───────────────────────┬───────────────┘
                           │                       │ outbox → providers
                    ┌──────▼──────┐         ┌──────▼─────────────────────┐
                    │ PostgreSQL  │         │ FCM · SMS (DLT) · WhatsApp │
                    │ (source of  │         │ BSP · Email · Exotel calls │
                    │  truth)     │         └────────────────────────────┘
                    └──────▲──────┘
                           │ internal API (mTLS / signed)
                    ┌──────┴───────────────────────────────────────┐
  Exotel AgentStream│  voice-gateway (WebSocket audio bridge)      │
  (bidirectional ──►│  STT ⇄ dialogue orchestrator ⇄ LLM ⇄ TTS    │
   audio WS)        │  in-call safety rules · transcript buffer   │
                    └──────────────────────────────────────────────┘
```

Why a monolith: one small team, strong transactional needs across scheduling → calls →
escalation → incidents, and the most important property (never losing an escalation) is far
easier to guarantee inside one database transaction than across services. Modules have strict
package boundaries so they can be split later.

Why the voice gateway is separate: it holds long-lived WebSocket audio connections, has
different scaling (concurrent calls) and failure modes, and must not take the escalation engine
down with it. If it dies, calls fall back to IVR and the API still escalates.

## 2. Technology choices

| Concern | Choice | Notes |
| --- | --- | --- |
| API | Spring Boot 4.2, Java 21, Maven | **(built)** Spring MVC, Spring Security, Spring Data JPA, Flyway, Bean Validation |
| DB | PostgreSQL 16 | **(built)** Managed (e.g. AWS RDS Mumbai `ap-south-1`) with PITR backups |
| Jobs & timers | Postgres `jobs` table polled with `FOR UPDATE SKIP LOCKED` | Survives restarts, transactional with business writes, trivially inspectable. Evaluate `db-scheduler` library vs own ~300 lines in Phase 3. |
| Outbound side effects | Transactional outbox table → dispatcher | Notification/telephony requests are written in the same transaction as the state change, sent after commit, retried, dead-lettered. |
| Cache / rate limit | In-process (Bucket4j) now; Redis when >1 API instance | **Never** stores escalation state. |
| Real-time UI | Server-Sent Events | One-way updates are enough; simpler than WebSockets through proxies. |
| Web | Next.js (App Router), TypeScript, Tailwind | One app, role-gated areas. Responder area is a PWA for location. |
| Telephony | Exotel (primary) behind `TelephonyProvider` interface | Indian caller ID, AgentStream bidirectional streaming. Twilio rejected for India outbound (see PRD A1). |
| STT/TTS | Behind `SpeechToText` / `TextToSpeech` interfaces | Candidates to benchmark on real Hindi/Hinglish elderly speech: Sarvam AI, Google Cloud Speech (Chirp), Deepgram; TTS: Sarvam Bulbul, Google, ElevenLabs. Decision in Phase 3 based on measured WER and latency. |
| LLM | Behind `DialogueModel` interface; Claude as first implementation | Structured extraction uses JSON-schema constrained output. |
| Notifications | FCM, email (SES/Postmark), SMS (DLT-registered provider; Exotel also offers SMS), WhatsApp via a Meta BSP | Each behind `NotificationChannel`. |
| Maps | Google Maps Platform (geocoding, distance matrix) | Behind `GeoService`. Only real device locations are ever shown. |
| Payments | Razorpay or Cashfree | Phase 6. |
| Infra | Docker, GitHub Actions, AWS Mumbai (or equivalent India region), Terraform later | |
| Observability | Structured JSON logs, OpenTelemetry traces, Prometheus metrics, Grafana/alerting, Sentry | |
| Secrets | Environment variables injected from a secret manager (AWS Secrets Manager / SSM) | Nothing in git. |

## 3. Module boundaries

| Module | Owns tables | Depends on |
| --- | --- | --- |
| identity **(built)** | users, refresh_tokens | audit |
| care **(built)** | elderly_profiles, family_relationships, family_invitations, emergency_contacts, health_profiles | identity, consent, audit |
| consent **(built)** | consent_records | audit |
| audit **(built)** | audit_logs | — |
| scheduling | call_schedules, absence_windows, wellness_checkins | care, consent |
| calls | call_attempts, call_sessions, conversation_summaries, provider_webhook_events | scheduling, telephony |
| medication | medications, medication_schedules, medication_logs | care |
| escalation | escalation_policies, escalation_cases, escalation_steps | scheduling, calls, notifications, incidents |
| incidents | emergency_incidents, incident_events, risk_events | care, notifications |
| notifications | notifications, notification_deliveries, outbox | — |
| responders | responders, responder_documents, responder_availability, service_requests, responder_assignments, visit_records | care, incidents |
| billing | plans, plan_prices, subscriptions, invoices, payments, refunds | identity, care |
| jobs | jobs, dead_letter_jobs | — |

Rule: a module only touches its own tables; others go through its service interface.

## 4. Access control model **(built: roles, relationship checks, audit)**

Two layers, both enforced server-side:

1. **Platform role** on the user: `FAMILY`, `SENIOR`, `RESPONDER`, `OPS_AGENT`, `ADMIN`.
2. **Relationship scope** for family: a row in `family_relationships` linking a user to a senior
   with flags: `is_primary`, `can_view_health`, `can_manage_medications`, `can_manage_schedule`,
   `can_manage_family`, `receives_alerts`. Every family request for a senior's data checks this
   row. No row → 404 (do not reveal existence).

Ops/admin access to a senior's health data requires the `HEALTH_DATA` staff permission and is
written to `audit_logs` with a purpose. Responders only see an assignment-scoped view (address,
authorised contact, concern category and priority — not diagnoses or medication lists) and only
while the assignment is active.

## 5. Durable jobs, idempotency, and exactly-once *effects*

We accept at-least-once delivery everywhere and make every handler idempotent.

- `jobs(id, type, payload, run_at, status, attempts, max_attempts, locked_by, locked_until, idempotency_key UNIQUE, last_error)`.
- Workers: `SELECT … WHERE status='READY' AND run_at<=now() ORDER BY run_at FOR UPDATE SKIP LOCKED LIMIT n`, set `locked_until = now()+lease`. Crashed workers' leases expire and jobs are retried.
- Handlers re-load state and check it before acting (e.g. an "attempt 3" job does nothing if the check-in is already completed). This, not locking, is what makes duplicates harmless.
- Exhausted jobs move to `DEAD` and raise an ops alert. Escalation-type dead jobs page on-call.
- Webhooks: `provider_webhook_events(provider, provider_event_id UNIQUE, payload, received_at, processed_at)`. Signature verified first; duplicates acknowledged with 200 and ignored.
- Incidents: partial unique index `UNIQUE (elderly_profile_id, dedup_key) WHERE status IN ('OPEN','ACKNOWLEDGED','IN_PROGRESS')` so two workers cannot open the same incident.
- External calls carry idempotency keys where the provider supports them (payments always).

## 6. Escalation engine (design for Phase 3–4)

### Check-in state machine

```
SCHEDULED ─► CALLING ─► COMPLETED                (engaged conversation)
               │   └──► COMPLETED_WITH_CONCERN ─► (incident/escalation per rules)
               ├──► RETRY_WAIT ─► CALLING …       (no-answer/busy/off/network/voicemail/no-response)
               ├──► UNREACHABLE ─► FAMILY_NOTIFIED ─► VERIFIED_BY_FAMILY
               │                         │
               │                         ├─► TRUSTED_CONTACT_NOTIFIED ─► VERIFIED_BY_CONTACT
               │                         ├─► OPS_ASSIGNED ─► RESPONDER_REQUESTED ─► VERIFIED_BY_RESPONDER
               │                         └─► EMERGENCY (incident P1/P2)
               ├──► SKIPPED_CONSENT_WITHDRAWN / SKIPPED_ABSENCE (explicitly recorded, not silent)
               └──► INVALID_NUMBER ─► FAMILY_NOTIFIED (no retries)
```

- Each check-in is created ahead of time from `call_schedules` (materialised for the next 48h),
  with a unique key `(elderly_profile_id, scheduled_for)` so re-materialisation is idempotent.
- Every transition is a row in `escalation_steps` (who/what/when/why) and an audit entry.
- Explicit distress from any source creates an incident **immediately** and runs in parallel to
  routine retries; it never waits for the retry ladder.
- Terminal states require positive human or senior evidence, except `SKIPPED_*` which require a
  recorded reason. A check-in cannot be silently closed.

### Policy (data, per senior, versioned)

```json
{
  "attemptOffsetsMinutes": [0, 10, 25, 45],
  "retryOn": ["NO_ANSWER","BUSY","SWITCHED_OFF","NETWORK_FAILURE","VOICEMAIL","NO_RESPONSE","PROVIDER_ERROR"],
  "noRetryOn": ["INVALID_NUMBER"],
  "notifyFamilyAfterAttempt": 4,
  "highRiskNotifyFamilyAfterAttempt": 3,
  "familyAckTimeoutMinutes": 15,
  "trustedContactAckTimeoutMinutes": 15,
  "quietHours": {"start": "21:30", "end": "07:00"},
  "freshnessWindowHours": 6
}
```

### Watchdogs
1. **Overdue-step watchdog** (every minute): any job of an escalation type with `run_at < now() - 5 min` still not done → page on-call.
2. **External dead-man's switch**: the job runner pings an external heartbeat service every minute; if pings stop, the external service pages on-call. This catches "the whole platform is down".
3. **Provider health**: rolling error rates per provider; above threshold → switch to fallback path and alert.

## 6b. Nearest-responder dispatch (built, Phase 5a)

Stage 4 of the ladder. Full explanation with diagrams: the "How the nearest responder is found" doc linked from the PR.

1. **Gates**: the senior's consent for home visits, and a home map point. Missing either → `NOT_ALLOWED` / `NO_LOCATION`, care team handles it by phone.
2. **Candidate search** (`dispatch/Geo`, `DispatchService.nextWave`): pick a geohash precision whose cells are at least the search radius wide, take the home's cell plus its 8 neighbours (this provably covers the whole circle), and query only verified, on-duty responders in those cells through partial prefix indexes.
3. **Exact filter and ranking**: haversine distance; drop anyone beyond min(max radius, their own radius) or with a location older than 12 h; keep the k nearest with a bounded max-heap (`NearestSelector`, O(n log k)), ties broken by fresher location.
4. **Offers in rounds**: k = 1 (2 for critical). Each round has a durable expiry job keyed `dispatch-expire:{incident}:{wave}`; a stale timer does nothing. A decline moves on at once. After 4 rounds or when nobody is left → `NO_RESPONDER`, care team.
5. **First accept wins**: the incident row is locked (`select … for update`) and partial unique indexes allow one live visit per incident and per responder, so even two API instances can't double-assign.
6. **Visit**: the address is revealed only on accept; arrival-check timer alerts the care team if nobody arrives; the incident closes only on a recorded outcome.

## 7. Voice pipeline (design for Phase 3)

```
Exotel ──audio WS──► voice-gateway
                      ├─ VAD + STT (streaming)
                      ├─ in-call safety rules (deterministic phrase lists, DTMF 9) ──► API: raise incident now
                      ├─ dialogue orchestrator: slot script + senior context + LLM turn
                      ├─ output guardrail (no diagnosis / no dose advice patterns) ──► TTS ──► Exotel
                      └─ on hangup: transcript (if consented) → API → structured extraction job
```

- Context passed to the LLM is minimised: preferred name, language, due medicines (names as
  entered, not diagnoses), last 3 summaries' open follow-ups. No address, no family phone numbers.
- Structured extraction runs after the call with a strict JSON schema; any field the model
  cannot ground in the transcript is `UNKNOWN`. A summary that fails validation is stored as
  `EXTRACTION_FAILED` and routed to ops for manual review rather than discarded.
- "Answered but no meaningful response" (e.g. silence, only noise, or confusion detected) is a
  distinct outcome that retries once and then escalates — it is not "completed".

## 8. Failure modes and fallbacks

| Failure | Detection | Fallback |
| --- | --- | --- |
| LLM/STT/TTS down or slow | gateway health check, latency budget | IVR flow with recorded prompts + DTMF; check-in still recorded |
| Telephony provider down | API errors, webhook silence | Secondary provider (Phase 3 evaluation); SMS to senior; family notified that check-ins are degraded; ops manual call list |
| Webhook never arrives | Attempt has `expected_by` deadline | Poll provider call status API; if still unknown → treat as failed attempt (retry), never as success |
| Notification channel down | delivery failures | Other channels; ops task |
| DB primary failure | managed failover | Jobs resume from DB state after failover; no in-memory state to lose |
| API instance crash | orchestrator health checks | Leases expire, another instance picks jobs up |
| Region outage | external heartbeat | Documented manual runbook: ops calls the at-risk list exported nightly to a secure secondary location |
| Senior's power/phone outage | repeated SWITCHED_OFF | Normal escalation ladder; trusted contact is the key rung |

## 9. Environments

`local` (docker compose: postgres, api, web, mock providers) → `staging` (real providers in
sandbox/test mode) → `production` (India region). Configuration only via environment variables
(see ENVIRONMENT_VARIABLES.md).
