# Product Requirements Document — CareCircle (working name)

Status: Phase 1 draft · Owner: founding team · Last updated: 2026-12-20

> Working name only. Nothing here is a trademark search or brand decision.

## 1. Problem

Many Indian seniors live alone while their children live in other cities or abroad. The
children cannot check in several times a day. The risks we address are: missed medicines,
unnoticed illness or falls, loneliness, difficulty arranging errands or appointments, and no
one noticing when something goes wrong.

## 2. What we promise (and what we must not promise)

The brief's promise is *"Your parents are never left without a care response, even when you
are far away."*

**Challenge.** That sentence is only true if a human being is always available to act when the
automation cannot. It is a 24×7 operational commitment, not a software feature. Until we have a
staffed operations desk around the clock and contracted responders in a city, the honest promise
is narrower:

> "Every scheduled check-in is either completed, or escalated to your family and our care team
> until someone confirms your parent is okay."

The software is built for the strong promise (every unresolved case ends up with a named human
owner, nothing is silently dropped). Marketing should use the narrow promise until operations
can back the strong one, city by city.

We do **not** provide: medical diagnosis, prescription changes, ambulance services, nursing,
or emergency response ourselves. For a medical emergency we direct people to **112** (India's
Emergency Response Support System) and **108** where available, and to the family.

## 3. Users and roles

| Role | Who | Primary surface |
| --- | --- | --- |
| Senior (data principal) | The elderly person. Often low smartphone familiarity; may only have a feature phone. | Phone calls (primary), simple Hindi-first mobile web app |
| Family member | Children/relatives, possibly abroad. Usually the payer. | Family dashboard (web, mobile-responsive) |
| Trusted local contact | Neighbour/relative nominated by family who agrees to do welfare checks. Not paid by us. | SMS/WhatsApp links, simple web page |
| Responder | Verified, paid local partner doing welfare visits/errands. | Responder PWA |
| Care operations agent | Our staff. Handles escalations, calls seniors and families, dispatches responders. | Ops console |
| Clinical reviewer (future) | Qualified nurse/doctor via partner. Reviews health concerns. | Ops console (restricted view) |
| Administrator | Our staff. Configuration, verification, billing, audit. | Admin dashboard |

