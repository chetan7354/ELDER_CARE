# Implementation plan, risks, and external integrations

## 1. Phases and exit criteria

Each phase ends only when its exit criteria pass in CI. A phase can start design work early,
but nothing is called "done" until tests and docs are in.

| Phase | Scope | Exit criteria |
| --- | --- | --- |
| 1 — Foundations on paper | PRD, architecture, schema, journeys, threat model, this plan | Docs reviewed by founder |
| 2 — Identity & care core | Auth (register/login/refresh/logout), roles, senior profiles, family relationships & invitations, emergency contacts, health profile (minimal), consent records, audit log, rate limiting; web: login, family senior list, add senior, senior detail, invite family, record consent (ops) | Integration tests for authz/IDOR, consent gating, token rotation; web connected to real API; docs updated |
| 3 — Calling & medication | Durable job runner, call schedules & check-in materialisation, `TelephonyProvider` (Exotel + mock), webhook ingestion with signature checks, call attempts/sessions, voice gateway MVP, IVR fallback, structured extraction, medication CRUD and logs | Scenarios 1–5, 12, 14–17 from the brief pass against mocks; one real Exotel sandbox call recorded in TESTING.md |
| 4 — Escalation & family | Escalation policies, cases, family notification fan-out (push/email first; SMS/WhatsApp behind interfaces), acknowledgements, incident management, ops console, family dashboard with status model and timeline, SSE | Scenarios 6, 7, 11, 13, 18 pass; watchdog alerts tested; chaos test (kill worker mid-escalation) passes |
| 5 — Responders | Responder onboarding, documents, verification states, availability, matching by distance, offers/accept/reject, visit verification (OTP + geofence), wrong-address flow, responder PWA | Scenarios 8–10 pass; no assignment possible for unverified responders (tested) |
| 6 — Admin & billing | Admin dashboard metrics from real queries, plans/prices as data, subscriptions, invoices, payment gateway webhooks with idempotency, refunds, reports | Payment idempotency tests; price change without deploy demonstrated |
| 7 — Hardening & launch | Load tests (concurrent calls, job throughput), security testing (OWASP ZAP, dependency scanning), DR drill, column encryption, MFA for staff, deletion workflow, production readiness review | Readiness checklist signed off |

## 2. Technical and business risks

| # | Risk | Impact | Likelihood | Mitigation |
| --- | --- | --- | --- | --- |
| R1 | Hindi/Hinglish STT accuracy on elderly speech over phone audio (8 kHz, background noise, dentures, regional accents) | Misheard "I fell" or medicine confirmations | High | Benchmark vendors on real recordings (with consent) before choosing; deterministic phrase triggers; confirm critical answers ("Aapne kaha dawai le li, sahi?"); uncertainty → `UNABLE_TO_CONFIRM` |
| R2 | Voice latency makes AI feel robotic | Seniors hang up | Medium | Streaming STT/TTS, short turns, filler phrases, latency budget < 1.5s/turn measured |
| R3 | False reassurance from AI | Missed emergency | Medium | AI advisory only; "safe" needs positive evidence; human review of distress flags |
| R4 | Alert fatigue for families | Families ignore real alerts | High | Per-senior policies, absence windows, clear severity, digest for non-urgent |
| R5 | Telecom blocking / spam labelling of our number | Calls unanswered | Medium | Indian caller ID via Exotel, consistent number, consent records, TRAI-compliant series; brief seniors in consent call; Truecaller business verification (to evaluate) |
| R6 | TRAI/DLT, WhatsApp template, KYC approvals take weeks | Launch delay | High | Start registrations now; build with mocks; push/email first |
| R7 | Responder liability & safety | Legal and physical harm | Medium | Partner agencies with insurance, background checks via vendor, clear non-medical positioning, legal review before Phase 5 launch |
| R8 | Unit economics (AI + telephony + 24×7 ops) vs ₹999 | Business not viable | High | Get vendor quotes; measure cost per call in Phase 3; plans as data |
| R9 | 24×7 human ops staffing | Promise can't be kept at night | High | Narrow promise until staffed; on-call rota; escalation to family first |
| R10 | DPDP compliance, health data | Penalties, trust loss | Medium | Consent per purpose, minimisation, retention jobs, DPIA, counsel review |
| R11 | Single provider outage (telephony/LLM) | Missed check-ins | Medium | Interfaces + fallback provider + IVR fallback + ops manual list |
| R12 | Scheduler bugs (timezone, DST abroad for family, quiet hours) | Calls at wrong time | Medium | All schedules in senior's timezone; property tests around midnight/quiet hours |
| R13 | Shared phones / someone else answers | Wrong person's answers recorded | Medium | AI asks for the senior by name; "speaking with someone else" outcome |

