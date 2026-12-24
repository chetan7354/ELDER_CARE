"use client";

import Link from "next/link";
import { useParams } from "next/navigation";
import { FormEvent, useCallback, useEffect, useState } from "react";
import { api, ConsentOverview, SeniorDetail, label } from "@/lib/api";
import { useSession } from "@/lib/session";
import { RequireAuth } from "@/components/require-auth";
import { Button, Card, ErrorBox, Input, Loading, Select, StatusBadge, TextArea, fieldError } from "@/components/ui";
import { CheckinHistory, ScheduleSection } from "@/components/checkins";
import { ContactsSection, FamilySection, HealthSection } from "@/components/senior-sections";
import { MedicationsSection } from "@/components/medications";
import { HomeLocationSection } from "@/components/dispatch";

const PURPOSES = ["SCHEDULED_CALLS", "CALL_RECORDING", "HEALTH_DATA", "FAMILY_SHARING", "RESPONDER_VISITS", "MARKETING"];

function ConsentRecorder({ senior, onChange }: { senior: SeniorDetail; onChange: () => void }) {
  const [c, setC] = useState<ConsentOverview | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [ok, setOk] = useState<string | null>(null);
  const [f, setF] = useState({ purpose: "SCHEDULED_CALLS", status: "GRANTED", grantedByType: "SENIOR", method: "VERBAL_CALL", evidenceRef: "", scriptVersion: "consent-hi-v1", guardianName: "", notes: "" });
  const load = useCallback(() => api.get<ConsentOverview>(`/seniors/${senior.id}/consents`).then(setC).catch(setError), [senior.id]);
  useEffect(() => { void load(); }, [load]);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setError(null); setOk(null);
    try {
      const r = await api.post<ConsentOverview>(`/seniors/${senior.id}/consents`, { ...f, guardianName: f.guardianName || null, notes: f.notes || null });
      setC(r);
      setOk(`Recorded ${label(f.purpose)}: ${label(f.status)}.`);
      setF({ ...f, evidenceRef: "", notes: "" });
      onChange();
    } catch (err) { setError(err); }
  }
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF({ ...f, [k]: e.target.value });

  return (
    <Card title="Record consent">
      <form onSubmit={submit} className="flex flex-col gap-3">
        <p className="text-slate-700">Record only what {senior.preferredName} (or their legal guardian) said directly to you.</p>
        <ErrorBox error={error} />
        {ok && <p role="status" className="rounded-lg bg-teal-50 p-3 text-teal-900">{ok}</p>}
        <div className="grid gap-3 sm:grid-cols-2">
          <Select label="Purpose" value={f.purpose} onChange={set("purpose")}>{PURPOSES.map((p) => <option key={p} value={p}>{label(p)}</option>)}</Select>
          <Select label="Decision" value={f.status} onChange={set("status")}>
            <option value="GRANTED">Granted</option><option value="DENIED">Denied</option><option value="WITHDRAWN">Withdrawn</option>
          </Select>
          <Select label="Given by" value={f.grantedByType} onChange={set("grantedByType")}>
            <option value="SENIOR">The senior</option><option value="LEGAL_GUARDIAN">Legal guardian</option>
          </Select>
          <Select label="How" value={f.method} onChange={set("method")}>
            <option value="VERBAL_CALL">Verbal, on a call</option><option value="WRITTEN">Written form</option>
          </Select>
          <Input label="Evidence reference" hint="Call ID or document reference" required value={f.evidenceRef} onChange={set("evidenceRef")} error={fieldError(error, "evidenceRef")} />
          <Input label="Script version" value={f.scriptVersion} onChange={set("scriptVersion")} />
          {f.grantedByType === "LEGAL_GUARDIAN" && <Input label="Guardian's name" required value={f.guardianName} onChange={set("guardianName")} />}
        </div>
        <TextArea label="Notes" value={f.notes} onChange={set("notes")} />
        <div><Button type="submit">Record</Button></div>
      </form>
      {c && (
        <div className="mt-6">
          <h3 className="mb-2 font-semibold">History</h3>
          {c.history.length === 0 ? <p className="text-slate-600">Nothing recorded yet.</p> : (
            <ul className="divide-y divide-slate-100 text-sm">
              {c.history.map((h) => (
                <li key={h.id} className="py-2">
                  {new Date(h.recordedAt).toLocaleString()} · {label(h.purpose)}: <strong>{label(h.status)}</strong> · {label(h.grantedByType)}{h.guardianName ? ` (${h.guardianName})` : ""} · {label(h.method)} · ref {h.evidenceRef}
                </li>
              ))}
            </ul>
          )}
        </div>
      )}
    </Card>
  );
}

function OpsSenior() {
  const { id } = useParams<{ id: string }>();
  const { user } = useSession();
  const [s, setS] = useState<SeniorDetail | null>(null);
  const [error, setError] = useState<unknown>(null);
  const load = useCallback(() => api.get<SeniorDetail>(`/seniors/${id}`).then(setS).catch(setError), [id]);
  useEffect(() => { void load(); }, [load]);
  if (error) return <ErrorBox error={error} />;
  if (!s) return <Loading />;
  const healthAllowed = user?.staffPermissions.includes("HEALTH_DATA");
  return (
    <div className="flex flex-col gap-6">
      <Link href="/ops" className="text-teal-800 underline">← Operations</Link>
      <Card>
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <h1 className="text-2xl font-semibold">{s.fullName}</h1>
            <p className="text-slate-600">Call as “{s.preferredName}{s.honorific ? ` ${s.honorific}` : ""}” · {s.phone}{s.altPhone ? ` / ${s.altPhone}` : ""} · {label(s.preferredLanguage)}</p>
            <p className="text-slate-600">{[s.address.line1, s.address.line2, s.address.locality, s.address.city, s.address.state, s.address.postalCode].filter(Boolean).join(", ")}</p>
            {s.accessNotes && <p className="mt-2"><span className="font-medium">Access notes:</span> {s.accessNotes}</p>}
          </div>
          <StatusBadge status={s.status} />
        </div>
      </Card>
      <ConsentRecorder senior={s} onChange={load} />
      <HomeLocationSection senior={s} onSaved={setS} />
      {s.status !== "PENDING_CONSENT" && <CheckinHistory seniorId={s.id} />}
      <ScheduleSection senior={s} />
      <FamilySection senior={s} />
      <ContactsSection senior={s} />
      {healthAllowed ? <MedicationsSection senior={s} /> : <Card title="Medicines"><p className="text-slate-600">You need the health data permission to view this.</p></Card>}
      {healthAllowed ? <HealthSection senior={s} /> : <Card title="Health notes"><p className="text-slate-600">You need the health data permission to view this.</p></Card>}
    </div>
  );
}

export default function Page() {
  return <RequireAuth roles={["OPS_AGENT", "ADMIN"]}><OpsSenior /></RequireAuth>;
}
