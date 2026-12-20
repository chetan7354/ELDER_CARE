# CareCircle — elderly care & emergency assistance platform (working name)

A care-coordination platform for seniors who live alone: scheduled AI voice check-ins, medication
confirmations, a missed-call safety escalation engine, family notifications, verified local
responders, and a human operations team behind it all.

> **Status:** Phase 1 (design) and Phase 2 (auth, roles, senior profiles, family, consent, audit —
> API and web app) built and tested. Phase 3 (calling, starting with a free phone simulator) is next. Nothing here calls a real phone, sends a
> real notification, or dispatches a real person yet. See [DEVELOPMENT_STATUS.md](DEVELOPMENT_STATUS.md).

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
# Option A: docker compose (postgres + api)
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

## Principles we hold ourselves to
- A successful API response is not a completed real-world action.
- No "safe" status without positive, timestamped evidence.
- The senior, not the paying family member, owns consent.
- Mocks are labelled as mocks; no fake call results, locations, or availability.
