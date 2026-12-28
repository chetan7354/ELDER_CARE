-- A person's own wellness data. It is about the account holder, not about a parent, so it hangs on users
-- and is never reached through family access. Only the owner of the row can read it.

-- One row while a person has agreed; withdrawing deletes the row and the mood entries with it.
-- The audit log keeps the bare fact and time of both steps.
create table wellness_consents (
    user_id         uuid primary key references users(id),
    notice_version  text not null check (length(notice_version) between 1 and 20),
    adult_confirmed boolean not null check (adult_confirmed),
    granted_at      timestamptz not null
);

create table mood_entries (
    id         uuid primary key,
    user_id    uuid not null references wellness_consents(user_id) on delete cascade,
    mood       text not null check (mood in ('HAPPY','NEUTRAL','SAD','STRESSED','ANXIOUS','LONELY')),
    note       text check (length(note) <= 500),
    created_at timestamptz not null
);
create index mood_entries_user_time_idx on mood_entries (user_id, created_at desc);
