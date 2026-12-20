-- Phase 3a: durable jobs, call schedules, check-ins, call attempts, provider events, call sessions.

create table jobs (
    id               uuid primary key,
    type             text not null,
    payload          jsonb not null default '{}'::jsonb,
    run_at           timestamptz not null,
    status           text not null default 'READY' check (status in ('READY','RUNNING','DONE','DEAD')),
    attempts         int not null default 0,
    max_attempts     int not null default 5,
    locked_by        text,
    locked_until     timestamptz,
    idempotency_key  text not null unique,
    last_error       text,
    created_at       timestamptz not null default now(),
    updated_at       timestamptz not null default now()
);
create index jobs_ready_idx on jobs (run_at) where status = 'READY';
create index jobs_running_idx on jobs (locked_until) where status = 'RUNNING';
create index jobs_dead_idx on jobs (updated_at) where status = 'DEAD';

create table call_schedules (
    id                  uuid primary key,
    elderly_profile_id  uuid not null references elderly_profiles(id),
    slot                text not null check (slot in ('MORNING','AFTERNOON','EVENING')),
    local_time          time not null,
    days_of_week        smallint[] not null default '{1,2,3,4,5,6,7}',
    enabled             boolean not null default true,
    created_by          uuid references users(id),
    created_at          timestamptz not null default now(),
    updated_at          timestamptz not null default now(),
    version             bigint not null default 0,
    constraint call_schedules_days check (days_of_week <@ '{1,2,3,4,5,6,7}'::smallint[] and cardinality(days_of_week) > 0)
);
create unique index call_schedules_slot_uq on call_schedules (elderly_profile_id, slot);

create table wellness_checkins (
    id                  uuid primary key,
    elderly_profile_id  uuid not null references elderly_profiles(id),
    call_schedule_id    uuid references call_schedules(id),
    slot                text not null,
    scheduled_for       timestamptz not null,
    state               text not null default 'SCHEDULED' check (state in (
                          'SCHEDULED','CALLING','IN_CONVERSATION','RETRY_WAIT',
                          'COMPLETED','COMPLETED_WITH_CONCERN','EMERGENCY_FLAGGED','UNREACHABLE',
                          'SKIPPED_NO_CONSENT','SKIPPED_PAUSED')),
    state_changed_at    timestamptz not null default now(),
    attempts_made       int not null default 0,
    outcome_note        text,
    needs_attention     boolean not null default false,
    attention_resolved_at timestamptz,
    attention_resolved_by uuid references users(id),
    created_at          timestamptz not null default now(),
    updated_at          timestamptz not null default now(),
    version             bigint not null default 0
);
create unique index wellness_checkins_slot_uq on wellness_checkins (elderly_profile_id, scheduled_for);
create index wellness_checkins_state_idx on wellness_checkins (state, scheduled_for);
create index wellness_checkins_attention_idx on wellness_checkins (scheduled_for) where needs_attention and attention_resolved_at is null;

create table call_attempts (
    id                uuid primary key,
    checkin_id        uuid not null references wellness_checkins(id),
    attempt_number    int not null check (attempt_number >= 1),
    provider          text not null,
    provider_call_id  text,
    requested_at      timestamptz,
    answered_at       timestamptz,
    ended_at          timestamptz,
    duration_seconds  int,
    outcome           text check (outcome in ('ANSWERED_ENGAGED','NO_RESPONSE','NO_ANSWER','BUSY','REJECTED',
                          'SWITCHED_OFF','NETWORK_FAILURE','INVALID_NUMBER','VOICEMAIL','PROVIDER_ERROR','UNKNOWN')),
    raw_status        text,
    expected_by       timestamptz,
    created_at        timestamptz not null default now(),
    updated_at        timestamptz not null default now()
);
create unique index call_attempts_number_uq on call_attempts (checkin_id, attempt_number);
create unique index call_attempts_provider_uq on call_attempts (provider, provider_call_id) where provider_call_id is not null;

create table provider_webhook_events (
    id                 uuid primary key,
    provider           text not null,
    provider_event_id  text not null,
    event_type         text not null,
    payload            jsonb not null,
    received_at        timestamptz not null default now(),
    processed_at       timestamptz,
    processing_error   text
);
create unique index provider_webhook_events_uq on provider_webhook_events (provider, provider_event_id);

create table call_sessions (
    id                    uuid primary key,
    call_attempt_id       uuid not null unique references call_attempts(id),
    mode                  text not null check (mode in ('AI_AGENT','IVR_FALLBACK','HUMAN')),
    dialogue_engine       text not null,
    language              text not null,
    state                 jsonb not null default '{}'::jsonb,
    transcript            jsonb,
    transcript_expires_at timestamptz,
    distress_detected     boolean not null default false,
    distress_phrases      text[] not null default '{}',
    summary_text          text,
    wellbeing             text check (wellbeing in ('GOOD','OK','POOR','UNKNOWN')),
    help_requested        boolean not null default false,
    medicines_confirmed   text check (medicines_confirmed in ('TAKEN_CONFIRMED','NOT_TAKEN','UNSURE','UNABLE_TO_CONFIRM')),
    concerns              text[] not null default '{}',
    ended_at              timestamptz,
    created_at            timestamptz not null default now(),
    updated_at            timestamptz not null default now()
);
