# Database schema

PostgreSQL 16. Migrations live in `backend/src/main/resources/db/migration` (Flyway).
Tables marked **(built)** exist in migrations today; the rest are the design, added in the
phase that needs them so we never ship unused tables.

Conventions
- Primary keys: `uuid` (generated in the app, UUIDv7-style ordering not required).
- Every table: `created_at timestamptz not null default now()`, `updated_at timestamptz not null default now()`.
- Soft delete via `deleted_at timestamptz` only where a record must disappear from product views
  but be kept for audit/legal reasons (users, elderly_profiles, medications, responders).
  Event/log tables are append-only and never soft-deleted.
- Enums stored as `text` with `CHECK` constraints (easier migrations than PG enums).
- Times stored in UTC; each senior has an IANA `timezone` used for schedules.
- Optimistic locking `version bigint` on rows edited concurrently by humans.
- Tenant isolation: there is no multi-tenant org yet; isolation is per senior through
  `family_relationships` (enforced in the service layer, tested). Row-level security is a
  Phase 7 hardening option.

## Identity & care

### users **(built)**
| column | type | notes |
| --- | --- | --- |
| id | uuid pk | |
| email | text null | stored lower-case; unique on `lower(email)` where not deleted |
| phone_e164 | text null | unique where not null and not deleted; `CHECK (phone ~ '^\+[1-9][0-9]{7,14}$')` |
| password_hash | text null | bcrypt; null for phone-OTP-only or senior accounts |
| full_name | text not null | |
| role | text not null | `FAMILY, SENIOR, RESPONDER, OPS_AGENT, ADMIN` |
| staff_permissions | text[] not null default '{}' | e.g. `HEALTH_DATA`, `RESPONDER_VERIFY` |
| status | text not null | `ACTIVE, SUSPENDED` |
| preferred_language | text not null default 'en' | `en, hi` |
| failed_login_count, locked_until | int, timestamptz | brute-force lockout |
| last_login_at, deleted_at | timestamptz | |
CHECK: at least one of email/phone present.

### refresh_tokens **(built)**
`id, user_id fk, token_hash (sha-256, unique), family_id uuid (rotation chain), expires_at, revoked_at, replaced_by uuid, created_ip, user_agent`.
Reuse of a revoked token revokes the whole `family_id` chain (token theft detection).

### elderly_profiles **(built)**
`id, full_name, preferred_name, honorific (e.g. "ji"), date_of_birth null, gender null, phone_e164 not null, alt_phone_e164 null, preferred_language (hi/en/hinglish), timezone (default Asia/Kolkata), address_line1, address_line2, locality, city, state, postal_code, latitude numeric(9,6) null, longitude null, access_notes (gate code / key-holder; restricted), risk_tier (STANDARD/HIGH), status (PENDING_CONSENT/ACTIVE/PAUSED/INACTIVE), user_id null fk users (if senior has an app login), created_by fk users, version, deleted_at`.
Index: `(status)`, unique `(phone_e164) where deleted_at is null` — one active profile per phone.

### family_relationships **(built)**
`id, elderly_profile_id fk, user_id fk, relationship (SON/DAUGHTER/SPOUSE/SIBLING/RELATIVE/FRIEND/NEIGHBOUR/GUARDIAN/OTHER), is_primary, can_view_health, can_manage_medications, can_manage_schedule, can_manage_family, receives_alerts, alert_priority int (order of notification), status (ACTIVE/REMOVED), version`.
Unique `(elderly_profile_id, user_id) where status='ACTIVE'`. Partial unique `(elderly_profile_id) where is_primary and status='ACTIVE'` — exactly one primary.

> "family_members" from the brief is not a separate table: a family member is a `users` row with
> role FAMILY plus one or more `family_relationships`. This avoids duplicating identity data.

### family_invitations **(built)**
`id, elderly_profile_id fk, invited_by fk users, email/phone, relationship, permission flags, token_hash unique, expires_at, accepted_at, accepted_by, revoked_at`.

### emergency_contacts **(built)**
Non-user contacts (neighbour, trusted local contact): `id, elderly_profile_id, name, phone_e164, relationship, is_trusted_local_contact, has_key_access, priority, notes, consent_obtained_at`.

### health_profiles **(built, minimal)**
One row per senior. Deliberately minimal: `elderly_profile_id pk/fk, conditions_summary text (free text entered by family, shown to AI only as "things to be gentle about"), mobility_notes, allergies_notes, primary_doctor_name, primary_doctor_phone, blood_group null, updated_by`.
Access requires `can_view_health` or staff `HEALTH_DATA`. Encrypted at column level in Phase 7 (pgcrypto or app-level envelope encryption with KMS).

