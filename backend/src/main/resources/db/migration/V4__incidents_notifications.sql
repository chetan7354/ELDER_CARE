-- Phase 4a: incidents (welfare follow-ups and possible emergencies) and family notifications.

create sequence incident_ref_seq;

create table incidents (
    id                   uuid primary key,
    reference            text not null unique,           -- human-friendly, e.g. INC-000123
    elderly_profile_id   uuid not null references elderly_profiles(id),
    category             text not null check (category in (
                           'EXPLICIT_HELP_REQUEST','REPORTED_FALL','SEVERE_DISCOMFORT','UNUSUAL_DISTRESS',
                           'REPEATED_UNANSWERED','FAMILY_REQUESTED_VISIT','MEDICAL_ESCALATION')),
    priority             text not null check (priority in ('CRITICAL','HIGH','MEDIUM','LOW')),
    status               text not null default 'OPEN' check (status in ('OPEN','ESCALATED','RESOLVED')),
    trigger_source       text not null check (trigger_source in ('AI_CALL','CHECKIN_ENGINE','FAMILY','STAFF')),
    checkin_id           uuid references wellness_checkins(id),
    detail               text check (length(detail) <= 1000),   -- may contain health words: shown only with health access
    assigned_to          uuid references users(id),
    family_response      text check (family_response in ('CONTACTED_SAFE','REQUEST_CALL_AGAIN','REQUEST_VISIT','ESCALATE_EMERGENCY')),
    family_response_by   uuid references users(id),
    family_response_at   timestamptz,
    escalate_at          timestamptz,                           -- escalate to the care team if no family response by then
    escalated_at         timestamptz,
    resolved_at          timestamptz,
    resolved_by          uuid references users(id),
    resolution_outcome   text check (resolution_outcome in (
                           'SAFE_CONFIRMED_BY_FAMILY','SAFE_CONFIRMED_BY_STAFF','HELP_ARRANGED',
                           'EMERGENCY_SERVICES_INVOLVED','FALSE_ALARM','OTHER')),
    resolution_note      text check (length(resolution_note) <= 1000),
    created_at           timestamptz not null default now(),
    updated_at           timestamptz not null default now(),
    version              bigint not null default 0,
    constraint incidents_resolution check ((status = 'RESOLVED') = (resolved_at is not null and resolution_outcome is not null))
);
-- Duplicate prevention: at most one unresolved incident per senior per category.
create unique index incidents_one_open_uq on incidents (elderly_profile_id, category) where status <> 'RESOLVED';
create index incidents_open_idx on incidents (status, priority, created_at) where status <> 'RESOLVED';
create index incidents_senior_idx on incidents (elderly_profile_id, created_at desc);

-- Append-only timeline.
create table incident_events (
    id           uuid primary key,
    incident_id  uuid not null references incidents(id),
    at           timestamptz not null default now(),
    actor_type   text not null check (actor_type in ('SYSTEM','USER')),
    actor_user_id uuid references users(id),
    type         text not null check (length(type) <= 60),
    note         text check (length(note) <= 1000)
);
create index incident_events_incident_idx on incident_events (incident_id, at);

create table notifications (
    id                 uuid primary key,
    recipient_user_id  uuid not null references users(id),
    elderly_profile_id uuid references elderly_profiles(id),
    incident_id        uuid references incidents(id),
    kind               text not null check (length(kind) <= 60),
    channel            text not null check (channel in ('IN_APP','EMAIL')),
    title              text not null check (length(title) <= 200),
    body               text not null check (length(body) <= 2000),
    -- SENT means the provider accepted it (for IN_APP: stored in the inbox). It never means "read" or "acted on".
    status             text not null default 'PENDING' check (status in ('PENDING','SENT','FAILED','NOT_CONFIGURED')),
    attempts           int not null default 0,
    last_error         text check (length(last_error) <= 500),
    created_at         timestamptz not null default now(),
    sent_at            timestamptz,
    read_at            timestamptz
);
create unique index notifications_once_uq on notifications (incident_id, recipient_user_id, channel, kind) where incident_id is not null;
create index notifications_inbox_idx on notifications (recipient_user_id, created_at desc) where channel = 'IN_APP';
