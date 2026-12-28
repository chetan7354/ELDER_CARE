import { NextResponse } from "next/server";
import {
  BACKEND_URL, TokenResponse, clearTokens, csrfOk, forwardHeaders, readTokens, refreshSession, storeTokens,
} from "@/lib/server/session";

const PASSTHROUGH = new Set(["login", "register", "register-responder"]);
// Forgot password: forwarded as is; nothing is stored in cookies.
const PASSWORD_RESET: Record<string, string> = {
  "password-reset-request": "password-reset/request",
  "password-reset-confirm": "password-reset/confirm",
};

export async function GET(req: Request, ctx: RouteContext<"/bff/auth/[action]">) {
  const { action } = await ctx.params;
  if (action !== "password-reset-availability") {
    return NextResponse.json({ code: "NOT_FOUND", message: "Not found" }, { status: 404 });
  }
  const res = await fetch(`${BACKEND_URL}/api/v1/auth/password-reset/availability`, {
    headers: forwardHeaders(req), cache: "no-store",
  }).catch(() => null);
  if (!res?.ok) return NextResponse.json({ emailAvailable: null });
  return NextResponse.json(await res.json());
}

export async function POST(req: Request, ctx: RouteContext<"/bff/auth/[action]">) {
  const { action } = await ctx.params;
  if (!csrfOk(req)) {
    return NextResponse.json({ code: "CSRF", message: "Request blocked" }, { status: 403 });
  }

  if (PASSTHROUGH.has(action)) {
    const body = await req.text();
    const res = await fetch(`${BACKEND_URL}/api/v1/auth/${action}`, {
      method: "POST", headers: forwardHeaders(req), body, cache: "no-store",
    });
    const data = await res.json().catch(() => ({ code: "UPSTREAM", message: "Service unavailable" }));
    if (!res.ok) return NextResponse.json(data, { status: res.status });
    const tokens = data as TokenResponse;
    await storeTokens(tokens);
    return NextResponse.json({ user: tokens.user }, { status: res.status });
  }

  if (action in PASSWORD_RESET) {
    const res = await fetch(`${BACKEND_URL}/api/v1/auth/${PASSWORD_RESET[action]}`, {
      method: "POST", headers: forwardHeaders(req), body: await req.text(), cache: "no-store",
    });
    if (res.status === 204) return new NextResponse(null, { status: 204 });
    const data = await res.json().catch(() => ({ code: "UPSTREAM", message: "Service unavailable" }));
    return NextResponse.json(data, { status: res.status });
  }

  if (action === "logout") {
    const { refresh } = await readTokens();
    if (refresh) {
      await fetch(`${BACKEND_URL}/api/v1/auth/logout`, {
        method: "POST", headers: forwardHeaders(req), body: JSON.stringify({ refreshToken: refresh }), cache: "no-store",
      }).catch(() => undefined);
    }
    await clearTokens();
    return new NextResponse(null, { status: 204 });
  }

  if (action === "session") {
    // Returns the current user, refreshing the access token if needed.
    const { access: current, refresh } = await readTokens();
    try {
      const access = current ?? (await refreshSession(req, refresh));
      if (!access) return NextResponse.json({ user: null });
      let res = await fetch(`${BACKEND_URL}/api/v1/me`, { headers: forwardHeaders(req, access), cache: "no-store" });
      if (res.status === 401) {
        const again = await refreshSession(req, refresh);
        if (!again) return NextResponse.json({ user: null });
        res = await fetch(`${BACKEND_URL}/api/v1/me`, { headers: forwardHeaders(req, again), cache: "no-store" });
      }
      if (!res.ok) return NextResponse.json({ user: null });
      return NextResponse.json({ user: await res.json() });
    } catch {
      return NextResponse.json(
        { code: "UPSTREAM_UNAVAILABLE", message: "The service is not reachable right now. Please try again." },
        { status: 503 },
      );
    }
  }

  return NextResponse.json({ code: "NOT_FOUND", message: "Not found" }, { status: 404 });
}
