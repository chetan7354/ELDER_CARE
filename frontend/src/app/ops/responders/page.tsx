"use client";

import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { api, formatTime, label, ResponderAdminView } from "@/lib/api";
import { useSession } from "@/lib/session";
import { RequireAuth } from "@/components/require-auth";
import { Button, Card, ErrorBox, Loading, TextArea } from "@/components/ui";

function Row({ r, canVerify, onChange }: { r: ResponderAdminView; canVerify: boolean; onChange: () => void }) {
  const [note, setNote] = useState("");
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  const set = async (status: string) => {
    setBusy(true); setError(null);
    try { await api.post(`/admin/responders/${r.id}/verification`, { status, note }); setNote(""); onChange(); } catch (e) { setError(e); } finally { setBusy(false); }
  };
  return (
    <li className="flex flex-col gap-2 rounded-lg border border-slate-200 bg-white p-4" data-testid="responder-row">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <span><span className="font-medium">{r.organisationName ? `${r.organisationName} (hospital, contact ${r.fullName})` : r.fullName}</span> <span className="text-slate-600">· {r.city} · <a className="underline" href={`tel:${r.phone}`}>{r.phone}</a> · {r.email}</span></span>
        <span className="rounded-full bg-slate-100 px-3 py-1 text-sm font-semibold">{label(r.verificationStatus)}</span>
      </div>
      <span className="text-sm text-slate-600">
        Signed up {formatTime(r.createdAt)}{r.kind === "PERSON" && r.hasVehicle ? " · has a vehicle" : ""} · {r.available ? "On duty" : "Off duty"}
        {r.locationUpdatedAt ? ` · location shared ${formatTime(r.locationUpdatedAt)}` : " · no location shared"} · {r.completedVisits} visits done
        {r.verifiedByName ? ` · last decision by ${r.verifiedByName} ${formatTime(r.verifiedAt)}` : ""}
      </span>
      {r.verificationNote && <span className="text-sm">Note: {r.verificationNote}</span>}
      <ErrorBox error={error} />
      {canVerify && (
        <div className="flex flex-col gap-2">
          <TextArea label="Note (required): what you checked, e.g. ID seen, police verification ref." maxLength={1000} value={note} onChange={(e) => setNote(e.target.value)} />
          <div className="flex flex-wrap gap-2">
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
      <Link href="/ops" className="text-teal-800 underline">← Operations</Link>
      <h1 className="text-2xl font-semibold">Local responders</h1>
      <p className="text-slate-700">
        Only verified responders receive visit requests. Verify only after checking identity documents and background verification
        outside this app, and write what you checked. {canVerify ? "" : "You need the responder-verification permission to change status."}
      </p>
      <ErrorBox error={error} />
      {!items && !error && <Loading />}
      <Card title={`Responders${items ? ` (${items.length})` : ""}`}>
        {items?.length === 0 && <p className="text-slate-600">Nobody has signed up yet. Responders sign up at /responder/register.</p>}
        <ul className="flex flex-col gap-2">{items?.map((r) => <Row key={r.id} r={r} canVerify={canVerify} onChange={load} />)}</ul>
      </Card>
    </div>
  );
}

export default function Page() {
  return <RequireAuth roles={["OPS_AGENT", "ADMIN"]}><RespondersPage /></RequireAuth>;
}
