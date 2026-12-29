-- BreakFree: a person's own habits, small tasks, focus sessions and screen-time notes. Like mood check-ins,
-- it is about the account holder, only they can read it, and everything hangs on their agreement:
-- withdrawing deletes that row and all of this with it. "day" is always the India calendar day.

create table breakfree_consents (
    user_id         uuid primary key references users(id),
    notice_version  text not null check (length(notice_version) between 1 and 20),
    adult_confirmed boolean not null check (adult_confirmed),
    granted_at      timestamptz not null
);

create table habits (
    id         uuid primary key,
    user_id    uuid not null references breakfree_consents(user_id) on delete cascade,
    name       text not null check (length(name) between 1 and 60),
    created_at timestamptz not null
);
create index habits_user_idx on habits (user_id, created_at);

create table habit_days (
    habit_id uuid not null references habits(id) on delete cascade,
    day      date not null,
    primary key (habit_id, day)
);

create table small_tasks (
    id         uuid primary key,
    user_id    uuid not null references breakfree_consents(user_id) on delete cascade,
    day        date not null,
    title      text not null check (length(title) between 1 and 120),
    done_day   date,
    created_at timestamptz not null
);
create index small_tasks_user_day_idx on small_tasks (user_id, day);

create table focus_sessions (
    id         uuid primary key,
    user_id    uuid not null references breakfree_consents(user_id) on delete cascade,
    day        date not null,
    minutes    int not null check (minutes between 5 and 60),
    created_at timestamptz not null
);
create index focus_sessions_user_day_idx on focus_sessions (user_id, day);

-- Reels are part of the social media minutes, never on top of them.
create table screen_goals (
    user_id        uuid primary key references breakfree_consents(user_id) on delete cascade,
    social_minutes int not null check (social_minutes between 0 and 1440),
    reels_minutes  int check (reels_minutes between 0 and social_minutes)
);

create table screen_days (
    user_id        uuid not null references breakfree_consents(user_id) on delete cascade,
    day            date not null,
    social_minutes int not null check (social_minutes between 0 and 1440),
    reels_minutes  int check (reels_minutes between 0 and social_minutes),
    primary key (user_id, day)
);
