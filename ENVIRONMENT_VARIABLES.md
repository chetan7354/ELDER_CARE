# Environment variables

All configuration comes from the environment. Nothing secret is committed. In production, inject
from a secret manager (AWS Secrets Manager / SSM Parameter Store).

## API (built)
| Variable | Required | Default | Notes |
| --- | --- | --- | --- |
| `DATABASE_URL` | yes (prod) | `jdbc:postgresql://localhost:5432/eldercare` | Use `?sslmode=require` in production. A provider's `postgresql://user:pass@host:port/db` string can be pasted as-is; user and password are taken from it. |
| `APP_BOOTSTRAP_ADMIN_RESET_PASSWORD` | recovery only | `false` | `true` + the admin's email/password above: on the next start the existing ADMIN with that email gets that password, lockout cleared, sessions revoked, audited. Set back to `false` afterwards. Trailing line breaks in the password are ignored. |
| `APP_PUBLIC_DEPLOYMENT` | yes on any internet-facing server | `false` | `true` refuses to start with passwords/secrets printed in this repo |
| `APP_SECURITY_BFF_PROXY_KEY` | online deployments | empty | 32+ random characters, same as the web app's `BFF_PROXY_KEY`. Lets the web app pass each visitor's IP for rate limiting. |
| `JAVA_OPTS` | no | `-XX:MaxRAMPercentage=75` | JVM flags for the Docker image (see `render.yaml` for 512 MB settings) |
| `DATABASE_USERNAME` | yes | `eldercare` | App role must not own the schema in prod (see DEPLOYMENT.md) |
| `DATABASE_PASSWORD` | yes | — | Secret |
| `DATABASE_POOL_SIZE` | no | `10` | |
| `APP_SECURITY_JWT_SECRET` | **yes** | — | ≥ 32 chars; app refuses to start without it. `openssl rand -base64 48`. Rotating it signs everyone out of access tokens (refresh tokens still work). |
| `APP_SECURITY_JWT_ISSUER` | no | `carecircle-api` | |
| `APP_SECURITY_ACCESS_TOKEN_MINUTES` | no | `15` | |
| `APP_SECURITY_REFRESH_TOKEN_DAYS` | no | `30` | |
| `APP_SECURITY_MAX_FAILED_LOGINS` | no | `5` | |
| `APP_SECURITY_LOCKOUT_MINUTES` | no | `15` | |
| `APP_SECURITY_INVITATION_DAYS` | no | `7` | |
| `APP_SECURITY_REGISTRATIONS_PER_IP_PER_HOUR` | no | `10` | Sign-up abuse guard. CI raises it to 100 for the browser suite only |
| `APP_DISPATCH_MAX_RADIUS_KM` | no | `10` | Never search farther than this, whatever a responder's own radius |
| `APP_DISPATCH_OFFER_TIMEOUT_SECONDS` / `APP_DISPATCH_CRITICAL_OFFER_TIMEOUT_SECONDS` | no | `180` / `90` | How long one round of offers waits |
| `APP_DISPATCH_WAVE_SIZE` / `APP_DISPATCH_CRITICAL_WAVE_SIZE` | no | `1` / `2` | Responders asked at once per round |
| `APP_DISPATCH_MAX_WAVES` | no | `4` | Rounds before handing to the care team |
| `APP_DISPATCH_LOCATION_MAX_AGE_HOURS` | no | `12` | Older responder locations are ignored |
| `APP_DISPATCH_TRAVEL_SPEED_KMH` / `APP_DISPATCH_ARRIVAL_GRACE_MINUTES` | no | `15` / `15` | Rough arrival estimate (shown as an estimate) and when to alert the care team if nobody has arrived |
| `APP_SECURITY_CORS_ALLOWED_ORIGINS` | no | `http://localhost:3000` | Comma-separated web origins |
| `APP_BOOTSTRAP_ADMIN_EMAIL` / `APP_BOOTSTRAP_ADMIN_PASSWORD` | first boot only | empty | Creates the first ADMIN if none exists. Remove afterwards. |
| `PORT` | no | `8080` | |
| `FORWARD_HEADERS_STRATEGY` | no | `none` | Set `native` only behind a trusted load balancer so client IPs (rate limiting, audit) are correct |

