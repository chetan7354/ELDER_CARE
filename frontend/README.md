# CareCircle web

Next.js 16 (App Router) + TypeScript + Tailwind 4. One app with role-gated areas:
`/family` (family members), `/ops` (care operations staff). Senior and responder areas come in later phases.

## Security model (backend-for-frontend)
The browser never sees API tokens. `/bff/auth/*` and `/bff/api/*` route handlers call the Spring Boot API
server-side and keep the access and refresh tokens in `httpOnly`, `SameSite=Strict` cookies scoped to `/bff`.
Mutating requests must carry the `x-carecircle-csrf: 1` header and a same-origin `Origin`.

## Run
```bash
cp .env.example .env.local      # BACKEND_URL=http://localhost:8080
npm install
npm run dev                     # http://localhost:3000
```

## Checks
```bash
npm run lint
npm run build
# End-to-end (needs API + web running, and a bootstrap admin on the API)
E2E_ADMIN_EMAIL=admin@care.test E2E_ADMIN_PASSWORD=... npx playwright test
```
`E2E_BROWSER_CHANNEL` defaults to `chrome` (an installed Google Chrome); set it to `chromium` after
`npx playwright install chromium`.
