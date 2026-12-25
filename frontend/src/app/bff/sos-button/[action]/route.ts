import { NextResponse } from "next/server";
import { BACKEND_URL, csrfOk, forwardHeaders } from "@/lib/server/session";

const ACTIONS = new Set(["view", "start", "cancel", "find-another"]);

/** The parent's no-login emergency button. No session: the link's token in the body is checked by the API. */
export async function POST(req: Request, ctx: RouteContext<"/bff/sos-button/[action]">) {
  const { action } = await ctx.params;
  if (!csrfOk(req)) return NextResponse.json({ code: "CSRF", message: "Request blocked" }, { status: 403 });
  if (!ACTIONS.has(action)) return NextResponse.json({ code: "NOT_FOUND", message: "Not found" }, { status: 404 });
  try {
    const res = await fetch(`${BACKEND_URL}/api/v1/sos-button/${action}`, {
      method: "POST", headers: forwardHeaders(req), body: await req.text(), cache: "no-store",
    });
    return new NextResponse(await res.text(), { status: res.status, headers: { "Content-Type": "application/json" } });
  } catch {
    return NextResponse.json(
      { code: "UPSTREAM_UNAVAILABLE", message: "We can't reach the service right now. Call 112." }, { status: 503 });
  }
}