### consent_records **(built)**
Append-only. `id, elderly_profile_id, purpose (SCHEDULED_CALLS/CALL_RECORDING/HEALTH_DATA/FAMILY_SHARING/RESPONDER_VISITS/MARKETING), status (GRANTED/WITHDRAWN/DENIED), granted_by_type (SENIOR/LEGAL_GUARDIAN), method (VERBAL_CALL/WRITTEN/APP), evidence_ref (call session id or document ref), script_version, recorded_by fk users, recorded_at, notes`.
Current consent = latest row per (senior, purpose). Index `(elderly_profile_id, purpose, recorded_at desc)`.

### audit_logs **(built)**
Append-only. `id bigserial, occurred_at, actor_user_id null, actor_type (USER/SYSTEM/PROVIDER), action text, entity_type, entity_id, elderly_profile_id null, purpose null, ip, request_id, details jsonb (no secrets, no health free-text)`.
Indexes: `(entity_type, entity_id)`, `(elderly_profile_id, occurred_at desc)`, `(actor_user_id, occurred_at desc)`. Retention ≥ 1 year (DPDP Rules require logs ≥ 1 year); revoke UPDATE/DELETE from the app role in production.

## Scheduling & calls (Phase 3)

### call_schedules
`id, elderly_profile_id, slot (MORNING/AFTERNOON/EVENING/CUSTOM), local_time time, days_of_week smallint[] , language, enabled, escalation_policy_id null, version`. Unique `(elderly_profile_id, slot) where slot<>'CUSTOM'`.

### absence_windows
`id, elderly_profile_id, starts_at, ends_at, reason, created_by, pauses (ROUTINE_CALLS)`.

### wellness_checkins
`id, elderly_profile_id, call_schedule_id null, scheduled_for timestamptz, slot, state (see ARCHITECTURE §6), state_changed_at, outcome_summary, verified_by_type (SENIOR/FAMILY/CONTACT/RESPONDER/OPS) null, verified_by_id null, policy_snapshot jsonb, version`.
Unique `(elderly_profile_id, scheduled_for)`. Index `(state, scheduled_for)`.

### call_attempts
`id, checkin_id fk, attempt_number, provider, provider_call_id unique null, requested_at, started_at, answered_at, ended_at, duration_seconds, outcome (ANSWERED_ENGAGED/NO_RESPONSE/NO_ANSWER/BUSY/REJECTED/SWITCHED_OFF/NETWORK_FAILURE/INVALID_NUMBER/VOICEMAIL/PROVIDER_ERROR/UNKNOWN), raw_status, expected_by, idempotency_key unique`.
Unique `(checkin_id, attempt_number)`.

### call_sessions
Connected-call details: `id, call_attempt_id unique, mode (AI_AGENT/IVR_FALLBACK/HUMAN), language_detected, transcript text null (only if CALL_RECORDING consent), transcript_expires_at, recording_ref null, ai_model_version, prompt_version`.

### conversation_summaries
`id, call_session_id unique, summary_text, wellbeing (GOOD/OK/POOR/UNKNOWN), sleep (GOOD/POOR/UNKNOWN), discomfort_reported bool, discomfort_notes, confusion_indicated bool, distress_indicated bool, help_requested bool, help_request_notes, unanswered_questions text[], follow_ups text[], extraction_status (OK/FAILED/NEEDS_REVIEW), reviewed_by null`.

### provider_webhook_events
`id, provider, provider_event_id, event_type, signature_valid bool, payload jsonb, received_at, processed_at, processing_error`. Unique `(provider, provider_event_id)`.

## Medication (Phase 3)

### medications
`id, elderly_profile_id, name, strength_text (as on prescription), instructions, prescriber_name, prescriber_phone, start_date, end_date null, is_critical bool, status (ACTIVE/STOPPED), added_by, version, deleted_at`.

### medication_schedules
`id, medication_id, local_time, days_of_week smallint[], slot_hint, dose_text`.

### medication_logs
`id, medication_id, medication_schedule_id, due_at, status (TAKEN_CONFIRMED/NOT_TAKEN/UNSURE/SKIPPED_PER_DOCTOR/UNABLE_TO_CONFIRM/PENDING), source (AI_CALL/FAMILY/SENIOR_APP/OPS), call_session_id null, recorded_by null, recorded_at`.
Unique `(medication_schedule_id, due_at)`; a later, more authoritative source may update with audit.

## Escalation & incidents (Phase 4)

### escalation_policies
`id, name, version, is_default, config jsonb (validated against schema), created_by`. Policies are immutable per version; seniors reference a version.

### escalation_cases
`id, checkin_id unique null, elderly_profile_id, reason, current_rung, state, opened_at, closed_at, closed_by, resolution`.

