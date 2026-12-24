-- Self-service "forgot password". Only a SHA-256 hash of the emailed token is stored; the token
-- itself exists only in the email. Single use, short-lived, and a new request retires older ones.
create table password_reset_tokens (
    id           uuid primary key,
    user_id      uuid not null references users(id),
    token_hash   text not null unique check (length(token_hash) = 64),
    expires_at   timestamptz not null,
    used_at      timestamptz,
    retired_at   timestamptz,
    requested_ip text check (length(requested_ip) <= 64),
    created_at   timestamptz not null default now()
);
create index prt_user_open_idx on password_reset_tokens (user_id) where used_at is null and retired_at is null;