| `APP_PROVIDERS_TELEPHONY` | no | `simulator` | Only `simulator` exists today (free test mode, no real calls). Refused when `SPRING_PROFILES_ACTIVE=prod`. |
| `APP_JOBS_ENABLED` | no | `true` | Background job runner on/off (off in tests) |
| `APP_JOBS_POLL_MILLIS` / `APP_JOBS_BATCH_SIZE` / `APP_JOBS_LEASE_SECONDS` | no | `1000` / `10` / `120` | |
| `APP_JOBS_WORKER_ID` | no | host name | |
| `APP_CALLS_ATTEMPT_OFFSETS_MINUTES` | no | `0,10,25,45` | Minutes after the scheduled time for each attempt; the count is the max attempts |
| `APP_CALLS_ANSWER_TIMEOUT_SECONDS` | no | `180` | No provider status by then → attempt counted as failed |
| `APP_CALLS_TRANSCRIPT_RETENTION_DAYS` | no | `90` | Expiry stamped on transcripts (purge job pending) |
| `APP_CALLS_MATERIALIZE_HOURS_AHEAD` | no | `36` | How far ahead check-ins are planned |

| `APP_SOS_PEOPLE_PER_ROUND` / `APP_SOS_HOSPITALS_PER_ROUND` | no | `3` / `1` | Emergency booking: helpers and hospitals asked at once in each round |
| `APP_SOS_ROUND_SECONDS` / `APP_SOS_SEARCH_MINUTES` | no | `30` / `10` | Wait before asking more people; when to say nobody was found |
| `APP_SOS_HOSPITAL_RADIUS_KM` / `APP_SOS_TRAVEL_SPEED_KMH` | no | `25` / `20` | How far a hospital may be; speed for the arrival estimate |
| `APP_INCIDENTS_FAMILY_RESPONSE_MINUTES` | no | `20` | Time the family has to respond to a welfare alert before the care team takes over |
| `SMTP_HOST` / `SMTP_PORT` / `SMTP_USERNAME` / `SMTP_PASSWORD` | no | empty / `587` | Optional email alerts. Free option: Gmail with an app password (`smtp.gmail.com`, 587). Empty host → emails are recorded as "not configured", never sent. |
| `SMTP_AUTH` / `SMTP_STARTTLS` | no | `true` / `true` | |
| `APP_NOTIFICATIONS_EMAIL_FROM` | with SMTP or Brevo | empty | Sender address; required for email to count as configured. With Brevo it must be a sender verified in Brevo. |
| `BREVO_API_KEY` | no | empty | Optional email over HTTPS via Brevo (free: 300 emails/day). Used instead of SMTP when set. **Needed on Render's free plan, which blocks SMTP ports 25/465/587.** |
| `APP_NOTIFICATIONS_WEB_BASE_URL` | no | `http://localhost:3000` | Reserved for links in emails |

## Web (built)
| Variable | Required | Default | Notes |
| --- | --- | --- | --- |
| `BACKEND_URL` | yes (prod) | `http://localhost:8080` | Server-side only; never sent to browsers |
| `BFF_PROXY_KEY` | online deployments | empty | Same value as the API's `APP_SECURITY_BFF_PROXY_KEY` |
| `NEXT_PUBLIC_TEST_SITE` | no | empty | `true` shows the "test version" banner on every page (set at build time) |
| `COOKIE_SECURE` | no | secure in production | Set `false` **only** to run a production build over plain `http://localhost` (docker compose on a laptop). Never on a real deployment. |

## Tests
| Variable | Default |
| --- | --- |
| `TEST_DATABASE_URL` | `jdbc:postgresql://localhost:5432/eldercare_test` |
| `TEST_DATABASE_USERNAME` / `TEST_DATABASE_PASSWORD` | `eldercare` / `eldercare` |
| `E2E_BASE_URL` | `http://localhost:3000` |
| `E2E_ADMIN_EMAIL` / `E2E_ADMIN_PASSWORD` | bootstrap admin of the API under test |
| `E2E_BROWSER_CHANNEL` | `chrome` (`chromium` in CI) |

## Planned (not read by code yet)
See the integrations table in [docs/IMPLEMENTATION_PLAN.md](docs/IMPLEMENTATION_PLAN.md) for
Exotel, STT/TTS, LLM, FCM, SMS (DLT), WhatsApp, email, maps, background verification, payments,
heartbeat monitor and Sentry variables. Each will be added here when the code reads it, together with
`APP_PROVIDERS_MODE=mock|live` (mock providers will refuse to run when `SPRING_PROFILES_ACTIVE=prod`).
