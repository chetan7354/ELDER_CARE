import "server-only";
import { cookies } from "next/headers";

/**
 * Backend-for-frontend session handling.
 * Tokens live only in httpOnly, SameSite=Strict cookies; browser JavaScript never sees them.
 */
export const BACKEND_URL = process.env.BACKEND_URL ?? "http://localhost:8080";
const ACCESS = "cc_at";
const REFRESH = "cc_rt";
// Secure cookies in production. COOKIE_SECURE=false is only for running a production build over plain
// http://localhost (docker compose on a laptop); never set it on a real deployment.
const secure = process.env.COOKIE_SECURE === "false" ? false : process.env.NODE_ENV === "production";

export type TokenResponse = {
  accessToken: string;
  accessTokenExpiresAt: string;
  refreshToken: string;
  refreshTokenExpiresAt: string;
  user: unknown;
};

export async function storeTokens(t: TokenResponse) {
  const jar = await cookies();
  jar.set(ACCESS, t.accessToken, {
    httpOnly: true, sameSite: "strict", secure, path: "/bff",
    expires: new Date(t.accessTokenExpiresAt),
  });
  jar.set(REFRESH, t.refreshToken, {
    httpOnly: true, sameSite: "strict", secure, path: "/bff",
    expires: new Date(t.refreshTokenExpiresAt),
  });
}

export async function clearTokens() {
  const jar = await cookies();
  jar.delete({ name: ACCESS, path: "/bff" });
  jar.delete({ name: REFRESH, path: "/bff" });
}

export async function readTokens() {
  const jar = await cookies();
  return { access: jar.get(ACCESS)?.value, refresh: jar.get(REFRESH)?.value };
}

/**
 * Rotates the refresh token. Returns the new access token, or null if the session is over.
 * Only a 401 ends the session. If the API is starting up, busy or unreachable this throws and the
 * cookies stay, so a short outage does not sign anyone out.
 */
export async function refreshSession(req: Request, refresh: string | undefined): Promise<string | null> {
  if (!refresh) return null;
  const res = await fetch(`${BACKEND_URL}/api/v1/auth/refresh`, {
    method: "POST",
    headers: forwardHeaders(req),
    body: JSON.stringify({ refreshToken: refresh }),
    cache: "no-store",
  });
  if (res.status === 401) {
    await clearTokens();
    return null;
  }
  if (!res.ok) throw new Error(`Session renewal failed with status ${res.status}`);
  const t = (await res.json()) as TokenResponse;
  await storeTokens(t);
  return t.accessToken;
}

/**
 * Basic CSRF defence for cookie-authenticated mutations: SameSite=Strict cookies, plus a custom
 * header that cross-site forms cannot send, plus an Origin check when the browser provides one.
 */
export function csrfOk(req: Request): boolean {
  if (req.method === "GET" || req.method === "HEAD") return true;
  if (req.headers.get("x-carecircle-csrf") !== "1") return false;
  const origin = req.headers.get("origin");
  if (!origin) return true;
  const host = req.headers.get("x-forwarded-host") ?? req.headers.get("host");
  try {
    return new URL(origin).host === host;
  } catch {
    return false;
  }
}

// Shared secret between this web server and the API. When set (online deployments), we pass the
// visitor's IP so the API rate-limits each visitor separately instead of treating every visitor as
// "the web server". The API only trusts the IP header when this key matches.
const PROXY_KEY = process.env.BFF_PROXY_KEY ?? "";

/** Visitor IP as set by the hosting edge (Vercel overwrites x-forwarded-for, so it can't be spoofed there). */
function visitorIp(req: Request): string | null {
  const real = req.headers.get("x-real-ip");
  const fwd = req.headers.get("x-forwarded-for")?.split(",")[0]?.trim();
  const ip = (real ?? fwd ?? "").trim();
  return /^[0-9a-fA-F:.]{2,45}$/.test(ip) ? ip : null;
}

export function forwardHeaders(req: Request, access?: string): HeadersInit {
  const h: Record<string, string> = { "Content-Type": "application/json" };
  if (access) h["Authorization"] = `Bearer ${access}`;
  const rid = req.headers.get("x-request-id");
  if (rid) h["X-Request-Id"] = rid;
  if (PROXY_KEY) {
    const ip = visitorIp(req);
    if (ip) {
      h["X-CareCircle-Proxy-Key"] = PROXY_KEY;
      h["X-CareCircle-Client-Ip"] = ip;
    }
  }
  return h;
}