### escalation_steps
Append-only: `id, escalation_case_id, rung, action, target_type, target_id, started_at, due_at, completed_at, result`.

### risk_events
`id, elderly_profile_id, source (CALL/FAMILY/SENIOR_APP/OPS/RULE), source_ref, category, severity, detected_at, details jsonb, incident_id null`.

### emergency_incidents
`id, incident_number text unique (human-readable, e.g. INC-2026-000123), elderly_profile_id, category (EXPLICIT_HELP/FALL_REPORTED/SEVERE_DISCOMFORT/DISTRESS/REPEATED_UNANSWERED/FAMILY_WELFARE_REQUEST/MEDICAL_PROFESSIONAL_ESCALATION), priority (P1..P4), trigger_source, dedup_key, status (OPEN/ACKNOWLEDGED/IN_PROGRESS/RESOLVED/CANCELLED), assigned_ops_user_id, family_notification_status, opened_at, acknowledged_at, resolved_at, resolution_code, resolution_notes, version`.
Partial unique `(elderly_profile_id, dedup_key) where status in ('OPEN','ACKNOWLEDGED','IN_PROGRESS')`.

### incident_events
Append-only timeline: `id, incident_id, occurred_at, actor_type, actor_id, event_type, details jsonb`.

## Notifications (Phase 4)

### notifications
`id, recipient_user_id null, recipient_contact_id null, elderly_profile_id, category, template_key, template_vars jsonb (no health details), priority, related_entity_type/id, created_at, acknowledged_at, acknowledged_by, ack_action`.

### notification_deliveries
`id, notification_id, channel (PUSH/SMS/WHATSAPP/VOICE/EMAIL), provider, provider_message_id, status (QUEUED/SENT/DELIVERED/READ/FAILED), attempts, last_error, updated_at`. Unique `(notification_id, channel)`.

### outbox
`id, aggregate_type, aggregate_id, event_type, payload jsonb, created_at, dispatched_at, attempts, next_attempt_at, last_error`.

### jobs / dead_letter_jobs
See ARCHITECTURE §5.

## Password reset (built — V6)

- **password_reset_tokens**: `id, user_id, token_hash (SHA-256, unique), expires_at (30 min), used_at, retired_at, requested_ip, created_at`. The token itself is never stored: it exists only in the email. Partial index on open tokens per user.

## Responders & welfare-visit dispatch (Phase 5a, built — V5)

- **responders**: `id, user_id unique → users, phone_e164, city, verification_status (PENDING/VERIFIED/SUSPENDED/REJECTED), verification_note, verified_by, verified_at, service_radius_km (0.5–25, default 5), available bool, latitude, longitude, geohash (8 chars), location_accuracy_m, location_updated_at, version, timestamps`. Check: the location columns are all set or all null. Location comes only from the responder's own phone and always carries its time.
  - Partial indexes on `left(geohash, 3..6)` **where verified and available**: the nearest search reads only people who can actually go.
- **responder_assignments** (one row per offer): `id, incident_id, responder_id, wave, rank, distance_m, status (OFFERED/ACCEPTED/ARRIVED/COMPLETED/DECLINED/EXPIRED/CANCELLED/WITHDRAWN), offered_at, expires_at, responded_at, arrived_at, completed_at, outcome (SAFE_AND_WELL/NEEDS_HELP/EMERGENCY_SERVICES_CALLED/NO_ANSWER_AT_DOOR/WRONG_ADDRESS), outcome_note, reason, version`.
  - `unique (incident_id, responder_id)`: nobody is asked twice for the same incident.
  - Partial unique `ra_one_live_visit_per_incident (incident_id) where status in (ACCEPTED, ARRIVED)`: only one person goes.
  - Partial unique `ra_one_live_visit_per_responder (responder_id) where status in (ACCEPTED, ARRIVED)`: one visit at a time per responder.
  - Check: `COMPLETED` ⇔ an outcome is recorded. An offer is never "done" without a real visit result.
- **incidents** gains `dispatch_status (NOT_STARTED/NOT_ALLOWED/NO_LOCATION/SEARCHING/OFFERED/ASSIGNED/ON_SITE/DONE/NO_RESPONDER/ADDRESS_PROBLEM)` and `dispatch_wave`; resolution outcome gains `SAFE_CONFIRMED_BY_RESPONDER`.
- **elderly_profiles.latitude/longitude** (already in V1) are the home's map point, set by the family or care team.

## Responders & marketplace (Phase 5b, planned)

