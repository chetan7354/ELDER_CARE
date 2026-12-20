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