Key principle: **the senior is the data principal**, not the paying child. The senior's consent
(or a legal guardian's, where the senior cannot consent) is required for calls, recording,
health data and sharing with family. A family member cannot enrol a parent silently.

## 4. Critical assumptions, challenged

| # | Assumption in the brief | Concern | Decision |
| --- | --- | --- | --- |
| A1 | Use Twilio or Exotel | Twilio's India guidelines say outbound calls to Indian numbers are only allowed **from non-Indian Twilio numbers** and domestic calling is N/A. A senior would see an international caller ID, which they are trained to ignore as fraud, and we pay international rates. | **Exotel** (India-native, Indian caller ID, AgentStream bidirectional audio streaming for voice AI) as primary. Telephony is behind an interface; Plivo India or a second Exotel account as failover is evaluated in Phase 3. Requires business KYC. |
| A2 | 5 retries over ~105 min before family is told | From 9:00 the family would hear at ~10:45. For a fall, that is slow; for a senior at the temple, five calls is harassment. | Per-senior **escalation policy** with risk tiers. Default: 4 attempts at +0/+10/+25/+45 min, family notified at attempt 3 failing for *high-risk* profiles and after the last attempt otherwise. Seniors can pre-declare **absence windows** ("I'm at my daughter's till Sunday") which pause routine calls but not explicit-help flows. |
| A3 | 3 AI calls every day | Call fatigue, cost, and some seniors will dislike it. | 3 is a default, not a rule. Senior can choose 1–3. Each slot is individually consented. |
| A4 | Local delivery partners do welfare checks | Liability, police verification, insurance, and the fact that a stranger cannot enter a locked home. | Ladder: (1) family, (2) **family-nominated trusted local contact** with key access, (3) verified paid responder via partner agency, (4) emergency services. Responders are never described as medical staff. Marketplace (Module E) needs real partnerships and is Phase 5; it cannot be faked. |
| A5 | AI detects distress and emergencies | LLMs miss things and hallucinate. A false "all good" is the worst failure. | AI output is **advisory**. Deterministic rules run alongside the LLM (keyword/phrase lists in Hindi/English, DTMF "press 9 for help", call-quality signals). Any uncertainty resolves toward "unable to confirm", never "safe". Escalations go to humans. |
| A6 | "Safe" status on the dashboard | Absence of alerts ≠ safe. | Status is derived only from positive evidence with a timestamp and expires. See §7. |
| A7 | Transcripts for every call | Health data, DPDP Act, storage cost, breach impact. | Transcripts only with explicit recording consent; default retention 90 days, summaries 2 years, audio not stored by default. |
| A8 | ₹999 Basic plan | Rough per-call cost (telephony + STT + LLM + TTS) at 3 calls/day of ~3 min plus retries may approach or exceed ₹999/month before ops staff cost. | **Unverified estimate, needs real vendor quotes.** Pricing engine is data-driven so plans can change without deploys. Recommend Basic = 1 AI call/day. |
| A9 | Senior has a smartphone | Many have feature phones or share phones. | Telephone-first: scheduled calls, an inbound number they can call anytime, IVR fallback, missed-call-to-request-callback. App is optional. |
| A10 | Spring Boot + Next.js | Reasonable. Escalation timers must survive restarts and deploys. | Keep the stack. **Postgres is the source of truth for all timers and jobs** (not Redis, not in-memory schedulers). Redis is optional, for rate limiting/cache only. |
| A11 | WhatsApp notifications | Requires Meta-approved templates via a BSP; SMS in India requires DLT registration of sender ID and templates. | Both are integration interfaces with mocks until registration is done. Push + email work first; SMS/WhatsApp follow approvals. |

## 5. Feature breakdown

Legend: **MVP** = needed before the first paying family in one city. **Later** = after MVP.

### Module A — AI voice companion (MVP)
- Call schedules per senior: slot (morning/afternoon/evening/custom), local time, days, language, enabled flag.
- Outbound call via telephony provider; real-time voice agent over bidirectional audio stream.
- Conversation script per slot, personalised with the senior's name, honorific ("Sharma ji"), medicines due in that slot, and *relevant* recent history (e.g. "yesterday you mentioned knee pain").
- Languages: Hindi, English, Hinglish at launch; language is per senior.
- Hard guardrails in the system prompt **and** post-processing: never diagnose, never advise on dose changes, always suggest contacting a doctor/family for medical concerns, always offer "would you like me to connect you to a person?".
- In-call emergency detection → immediate escalation (does not wait for the call to end).
- Post-call structured extraction (JSON schema): wellbeing, sleep, pain/discomfort, medicine confirmations per medication, requests for help, unanswered questions, confusion indicators, follow-ups.
- Call log: status, start/end, duration, provider call id, transcript (if consented), summary, medication results, concern indicators, escalation status.
- Opt-out by voice ("mujhe call mat karo"), by app, or by family with senior's confirmation. Opt-out of routine calls never disables explicit help lines.
- **Fallback when the AI pipeline is down:** pre-recorded Hindi/English IVR with DTMF ("press 1 if you are fine, 2 if you need help, 3 to talk to a person"). If telephony is down too: SMS to senior and family + ops task for manual calling.

### Module B — Missed-call & safety escalation engine (MVP, most critical)
- Each scheduled slot becomes a **check-in** with a state machine (§6 of ARCHITECTURE.md).
- Call outcome classification: answered+engaged, answered-no-meaningful-response, no-answer, busy, rejected, switched off/unreachable, network failure, invalid number, voicemail, provider error.
- Retry policy per senior (attempt offsets, max attempts, which outcomes retry, quiet hours).
- Invalid number → straight to family + ops (no point retrying).
- Family notification fan-out across channels with per-channel delivery tracking; acknowledgment by any family member with an action: "I spoke to them", "call again", "request local check", "this is an emergency".
- Ack timeout → next rung (trusted local contact → responder request → ops supervisor).
- Explicit distress at any point skips the ladder to an emergency incident.
- Every transition audited; duplicate-event-safe; worker-crash-safe.
- **Watchdog**: if any escalation step is overdue by more than N minutes, page the ops on-call. If the platform itself is down, an external heartbeat monitor pages on-call.

### Module C — Family dashboard (MVP subset)
MVP: overview, today's timeline, call history, medication tracking, alerts with acknowledge, family members & permissions, care schedule, notification preferences, settings. Later: billing self-service, health observations trends, responder visits.

### Module D — Medication management (MVP)
- Medications entered by an authorised family member/ops: name, strength/dose *as written on the prescription*, instructions, prescriber, start/end, schedule (times, days).
- AI asks per due medication; outcomes: `TAKEN_CONFIRMED`, `NOT_TAKEN`, `UNSURE`, `SKIPPED_PER_DOCTOR`, `UNABLE_TO_CONFIRM`. Reminder delivery never implies taken.
- Missed-medication alert rules (configurable, e.g. 2 consecutive NOT_TAKEN for a critical medication flagged by family).
- No dosage advice, no interaction checking presented as medical advice.

### Module E — Local care marketplace (Later, Phase 5)
Provider onboarding, KYC & background verification status (via a verification vendor), categories, service area, availability, pricing, matching, assignment, live status, visit verification (OTP from senior/family + geofence), payments, reviews. Qualification badges only from verified documents.

### Module F — Emergency management (MVP core, expands later)
Incident with unique id, category, priority (P1–P4), trigger source, assignee, family notification status, timeline, resolution, audit. Configurable rules. Human escalation console. Dedup: one open incident per senior per category window.

### Module G — Senior experience (MVP)
Phone-first. Optional mobile web: 3 big buttons — "Mujhe madad chahiye" (help), "Parivaar ko call karein" (call family), "Main theek hoon" (I'm OK). Large text, high contrast, Hindi default, minimal navigation, works on low-end Android.

### Module H — Admin & operations (MVP subset)
Ops queue (escalations, incidents), senior/family lookup with purpose-bound access, schedule/policy configuration, audit log viewer. Later: revenue, provider verification, subscription management.

### Business engine (Phase 6)
Plans, prices, features and limits as data. Monthly/annual billing, renewals, expiry, invoices with GST, add-on charges, refunds. Payment gateway (Razorpay or Cashfree — to evaluate) with idempotent webhooks.

## 6. User journeys (MVP)

### J1 — Family enrols a parent
1. Child signs up (email + password; phone OTP once SMS is approved).
2. Adds parent: name, preferred name/honorific, phone, language, city/address, timezone, emergency contacts.
3. Profile is `PENDING_CONSENT`. **No calls are placed yet.**
4. Ops (or the AI in a dedicated consent call) calls the parent, explains the service in their language, and records consent per purpose: scheduled calls, call recording/transcripts, health data, sharing with named family members, responder visits. Consent evidence (who, how, when, script version) is stored.
5. If the parent declines, the profile stays inactive and the child is told. If the parent cannot consent due to cognitive impairment, a legal guardian's verifiable consent is required (DPDP Rules, rule 11) — captured by ops with documents.
6. Profile becomes `ACTIVE`; schedules start the next slot.

### J2 — Normal morning call
9:00 call → senior answers → 3-minute conversation → medicines confirmed → summary saved → family timeline shows "9:03 Morning check-in completed · BP medicine confirmed taken".

### J3 — No answer
9:00 no answer → 9:10 busy → 9:25 no answer → 9:45 switched off → family notified (push+SMS+WhatsApp+call) → daughter taps "I spoke to Papa, he's fine" at 9:52 → check-in closed as `VERIFIED_BY_FAMILY` → timeline shows who verified.

### J4 — No answer, family silent
… family not acknowledged within 15 min → trusted neighbour gets SMS with link → no response in 15 min → ops agent assigned, calls everyone, decides to request a responder visit → responder accepts, arrives, verifies identity, records outcome "Safe, phone was on silent" with OTP from senior → family notified → closed.

### J5 — Explicit emergency during a call
Senior says "mujhe chakkar aa raha hai, gir gaya hoon" → in-call classifier + rules flag P1 → AI tells senior it is alerting family and help, advises calling 112, offers to stay on the line → incident P1 created immediately → ops agent paged, family called → ops guides family to 112/ambulance; responder dispatched only as a supplementary welfare visit → incident remains open until a human records the outcome.

### J6 — Senior withdraws consent
Senior says "ab call mat karna" → AI confirms ("Theek hai, main aage se call nahi karungi. Agar kabhi madad chahiye to is number par call karein.") → routine calls stop from the next slot → family informed that calls were paused at the parent's request → ops follow-up within 24h → no further retries/escalations for routine slots.

## 7. Safety status model (family-facing)

Computed per senior, each with the evidence and its time:

| Status | Meaning | Evidence required |
| --- | --- | --- |
| `CONFIRMED_SAFE` | A human confirmed wellbeing recently | Senior engaged on a call, family ack "spoke to them", or responder visit outcome — within the configured freshness window (default 6h) |
| `CHECKIN_COMPLETED` | Call completed, but with mild concerns or partial answers | Completed call with non-urgent flags |
| `NOT_YET_CONTACTED` | Next check-in hasn't happened yet and the last evidence has expired | Time-based |
| `UNABLE_TO_VERIFY` | Attempts failed, escalation in progress | Open escalation |
| `ASSISTANCE_REQUESTED` | Senior or family asked for help | Open service/help request |
| `EMERGENCY_IN_PROGRESS` | Open P1/P2 incident | Open incident |

Precedence: emergency > assistance > unable to verify > checkin completed > confirmed safe > not yet contacted. **There is no default "safe".**

## 8. Non-functional requirements

- No escalation step may be lost across restarts, deploys, worker crashes, or duplicate webhooks.
- Escalation step latency SLO: p99 < 2 min behind schedule; overdue > 5 min pages on-call.
- Availability target for escalation path: 99.9% monthly at launch.
- Data residency: India region (Indian cloud region) for personal and health data.
- Accessibility: WCAG 2.2 AA for family/admin; senior app tested with real seniors.
- Languages: Hindi + English UI; Devanagari for senior app.

## 9. Out of scope (for now)

Wearables, fall-detection devices, telemedicine, pharmacy fulfilment, insurance, any medical decision-making.
