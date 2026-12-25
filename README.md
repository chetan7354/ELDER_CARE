# CareCircle — elderly care & emergency assistance platform (working name)

A care-coordination platform for seniors who live alone: scheduled AI voice check-ins, medication
confirmations, a missed-call safety escalation engine, family notifications, verified local
responders, and a human operations team behind it all.

> **Status:** in development, with a public test site. Built and tested: sign-in and roles, senior
> profiles, consent and audit, scheduled check-ins with retries, medicine tracking, safety alerts,
> the family dashboard, nearest-responder dispatch and one-tap emergency booking.
> Check-in calls run on a phone simulator with a scripted conversation, so nothing here calls a real
> phone yet, and no real hospital or ambulance service is connected. Next: real calling, then
> SMS, WhatsApp and push alerts. See [DEVELOPMENT_STATUS.md](DEVELOPMENT_STATUS.md).

## Read first
| Doc | What's in it |
| --- | --- |
| [docs/PRD.md](docs/PRD.md) | Product requirements, challenged assumptions, feature breakdown, user journeys, safety status model |
| [ARCHITECTURE.md](ARCHITECTURE.md) | System shape, modules, escalation engine, voice pipeline, failure modes |
| [DATABASE_SCHEMA.md](DATABASE_SCHEMA.md) | Full schema design (built and planned), retention |
| [SECURITY.md](SECURITY.md) | Threat model, controls, DPDP notes |
| [docs/IMPLEMENTATION_PLAN.md](docs/IMPLEMENTATION_PLAN.md) | Phases & exit criteria, risks, external integrations & credentials |
| [API_DOCUMENTATION.md](API_DOCUMENTATION.md) | REST endpoints |
| [ENVIRONMENT_VARIABLES.md](ENVIRONMENT_VARIABLES.md) | Configuration |
| [TESTING.md](TESTING.md) | How to run tests, what is covered |
| [DEPLOYMENT.md](DEPLOYMENT.md) | Deployment & backups plan |

## Repository layout
```
backend/    Spring Boot 4 (Java 21) API — modular monolith
frontend/   Next.js 16 web app (family and care-operations areas) — see frontend/README.md
docs/       PRD and implementation plan
```

## Run locally
Requirements: Java 21, Maven 3.9+, PostgreSQL 16 (or Docker).

```bash
# Option A: docker compose (postgres + api + web), see the step-by-step section below
cp .env.example .env   # fill in POSTGRES_PASSWORD and APP_SECURITY_JWT_SECRET
docker compose up --build

# Option B: your own Postgres
createdb eldercare
cd backend
DATABASE_URL=jdbc:postgresql://localhost:5432/eldercare \
DATABASE_USERNAME=eldercare DATABASE_PASSWORD=... \
APP_SECURITY_JWT_SECRET="$(openssl rand -base64 48)" \
mvn spring-boot:run
```
Health: `GET http://localhost:8080/actuator/health`.

Web app (in another terminal):
```bash
cd frontend && cp .env.example .env.local && npm install && npm run dev   # http://localhost:3000
```

To create the first administrator, set `APP_BOOTSTRAP_ADMIN_EMAIL` and `APP_BOOTSTRAP_ADMIN_PASSWORD`
for one boot, then remove them.

## See it running on your own computer (free, about 10 minutes the first time)
1. Install **Docker Desktop** (Windows / Mac) from docker.com and open it once so it is running.
2. Download this repository: on GitHub press **Code → Download ZIP** and unzip it (or `git clone` it).
3. In the unzipped folder, make a copy of `.env.example` named `.env`. You can change the admin password inside it if you like.
4. Open a terminal in that folder (Windows: right-click the folder → *Open in Terminal*) and run:
   ```bash
   docker compose up --build
   ```
   The first run downloads and builds everything, which takes a few minutes. Wait until the logs stop scrolling.
5. Open **http://localhost:3000** in Chrome.
6. To stop: press `Ctrl+C` in the terminal. Run `docker compose up` again later; your test data is kept.
   To wipe all test data: `docker compose down -v`.

Admin login: the `APP_BOOTSTRAP_ADMIN_EMAIL` / `APP_BOOTSTRAP_ADMIN_PASSWORD` from your `.env`
(default `admin@care.local` / `Pick-A-Local-Pass-42`).

## Free online test site

A public test copy that redeploys on every merge to `main` (Render + Supabase + Vercel, all free). Setup steps and limits: [DEPLOYMENT.md](DEPLOYMENT.md#free-online-test-site-render--supabase--vercel).

## Try it for free (no vendor accounts needed)
Everything runs locally with a **phone simulator** instead of a real phone line. No calls, SMS or
paid APIs are used, and every simulated result is labelled as such.

1. Start the app (Docker steps above, or the manual setup).
2. In the web app, register as a family member and add a parent.
3. Sign in as the admin in another browser (or a private window). Open the parent under **Care operations** and record their consent for scheduled calls.
4. Open **Phone simulator (test mode)**, pick the parent and press **Ring the phone**. You play the parent:
   - choose *Answer*, *Don't answer*, *Busy*, *Phone switched off* and so on;
   - after answering, type replies (e.g. `theek hoon`, `haan dawai le li`) or press **🎤 Speak** to talk (Chrome/Edge; Hindi recognition works best in Chrome). Tick *Speak AI replies aloud* to hear the AI;
   - add a medicine on the parent's page first (e.g. said as "BP ki goli") and the AI will ask about it by name;
   - try `main gir gaya` to see a possible emergency flagged instantly;
   - after a missed call, press **Skip the wait: retry now** instead of waiting 10 minutes;
   - **Simulate a provider outage** to see that nothing is reported as a success when calls can't be placed.
5. Back in the family browser, the parent's page shows each check-in's real outcome.

## Principles we hold ourselves to
- A successful API response is not a completed real-world action.
- No "safe" status without positive, timestamped evidence.
- The senior, not the paying family member, owns consent.
- Mocks are labelled as mocks; no fake call results, locations, or availability.
