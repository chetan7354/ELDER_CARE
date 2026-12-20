# Environment variables

All configuration comes from the environment. Nothing secret is committed. In production, inject
from a secret manager (AWS Secrets Manager / SSM Parameter Store).

## API (built)
| Variable | Required | Default | Notes |
| --- | --- | --- | --- |
| `DATABASE_URL` | yes (prod) | `jdbc:postgresql://localhost:5432/eldercare` | Use `?sslmode=require` in production |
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
| `APP_SECURITY_CORS_ALLOWED_ORIGINS` | no | `http://localhost:3000` | Comma-separated web origins |
| `APP_BOOTSTRAP_ADMIN_EMAIL` / `APP_BOOTSTRAP_ADMIN_PASSWORD` | first boot only | empty | Creates the first ADMIN if none exists. Remove afterwards. |
| `PORT` | no | `8080` | |
| `FORWARD_HEADERS_STRATEGY` | no | `none` | Set `native` only behind a trusted load balancer so client IPs (rate limiting, audit) are correct |

## Web (built)
| Variable | Required | Default | Notes |
| --- | --- | --- | --- |
| `BACKEND_URL` | yes (prod) | `http://localhost:8080` | Server-side only; never sent to browsers |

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
