-- Phase 5b: one-tap emergency help booking (like booking a ride). Someone presses one button; nearby
-- verified people and registered hospitals are asked, the first to accept comes.

alter table responders
    add column kind text not null default 'PERSON' check (kind in ('PERSON','HOSPITAL')),
    add column organisation_name text check (length(trim(organisation_name)) between 1 and 200),
    -- Can take someone to hospital in their own vehicle. Stated by the helper themselves.
    add column has_vehicle boolean not null default false,
    add constraint responders_hospital_named check (kind <> 'HOSPITAL' or organisation_name is not null);

alter table incidents drop constraint incidents_category_check;
alter table incidents add constraint incidents_category_check check (category in (
    'EXPLICIT_HELP_REQUEST','REPORTED_FALL','SEVERE_DISCOMFORT','UNUSUAL_DISTRESS',
    'REPEATED_UNANSWERED','FAMILY_REQUESTED_VISIT','MEDICAL_ESCALATION','SOS_BUTTON'));
alter table incidents drop constraint incidents_trigger_source_check;
alter table incidents add constraint incidents_trigger_source_check check (trigger_source in (
    'AI_CALL','CHECKIN_ENGINE','FAMILY','STAFF','SENIOR_BUTTON'));

create sequence sos_ref_seq;

create table sos_requests (
    id                  uuid primary key,
    reference           text not null unique,            -- e.g. SOS-000012
    source              text not null check (source in ('SELF','FAMILY','SENIOR_BUTTON')),
    requested_by        uuid references users(id),       -- null when a senior used their no-login button
    elderly_profile_id  uuid references elderly_profiles(id),
    incident_id         uuid references incidents(id),   -- for seniors: the alert the family and care team follow
    person_name         text not null check (length(person_name) <= 200),
    contact_phone       text check (contact_phone ~ '^\+[1-9][0-9]{7,14}$'),
    need                text not null check (need in ('ANYONE','HOSPITAL_RIDE','AMBULANCE')),
    latitude            numeric(9,6) check (latitude between -90 and 90),
    longitude           numeric(9,6) check (longitude between -180 and 180),
    location_accuracy_m int check (location_accuracy_m >= 0),
    location_source     text check (location_source in ('DEVICE','HOME')),
    status              text not null check (status in ('SEARCHING','ASSIGNED','ARRIVED','TO_HOSPITAL','NO_HELPER','COMPLETED','CANCELLED')),
    -- Shown to both sides so the person can check the right helper is at the door.
    safety_code         text not null check (safety_code ~ '^[0-9]{4}$'),
    round               int not null default 0,          -- current search round; older timers do nothing
    search_until        timestamptz not null,
    hospital_name       text check (length(hospital_name) <= 200),
    outcome             text check (outcome in ('HELPED_AT_PLACE','REACHED_HOSPITAL','HANDED_TO_AMBULANCE','PERSON_NOT_FOUND','FALSE_ALARM')),
    outcome_note        text check (length(outcome_note) <= 1000),
    closed_by_staff     uuid references users(id),
    created_at          timestamptz not null,
    ended_at            timestamptz,
    constraint sos_location_all_or_none check ((latitude is null) = (longitude is null) and (latitude is null) = (location_source is null)),
    constraint sos_ended check ((status in ('COMPLETED','CANCELLED')) = (ended_at is not null)),
    constraint sos_who check (requested_by is not null or elderly_profile_id is not null)
);
-- Pressing twice never creates two emergencies for the same person.
create unique index sos_one_active_self on sos_requests (requested_by) where source = 'SELF' and ended_at is null;
create unique index sos_one_active_senior on sos_requests (elderly_profile_id) where elderly_profile_id is not null and ended_at is null;
create index sos_recent_idx on sos_requests (created_at desc);

create table sos_offers (
    id            uuid primary key,
    sos_id        uuid not null references sos_requests(id),
    responder_id  uuid not null references responders(id),
    round         int not null,
    distance_m    int not null check (distance_m >= 0),
    exclusive     boolean not null,                       -- people: one job at a time. Hospitals can run several.
    status        text not null check (status in ('OFFERED','TAKEN','DECLINED','WITHDRAWN','REPLACED','ACCEPTED','ARRIVED','TO_HOSPITAL','COMPLETED','CANCELLED')),
    offered_at    timestamptz not null,
    accepted_at   timestamptz,
    arrived_at    timestamptz,
    ended_at      timestamptz,
    unique (sos_id, responder_id)
);
create unique index sos_one_helper_per_request on sos_offers (sos_id) where status in ('ACCEPTED','ARRIVED','TO_HOSPITAL');
create unique index sos_one_job_per_person on sos_offers (responder_id) where exclusive and status in ('ACCEPTED','ARRIVED','TO_HOSPITAL');
create index sos_offers_responder_idx on sos_offers (responder_id, offered_at desc);

-- The parent's own one-tap button: a private link opened on their phone, no password. Only the hash is stored.
create table sos_buttons (
    id                  uuid primary key,
    elderly_profile_id  uuid not null references elderly_profiles(id),
    token_hash          text not null unique,
    created_by          uuid not null references users(id),
    created_at          timestamptz not null default now(),
    last_opened_at      timestamptz,
    revoked_at          timestamptz
);
create unique index sos_buttons_one_live on sos_buttons (elderly_profile_id) where revoked_at is null;
