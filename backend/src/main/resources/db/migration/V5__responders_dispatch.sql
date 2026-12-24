-- Phase 5a: verified local responders and nearest-responder dispatch.

create table responders (
    id                    uuid primary key,
    user_id               uuid not null unique references users(id),
    phone_e164            text not null check (phone_e164 ~ '^\+[1-9][0-9]{7,14}$'),
    city                  text not null check (length(trim(city)) between 1 and 100),
    -- Only VERIFIED responders are ever offered a visit. Verification is done by a person with
    -- RESPONDER_VERIFY, after checking identity documents outside this system.
    verification_status   text not null default 'PENDING'
                          check (verification_status in ('PENDING','VERIFIED','SUSPENDED','REJECTED')),
    verification_note     text check (length(verification_note) <= 1000),
    verified_by           uuid references users(id),
    verified_at           timestamptz,
    service_radius_km     numeric(4,1) not null default 5 check (service_radius_km between 0.5 and 25),
    -- Set by the responder themselves; never inferred.
    available             boolean not null default false,
    latitude              numeric(9,6) check (latitude between -90 and 90),
    longitude             numeric(9,6) check (longitude between -180 and 180),
    geohash               text check (geohash ~ '^[0-9b-hjkmnp-z]{8}$'),
    location_accuracy_m   int check (location_accuracy_m between 0 and 100000),
    location_updated_at   timestamptz,
    created_at            timestamptz not null default now(),
    updated_at            timestamptz not null default now(),
    version               bigint not null default 0,
    constraint responders_location_all_or_none check (
        (latitude is null) = (longitude is null) and (latitude is null) = (geohash is null)
        and (latitude is null) = (location_updated_at is null))
);
-- Spatial lookup: "whose geohash starts with one of these 9 cells?" at the precision chosen for the
-- search radius. One small partial index per usable precision; only dispatchable rows are indexed.
create index responders_gh3_idx on responders (left(geohash, 3)) where verification_status = 'VERIFIED' and available;
create index responders_gh4_idx on responders (left(geohash, 4)) where verification_status = 'VERIFIED' and available;
create index responders_gh5_idx on responders (left(geohash, 5)) where verification_status = 'VERIFIED' and available;
create index responders_gh6_idx on responders (left(geohash, 6)) where verification_status = 'VERIFIED' and available;
create index responders_review_idx on responders (verification_status, created_at);

-- One row per offer to one responder for one incident. Also the visit record once accepted.
create table responder_assignments (
    id              uuid primary key,
    incident_id     uuid not null references incidents(id),
    responder_id    uuid not null references responders(id),
    wave            int not null check (wave >= 1),
    rank            int not null check (rank >= 1),
    distance_m      int not null check (distance_m >= 0),
    status          text not null check (status in ('OFFERED','ACCEPTED','ARRIVED','COMPLETED','DECLINED','EXPIRED','CANCELLED','WITHDRAWN')),
    offered_at      timestamptz not null,
    expires_at      timestamptz not null,
    responded_at    timestamptz,
    arrived_at      timestamptz,
    completed_at    timestamptz,
    outcome         text check (outcome in ('SAFE_AND_WELL','NEEDS_HELP','EMERGENCY_SERVICES_CALLED','NO_ANSWER_AT_DOOR','WRONG_ADDRESS')),
    outcome_note    text check (length(outcome_note) <= 1000),
    reason          text check (length(reason) <= 300),     -- why declined / withdrawn
    version         bigint not null default 0,
    constraint ra_never_offered_twice unique (incident_id, responder_id),
    constraint ra_completed_has_outcome check ((status = 'COMPLETED') = (outcome is not null))
);
-- First accept wins: at most one live visit per incident, and one live visit per responder.
create unique index ra_one_live_visit_per_incident on responder_assignments (incident_id) where status in ('ACCEPTED','ARRIVED');
create unique index ra_one_live_visit_per_responder on responder_assignments (responder_id) where status in ('ACCEPTED','ARRIVED');
create index ra_incident_idx on responder_assignments (incident_id, wave, rank);
create index ra_responder_idx on responder_assignments (responder_id, offered_at desc);

alter table incidents add column dispatch_status text not null default 'NOT_STARTED'
    check (dispatch_status in ('NOT_STARTED','NOT_ALLOWED','NO_LOCATION','SEARCHING','OFFERED','ASSIGNED','ON_SITE',
                               'DONE','NO_RESPONDER','ADDRESS_PROBLEM'));
alter table incidents add column dispatch_wave int not null default 0;

alter table incidents drop constraint incidents_resolution_outcome_check;
alter table incidents add constraint incidents_resolution_outcome_check check (resolution_outcome in (
    'SAFE_CONFIRMED_BY_FAMILY','SAFE_CONFIRMED_BY_STAFF','SAFE_CONFIRMED_BY_RESPONDER','HELP_ARRANGED',
    'EMERGENCY_SERVICES_INVOLVED','FALSE_ALARM','OTHER'));