- **responders**: `id, user_id unique, legal_name, phone, kyc_status, background_check_status (NOT_STARTED/PENDING/CLEARED/FAILED/EXPIRED), background_check_vendor_ref, categories text[], service_area geography/center+radius_km, home_lat/lng, rating_avg, rating_count, status (APPLIED/VERIFIED/ACTIVE/SUSPENDED), suspended_reason, deleted_at`.
- **responder_documents**: `id, responder_id, doc_type, storage_ref (encrypted object store), status (PENDING/APPROVED/REJECTED), reviewed_by, reviewed_at, expires_at`.
- **responder_qualifications**: verified training/certifications only (`type, issuer, number, verified_by, expires_at`).
- **responder_availability**: `id, responder_id, day_of_week, start_time, end_time` + `responder_presence(responder_id, online bool, last_seen_at, last_lat, last_lng, last_location_at)` — location only from the responder's device, shown with its timestamp.
- **service_requests**: `id, elderly_profile_id, category, priority, origin (ESCALATION/FAMILY/SENIOR/OPS), incident_id null, requested_by, window_start, window_end, status (OPEN/MATCHING/ASSIGNED/EN_ROUTE/ARRIVED/COMPLETED/FAILED/CANCELLED), price_quote_id null`.
- **responder_assignments**: `id, service_request_id, responder_id, offered_at, responded_at, response (ACCEPTED/REJECTED/EXPIRED), eta_minutes, status`. Partial unique: one ACCEPTED active assignment per request.
- **visit_records**: `id, assignment_id unique, arrived_at, arrival_lat/lng, geofence_ok bool, identity_verified_method (SENIOR_OTP/FAMILY_OTP/PHOTO_ID), outcome (SAFE/NEEDS_ASSISTANCE/EMERGENCY_ESCALATED/NOT_FOUND/WRONG_ADDRESS/NO_ACCESS), notes, photos_ref null (consented only), completed_at`. A service request is not COMPLETED without a visit record.
- **reviews**: `id, service_request_id unique, rating 1–5, comment, created_by`.

## Billing (Phase 6)

- **plans**: `id, code unique, name, description, features jsonb (calls_per_day, family_seats, responder_visits_included…), active`.
- **plan_prices**: `id, plan_id, interval (MONTH/YEAR), amount_paise bigint, currency 'INR', tax_rate_bps, valid_from, valid_to`. Prices change by inserting rows, never by deploys.
- **subscriptions**: `id, elderly_profile_id, payer_user_id, plan_price_id, status (TRIALING/ACTIVE/PAST_DUE/CANCELLED/EXPIRED), current_period_start/end, cancel_at_period_end, gateway_subscription_id`.
- **invoices**: `id, invoice_number unique (sequential per FY), subscription_id null, payer_user_id, lines jsonb, subtotal_paise, tax_paise, total_paise, status, issued_at, pdf_ref`.
- **payments**: `id, invoice_id, gateway, gateway_payment_id unique, idempotency_key unique, amount_paise, status, raw jsonb`.
- **refunds**: `id, payment_id, amount_paise, reason, gateway_refund_id unique, status, created_by`.
- **service_charges**: add-on charges linked to service_requests.

## Retention (defaults, configurable)

| Data | Retention | Mechanism |
| --- | --- | --- |
| Transcripts | 90 days | nightly job nulls `transcript` after `transcript_expires_at` |
| Audio recordings | not stored by default; if consented, 30 days | object-store lifecycle |
| Conversation summaries, medication logs | 2 years or until account deletion + 30 days | deletion workflow |
| Audit logs | ≥ 1 year (legal minimum), default 3 years | partitioned by month, drop old partitions |
| Incident records | 7 years (potential legal claims) — **needs legal review** | |
| Deleted accounts | anonymised 30 days after deletion request (48h notice per DPDP Rules before erasure) | deletion workflow (Phase 7) |

## Emergency booking (Phase 5b, built — V7)
- **responders** gains `kind (PERSON/HOSPITAL)`, `organisation_name`, `has_vehicle`. Hospitals need no fresh location and can run several emergencies at once.
- **sos_requests**: one emergency. `source (SELF/FAMILY/SENIOR_BUTTON)`, who, `need`, position and where it came from (`DEVICE/HOME`), `status (SEARCHING/ASSIGNED/ARRIVED/TO_HOSPITAL/NO_HELPER/COMPLETED/CANCELLED)`, 4-digit `safety_code`, search round and deadline, outcome. Partial unique indexes allow one open request per person and per senior. For a senior, `incident_id` links the critical `SOS_BUTTON` alert.
- **sos_offers**: one row per helper asked. Partial unique indexes: one active helper per request; one job at a time per person (`exclusive`).
- **sos_buttons**: the parent's no-login link; only the token's SHA-256 is stored; one live link per senior.