## 3. External integrations and credentials needed

Nothing below is configured yet. Each is built as an interface with a **clearly labelled mock**
(`*MockProvider`, enabled only when `APP_PROVIDERS_MODE=mock`) until real credentials exist.

| Integration | Purpose | What the business must obtain | Env vars (see ENVIRONMENT_VARIABLES.md) | Phase |
| --- | --- | --- | --- | --- |
| Exotel | Outbound calls, call status webhooks, AgentStream bidirectional audio, IVR fallback, (optionally) SMS | Exotel account with business KYC, Indian virtual number (ExoPhone), AgentStream enabled, appropriate TRAI series for service calls | `EXOTEL_ACCOUNT_SID`, `EXOTEL_API_KEY`, `EXOTEL_API_TOKEN`, `EXOTEL_SUBDOMAIN`, `EXOTEL_CALLER_ID`, `EXOTEL_WEBHOOK_SECRET` | 3 |
| Secondary telephony (Plivo India or other) | Failover | Account + India KYC | `PLIVO_*` | 3–7 |
| STT/TTS vendor (Sarvam / Google / Deepgram / ElevenLabs) | Speech | API keys after benchmark | `STT_PROVIDER`, `STT_API_KEY`, `TTS_PROVIDER`, `TTS_API_KEY` | 3 |
| LLM (Anthropic Claude) | Dialogue + structured extraction | API key, data processing terms reviewed for health data | `ANTHROPIC_API_KEY`, `LLM_MODEL` | 3 |
| Firebase Cloud Messaging | Push to family/responder apps | Firebase project, service account | `FCM_PROJECT_ID`, `FCM_SERVICE_ACCOUNT_JSON` | 4 |
| SMS (DLT) | Alerts, OTP | DLT registration (entity, sender header, templates) with a telco DLT portal; SMS provider account | `SMS_PROVIDER`, `SMS_API_KEY`, `SMS_SENDER_ID`, `SMS_DLT_ENTITY_ID` | 4 |
| WhatsApp Business Platform | Alerts | Meta Business verification, a BSP (or Cloud API), approved utility templates | `WHATSAPP_PHONE_NUMBER_ID`, `WHATSAPP_ACCESS_TOKEN`, `WHATSAPP_APP_SECRET` | 4 |
| Email (SES/Postmark) | Alerts, invitations | Domain verification (SPF/DKIM/DMARC) | `EMAIL_PROVIDER`, `EMAIL_API_KEY`, `EMAIL_FROM` | 2–4 |
| Google Maps Platform | Geocoding, distance/ETA | API key restricted by API and referrer/IP | `GOOGLE_MAPS_API_KEY` | 5 |
| Background verification vendor | Responder checks | Contract with a verification company | `BGV_PROVIDER`, `BGV_API_KEY` | 5 |
| Payment gateway (Razorpay/Cashfree) | Subscriptions, payments, refunds | Merchant account, KYC, webhook secret | `PAYMENTS_KEY_ID`, `PAYMENTS_KEY_SECRET`, `PAYMENTS_WEBHOOK_SECRET` | 6 |
| External heartbeat monitor | Dead-man's switch | Account (e.g. Healthchecks.io / Better Stack) | `HEARTBEAT_URL` | 4 |
| Error tracking (Sentry) | Errors | Project DSN | `SENTRY_DSN` | 2+ |

**Not software, but blocking real-world operation:** 24×7 ops staffing plan, responder partner
agreements, insurance, legal review of terms/consent scripts, clinical advisor to review AI
scripts and escalation rules, DLT/WhatsApp/KYC approvals.
