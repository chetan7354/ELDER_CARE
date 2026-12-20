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

/** Rotates the refresh token. Returns the new access token, or null if the session is over. */
export async function refreshSession(refresh: string | undefined): Promise<string | null> {
  if (!refresh) return null;
  const res = await fetch(`${BACKEND_URL}/api/v1/auth/refresh`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ refreshToken: refresh }),
    cache: "no-store",
  });
  if (!res.ok) {
    await clearTokens();
    return null;
  }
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

export function forwardHeaders(req: Request, access?: string): HeadersInit {
  const h: Record<string, string> = { "Content-Type": "application/json" };
  if (access) h["Authorization"] = `Bearer ${access}`;
  const rid = req.headers.get("x-request-id");
  if (rid) h["X-Request-Id"] = rid;
  return h;
}
