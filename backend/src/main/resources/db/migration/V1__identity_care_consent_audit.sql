-- Phase 2: identity, care core, consent, audit.
-- Emails are stored lower-cased by the application; uniqueness is enforced on lower(email).

create table users (
    id                  uuid primary key,
    email               text,
    phone_e164          text,
    password_hash       text,
    full_name           text not null check (length(trim(full_name)) between 1 and 200),
    role                text not null check (role in ('FAMILY','SENIOR','RESPONDER','OPS_AGENT','ADMIN')),
    staff_permissions   text[] not null default '{}',
    status              text not null default 'ACTIVE' check (status in ('ACTIVE','SUSPENDED')),
    preferred_language  text not null default 'en' check (preferred_language in ('en','hi')),
    failed_login_count  int not null default 0,
    locked_until        timestamptz,
    last_login_at       timestamptz,
    deleted_at          timestamptz,
    created_at          timestamptz not null default now(),
    updated_at          timestamptz not null default now(),
    version             bigint not null default 0,
    constraint users_contact_present check (email is not null or phone_e164 is not null),
    constraint users_phone_format check (phone_e164 is null or phone_e164 ~ '^\+[1-9][0-9]{7,14}$')
);
create unique index users_email_uq on users (lower(email)) where email is not null and deleted_at is null;
create unique index users_phone_uq on users (phone_e164) where phone_e164 is not null and deleted_at is null;

create table refresh_tokens (
    id           uuid primary key,
    user_id      uuid not null references users(id),
    token_hash   text not null unique,
    family_id    uuid not null,
    expires_at   timestamptz not null,
    revoked_at   timestamptz,
    replaced_by  uuid,
    created_ip   text,
    user_agent   text,
    created_at   timestamptz not null default now(),
    updated_at   timestamptz not null default now()
);
create index refresh_tokens_user_idx on refresh_tokens (user_id);
create index refresh_tokens_family_idx on refresh_tokens (family_id);

create table elderly_profiles (
    id                  uuid primary key,
    full_name           text not null check (length(trim(full_name)) between 1 and 200),
    preferred_name      text not null check (length(trim(preferred_name)) between 1 and 100),
    honorific           text,
    date_of_birth       date,
    gender              text check (gender in ('FEMALE','MALE','OTHER','UNDISCLOSED')),
    phone_e164          text not null check (phone_e164 ~ '^\+[1-9][0-9]{7,14}$'),
    alt_phone_e164      text check (alt_phone_e164 is null or alt_phone_e164 ~ '^\+[1-9][0-9]{7,14}$'),
    preferred_language  text not null check (preferred_language in ('hi','en','hinglish')),
    timezone            text not null default 'Asia/Kolkata',
    address_line1       text not null,
    address_line2       text,
    locality            text,
    city                text not null,
    state               text not null,
    postal_code         text not null check (postal_code ~ '^[0-9]{6}$'),
    latitude            numeric(9,6),
    longitude           numeric(9,6),
    access_notes        text,
    risk_tier           text not null default 'STANDARD' check (risk_tier in ('STANDARD','HIGH')),
    status              text not null default 'PENDING_CONSENT'
                        check (status in ('PENDING_CONSENT','ACTIVE','PAUSED','INACTIVE')),
    user_id             uuid references users(id),
    created_by          uuid not null references users(id),
    deleted_at          timestamptz,
    created_at          timestamptz not null default now(),
    updated_at          timestamptz not null default now(),
    version             bigint not null default 0
);
create unique index elderly_profiles_phone_uq on elderly_profiles (phone_e164) where deleted_at is null;
create index elderly_profiles_status_idx on elderly_profiles (status) where deleted_at is null;

create table family_relationships (
    id                      uuid primary key,
    elderly_profile_id      uuid not null references elderly_profiles(id),
    user_id                 uuid not null references users(id),
    relationship            text not null check (relationship in
                            ('SON','DAUGHTER','SPOUSE','SIBLING','GRANDCHILD','RELATIVE','FRIEND','NEIGHBOUR','GUARDIAN','OTHER')),
    is_primary              boolean not null default false,
    can_view_health         boolean not null default false,
    can_manage_medications  boolean not null default false,
    can_manage_schedule     boolean not null default false,
    can_manage_family       boolean not null default false,
    receives_alerts         boolean not null default true,
    alert_priority          int not null default 100,
    status                  text not null default 'ACTIVE' check (status in ('ACTIVE','REMOVED')),
    created_at              timestamptz not null default now(),
    updated_at              timestamptz not null default now(),
    version                 bigint not null default 0
);
create unique index family_rel_active_uq on family_relationships (elderly_profile_id, user_id) where status = 'ACTIVE';
create unique index family_rel_primary_uq on family_relationships (elderly_profile_id) where is_primary and status = 'ACTIVE';
create index family_rel_user_idx on family_relationships (user_id) where status = 'ACTIVE';

