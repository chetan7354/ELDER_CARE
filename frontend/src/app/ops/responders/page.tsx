"use client";

import { useCallback, useEffect, useState } from "react";
import { api, formatTime, label, ResponderAdminView } from "@/lib/api";
import { useSession } from "@/lib/session";
import { RequireAuth } from "@/components/require-auth";
import { Badge, BackLink, Button, ErrorBox, Loading, Page as Frame, PageTitle, TextArea, Tone } from "@/components/ui";

const VERIFY_TONE: Record<string, Tone> = { VERIFIED: "ok", PENDING: "warn", SUSPENDED: "neutral", REJECTED: "bad" };

function Row({ r, canVerify, onChange }: { r: ResponderAdminView; canVerify: boolean; onChange: () => void }) {
  const [note, setNote] = useState("");
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  const set = async (status: string) => {
    setBusy(true); setError(null);
    try { await api.post(`/admin/responders/${r.id}/verification`, { status, note }); setNote(""); onChange(); } catch (e) { setError(e); } finally { setBusy(false); }
  };
  return (
    <li className="grid gap-x-10 gap-y-4 py-7 lg:grid-cols-[1.2fr_1fr]" data-testid="responder-row">
      <div className="flex flex-col items-start gap-2">
        <span><span className="title mb-1 block text-2xl">{r.organisationName ? `${r.organisationName} (hospital, contact ${r.fullName})` : r.fullName}</span> <span className="text-body">{r.city} · <a className="link" href={`tel:${r.phone}`}>{r.phone}</a> · {r.email}</span></span>
        <Badge tone={VERIFY_TONE[r.verificationStatus] ?? "neutral"}>{label(r.verificationStatus)}</Badge>
      <span className="text-sm text-soft">
        Signed up {formatTime(r.createdAt)}{r.kind === "PERSON" && r.hasVehicle ? " · has a vehicle" : ""} · {r.available ? "On duty" : "Off duty"}
        {r.locationUpdatedAt ? ` · location shared ${formatTime(r.locationUpdatedAt)}` : " · no location shared"} · {r.completedVisits} visits done
        {r.verifiedByName ? ` · last decision by ${r.verifiedByName} ${formatTime(r.verifiedAt)}` : ""}
      </span>
      {r.verificationNote && <span className="text-sm">Note: {r.verificationNote}</span>}
      <ErrorBox error={error} />
      </div>
      {canVerify && (
        <div className="flex flex-col gap-3">
          <TextArea label="Note (required): what you checked, e.g. ID seen, police verification ref." maxLength={1000} value={note} onChange={(e) => setNote(e.target.value)} />
          <div className="flex flex-wrap gap-3">
            {r.verificationStatus !== "VERIFIED" && <Button disabled={busy || !note.trim()} onClick={() => set("VERIFIED")}>Verify</Button>}
            {r.verificationStatus !== "SUSPENDED" && <Button variant="secondary" disabled={busy || !note.trim()} onClick={() => set("SUSPENDED")}>Suspend</Button>}
            {r.verificationStatus === "PENDING" && <Button variant="danger" disabled={busy || !note.trim()} onClick={() => set("REJECTED")}>Reject</Button>}
          </div>
        </div>
      )}
    </li>
  );
}

function RespondersPage() {
  const { user } = useSession();
  const [items, setItems] = useState<ResponderAdminView[] | null>(null);
  const [error, setError] = useState<unknown>(null);
  const load = useCallback(() => api.get<ResponderAdminView[]>("/admin/responders").then(setItems).catch(setError), []);
  useEffect(() => { void load(); }, [load]);
  const canVerify = !!user?.staffPermissions.includes("RESPONDER_VERIFY");
  return (
    <div className="flex flex-col gap-6">
      <div><BackLink href="/ops">← Operations</BackLink><PageTitle title="Local responders" intro={<>
        Only verified responders receive visit requests. Verify only after checking identity documents and background verification
        outside this app, and write what you checked. {canVerify ? "" : "You need the responder-verification permission to change status."}
      </>} /></div>
      <ErrorBox error={error} />
      {!items && !error && <Loading />}
      <section>
        <h2 className="title border-b-2 border-ink pb-3 text-2xl">{`Responders${items ? ` (${items.length})` : ""}`}</h2>
        {items?.length === 0 && <p className="py-6 text-lg text-soft">Nobody has signed up yet. Responders sign up at /responder/register.</p>}
        <ul className="divide-y divide-line-strong/50">{items?.map((r) => <Row key={r.id} r={r} canVerify={canVerify} onChange={load} />)}</ul>
      </section>
    </div>
  );
}

export default function Page() {
  return <Frame><RequireAuth roles={["OPS_AGENT", "ADMIN"]}><RespondersPage /></RequireAuth></Frame>;
}
