# Deployment

Status: **plan**. Nothing is deployed. Local dev uses `docker-compose.yml`.

## Target (proposed)
- Region: AWS `ap-south-1` (Mumbai) — personal and health data stay in India.
- API: container on ECS Fargate (≥ 2 tasks across AZs once the rate limiter moves to Redis and the job runner is in place; 1 task until then).
- DB: RDS PostgreSQL 16, Multi-AZ, storage encryption with KMS, `sslmode=require`.
- Web: Next.js on a container or Vercel (India edge) — decision in Phase 2 UI.
- Secrets: AWS Secrets Manager → task environment.
- Edge: ALB with TLS 1.2+, HSTS, AWS WAF (rate rules on `/api/v1/auth/*`).
- Observability: CloudWatch logs (JSON), Prometheus/Grafana or CloudWatch metrics, Sentry, external heartbeat monitor (Phase 4).

## Free online test site (Render + Supabase + Vercel)

A public test copy that rebuilds itself every time `main` changes. **For testing only**: simulated
calls, free tiers with no uptime guarantee, and a banner on every page asking visitors not to enter real
health information. Free-tier limits below were checked on 2026-12-23; re-check before relying on them.

| Piece | Host (free) | Why this one | Limits that matter |
|---|---|---|---|
| Database | Supabase Free, Singapore | Always on; no monthly compute-hour cap | 500 MB; project pauses after 7 days with no activity |
| API (`backend/`) | Render Free web service, Singapore, from `render.yaml` | Runs our Docker image, auto-deploys `main` | 512 MB RAM; **sleeps after 15 min without HTTP traffic**; 750 instance-hours/month per workspace |
| Website (`frontend/`) | Vercel Hobby, region `sin1` | Native Next.js, auto-deploys `main` | Hobby is for non-commercial use: move to a paid plan before charging customers |
| Keep-awake ping | `pg_cron` job in the Supabase database every 5 min (main); GitHub Actions `keep-awake.yml` and optionally UptimeRobot as backups | Stops the API from sleeping | GitHub ran its schedule only ~3 times a day on this repo, so it is a backup only |

Why not Neon for the database: its free plan has 100 compute-hours/month and the job runner checks the
database every second, so the database would never scale to zero and the hours would run out mid-month.

**Timers and sleeping.** Check-in calls, retries and the 20-minute family deadline are rows in the `jobs`
table, so nothing is lost if the API sleeps, but they run late (when it wakes). The 5-minute ping to
`/actuator/health/liveness` keeps it awake; one always-on service uses about 744 of the 750 free hours.
The ping does not touch the database.

**Secrets.** `APP_PUBLIC_DEPLOYMENT=true` makes the API refuse to start with any password or secret that
is printed in this repo (`PublicDeploymentGuard`). Render generates `APP_SECURITY_JWT_SECRET`. The admin
password and `BFF_PROXY_KEY` are typed only into the hosts' dashboards.

**Per-visitor rate limiting.** The website calls the API from its own server, so the API would otherwise
see one IP for everybody. With the same random value in `BFF_PROXY_KEY` (Vercel) and
`APP_SECURITY_BFF_PROXY_KEY` (Render), the website passes each visitor's IP and the API trusts it only
when the key matches (`TrustedProxyClientIpFilter`).

### Steps (one-time, about 30 minutes)

1. **Supabase**: sign in with GitHub → New project → region *Southeast Asia (Singapore)* → set a database
   password → Create. Then *Connect* → **Session pooler** → copy the `postgresql://…` string and put your
   database password in place of `[YOUR-PASSWORD]`. (Session pooler, not Direct: Render has no IPv6.)
2. **Make a proxy key**: any 40+ random characters (e.g. from a password manager). You need it twice.
3. **Render**: sign in with GitHub → New → **Blueprint** → choose this repo → it reads `render.yaml` and asks for:
   `DATABASE_URL` (step 1), `APP_SECURITY_BFF_PROXY_KEY` (step 2), `APP_BOOTSTRAP_ADMIN_EMAIL`,
   `APP_BOOTSTRAP_ADMIN_PASSWORD` (your own, 10+ characters), `APP_NOTIFICATIONS_WEB_BASE_URL` (fill after
   step 4; anything for now). Apply. First build takes ~10 min. Note the URL, e.g. `https://carecircle-api.onrender.com`.
4. **Vercel**: sign in with GitHub → Add New → Project → import this repo → **Root Directory: `frontend`** →
   Environment Variables: `BACKEND_URL` = Render URL from step 3, `BFF_PROXY_KEY` = step 2,
   `NEXT_PUBLIC_TEST_SITE` = `true` → Deploy. Put the resulting `https://….vercel.app` into Render's
   `APP_NOTIFICATIONS_WEB_BASE_URL`.
5. **Keep-awake from Supabase** (the database never sleeps, so it pings the API): Supabase → SQL Editor → run
   ```sql
   create extension if not exists pg_cron;
   create extension if not exists pg_net;
   select cron.schedule('keep-render-awake', '*/5 * * * *',
     $$select net.http_get('https://<render-url>/actuator/health/liveness')$$);
   ```
   Check it works: `select status_code, created from net._http_response order by created desc limit 5;`
   To stop it: `select cron.unschedule('keep-render-awake');`
   (Optional backup) **UptimeRobot**: New monitor → HTTP(s) → URL `https://<render-url>/actuator/health/liveness` → every 5 minutes.
6. Open the Vercel URL and sign in with the admin email/password from step 3.

### Turn on email (password reset + family alerts) — free

Render's free plan **blocks outbound SMTP** (ports 25/465/587, since Sept 2025), so Gmail SMTP times out there.
Use Brevo, which sends over HTTPS:

1. Sign up at brevo.com (free plan, no card).
2. **Senders, domains & dedicated IPs → Senders → Add a sender**: your email address. Click the link Brevo emails you to verify it.
3. **SMTP & API → API keys → Generate a new API key** (name it CareCircle) and copy it.
4. Render → carecircle-api → Environment: add `BREVO_API_KEY` = that key, and set `APP_NOTIFICATIONS_EMAIL_FROM` = the sender you verified. Save.
5. The SMTP_* variables can stay or be deleted; Brevo is used whenever `BREVO_API_KEY` is set.

If an email still doesn't arrive, Render → Logs shows `Password reset email failed: Brevo rejected the email: HTTP …` with Brevo's reason (for example an unverified sender).

After this, every merge to `main` redeploys both automatically.

## Database roles
- `eldercare_owner` runs Flyway migrations (CI/CD step or app start with a separate datasource).
- `eldercare_app` used by the API: DML only; `REVOKE UPDATE, DELETE ON audit_logs, consent_records FROM eldercare_app` (append-only tables).

## Backups & restore
- RDS automated backups with PITR, retention 14 days (prod), daily snapshot copied to a second region (encrypted).
- **Restore drill quarterly**: restore to a scratch instance, run migrations check + smoke tests, record time-to-restore in this file.
- Nightly encrypted export of the "at-risk list" (active seniors, phones, family contacts) to a separate account for the manual-calling runbook if the platform is down.

## Release process
1. PR → CI (tests) → review → merge to `main`.
2. Build image, tag with git SHA, push to ECR.
3. Run Flyway migrations (backwards-compatible only; expand → migrate → contract).
4. Rolling deploy; health checks on `/actuator/health/readiness`.
5. Rollback = previous image tag (migrations are forward-compatible).

## Production readiness gates (Phase 7)
MFA for staff, column encryption for health data, DPIA, load test, DR drill, pen test, on-call rota, incident runbooks, legal review of consent scripts and terms.