create table family_invitations (
    id                      uuid primary key,
    elderly_profile_id      uuid not null references elderly_profiles(id),
    invited_by              uuid not null references users(id),
    email                   text,
    phone_e164              text,
    relationship            text not null,
    can_view_health         boolean not null default false,
    can_manage_medications  boolean not null default false,
    can_manage_schedule     boolean not null default false,
    can_manage_family       boolean not null default false,
    receives_alerts         boolean not null default true,
    token_hash              text not null unique,
    expires_at              timestamptz not null,
    accepted_at             timestamptz,
    accepted_by             uuid references users(id),
    revoked_at              timestamptz,
    created_at              timestamptz not null default now(),
    updated_at              timestamptz not null default now(),
    constraint invitation_contact_present check (email is not null or phone_e164 is not null)
);
create index family_invitations_senior_idx on family_invitations (elderly_profile_id);

create table emergency_contacts (
    id                        uuid primary key,
    elderly_profile_id        uuid not null references elderly_profiles(id),
    name                      text not null,
    phone_e164                text not null check (phone_e164 ~ '^\+[1-9][0-9]{7,14}$'),
    relationship              text not null,
    is_trusted_local_contact  boolean not null default false,
    has_key_access            boolean not null default false,
    priority                  int not null default 100,
    notes                     text,
    consent_obtained_at       timestamptz,
    deleted_at                timestamptz,
    created_by                uuid not null references users(id),
    created_at                timestamptz not null default now(),
    updated_at                timestamptz not null default now()
);
create index emergency_contacts_senior_idx on emergency_contacts (elderly_profile_id) where deleted_at is null;

create table health_profiles (
    elderly_profile_id     uuid primary key references elderly_profiles(id),
    conditions_summary     text,
    mobility_notes         text,
    allergies_notes        text,
    primary_doctor_name    text,
    primary_doctor_phone   text,
    blood_group            text check (blood_group is null or blood_group in ('A+','A-','B+','B-','AB+','AB-','O+','O-')),
    updated_by             uuid not null references users(id),
    created_at             timestamptz not null default now(),
    updated_at             timestamptz not null default now(),
    version                bigint not null default 0
);

create table consent_records (
    id                  uuid primary key,
    elderly_profile_id  uuid not null references elderly_profiles(id),
    purpose             text not null check (purpose in
                        ('SCHEDULED_CALLS','CALL_RECORDING','HEALTH_DATA','FAMILY_SHARING','RESPONDER_VISITS','MARKETING')),
    status              text not null check (status in ('GRANTED','WITHDRAWN','DENIED')),
    granted_by_type     text not null check (granted_by_type in ('SENIOR','LEGAL_GUARDIAN')),
    method              text not null check (method in ('VERBAL_CALL','WRITTEN','APP')),
    evidence_ref        text,
    script_version      text,
    guardian_name       text,
    notes               text,
    recorded_by         uuid not null references users(id),
    recorded_at         timestamptz not null default now(),
    created_at          timestamptz not null default now(),
    constraint consent_guardian_named check (granted_by_type <> 'LEGAL_GUARDIAN' or guardian_name is not null),
    constraint consent_evidence_present check (method = 'APP' or evidence_ref is not null)
);
create index consent_records_lookup_idx on consent_records (elderly_profile_id, purpose, recorded_at desc);

create table audit_logs (
    id                  bigserial primary key,
    occurred_at         timestamptz not null default now(),
    actor_user_id       uuid,
    actor_type          text not null check (actor_type in ('USER','SYSTEM','PROVIDER','ANONYMOUS')),
    action              text not null,
    entity_type         text not null,
    entity_id           text,
    elderly_profile_id  uuid,
    purpose             text,
    ip                  text,
    request_id          text,
    details             jsonb not null default '{}'::jsonb
);
create index audit_logs_entity_idx on audit_logs (entity_type, entity_id);
create index audit_logs_senior_idx on audit_logs (elderly_profile_id, occurred_at desc);
create index audit_logs_actor_idx on audit_logs (actor_user_id, occurred_at desc);
