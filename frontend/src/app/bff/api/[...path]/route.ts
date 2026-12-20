import { NextResponse } from "next/server";
import { BACKEND_URL, csrfOk, forwardHeaders, readTokens, refreshSession } from "@/lib/server/session";

/**
 * Authenticated proxy: /bff/api/<path> → backend /api/v1/<path>, with the bearer token taken from
 * the httpOnly cookie. On a 401 it refreshes once and retries.
 */
async function proxy(req: Request, ctx: RouteContext<"/bff/api/[...path]">) {
  if (!csrfOk(req)) {
    return NextResponse.json({ code: "CSRF", message: "Request blocked" }, { status: 403 });
  }
  const { path } = await ctx.params;
  if (path.some((p) => p === ".." || p.includes("/")) || path[0] === "auth") {
    return NextResponse.json({ code: "NOT_FOUND", message: "Not found" }, { status: 404 });
  }
  const url = new URL(req.url);
  const target = `${BACKEND_URL}/api/v1/${path.map(encodeURIComponent).join("/")}${url.search}`;
  const body = req.method === "GET" || req.method === "DELETE" ? undefined : await req.text();

  const { access, refresh } = await readTokens();
  let token = access ?? (await refreshSession(refresh)) ?? undefined;
  if (!token) return NextResponse.json({ code: "UNAUTHORIZED", message: "Please sign in" }, { status: 401 });

  const send = (t: string) =>
    fetch(target, { method: req.method, headers: forwardHeaders(req, t), body, cache: "no-store" });

  let res: Response;
  try {
    res = await send(token);
    if (res.status === 401) {
      const again = await refreshSession(refresh);
      if (!again) return NextResponse.json({ code: "UNAUTHORIZED", message: "Please sign in" }, { status: 401 });
      token = again;
      res = await send(token);
    }
  } catch {
    return NextResponse.json(
      { code: "UPSTREAM_UNAVAILABLE", message: "The service is not reachable right now. Please try again." },
      { status: 503 },
    );
  }
  const text = await res.text();
  return new NextResponse(text || null, {
    status: res.status,
    headers: { "Content-Type": res.headers.get("Content-Type") ?? "application/json" },
  });
}

export { proxy as GET, proxy as POST, proxy as PUT, proxy as PATCH, proxy as DELETE };
