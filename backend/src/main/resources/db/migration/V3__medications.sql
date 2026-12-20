-- Phase 3b: medication reminders and confirmation.
-- Dosage and instructions are free text exactly as entered by an authorised family member or staff,
-- copied from the prescription. The system never computes, changes or recommends doses.

create table medications (
    id                  uuid primary key,
    elderly_profile_id  uuid not null references elderly_profiles(id),
    name                text not null check (length(name) between 1 and 120),
    spoken_name         text check (length(spoken_name) <= 120),   -- how the AI says it, e.g. "BP ki goli"
    dosage_text         text check (length(dosage_text) <= 200),
    instructions        text check (length(instructions) <= 500),
    prescriber_name     text check (length(prescriber_name) <= 120),
    prescriber_phone    text check (length(prescriber_phone) <= 20),
    slots               text[] not null,
    start_date          date not null,
    end_date            date,
    status              text not null default 'ACTIVE' check (status in ('ACTIVE','STOPPED')),
    stopped_reason      text check (length(stopped_reason) <= 300),
    created_by          uuid not null references users(id),
    updated_by          uuid references users(id),
    created_at          timestamptz not null default now(),
    updated_at          timestamptz not null default now(),
    version             bigint not null default 0,
    deleted_at          timestamptz,
    constraint medications_slots check (slots <@ array['MORNING','AFTERNOON','EVENING']::text[] and cardinality(slots) > 0),
    constraint medications_dates check (end_date is null or end_date >= start_date)
);
create index medications_senior_idx on medications (elderly_profile_id) where deleted_at is null;

-- One row per medicine per slot per day, written when the check-in for that slot ends
-- (or by a family member / staff). Absence of a row never means "taken".
create table medication_logs (
    id                  uuid primary key,
    medication_id       uuid not null references medications(id),
    elderly_profile_id  uuid not null references elderly_profiles(id),
    checkin_id          uuid references wellness_checkins(id),
    dose_date           date not null,           -- Asia/Kolkata calendar date
    slot                text not null check (slot in ('MORNING','AFTERNOON','EVENING')),
    status              text not null check (status in
                          ('TAKEN_CONFIRMED','NOT_TAKEN','UNSURE','SKIPPED_PER_DOCTOR','UNABLE_TO_CONFIRM')),
    source              text not null check (source in ('AI_CALL','FAMILY','STAFF','SYSTEM')),
    recorded_by         uuid references users(id),
    note                text check (length(note) <= 500),
    recorded_at         timestamptz not null default now(),
    updated_at          timestamptz not null default now()
);
create unique index medication_logs_dose_uq on medication_logs (medication_id, dose_date, slot);
create index medication_logs_senior_date_idx on medication_logs (elderly_profile_id, dose_date desc);

-- The call summary can now also record "skipped as the doctor instructed" (as reported by the senior).
alter table call_sessions drop constraint call_sessions_medicines_confirmed_check;
alter table call_sessions add constraint call_sessions_medicines_confirmed_check
    check (medicines_confirmed in ('TAKEN_CONFIRMED','NOT_TAKEN','UNSURE','SKIPPED_PER_DOCTOR','UNABLE_TO_CONFIRM'));
