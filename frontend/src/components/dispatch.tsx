"use client";

import { useState } from "react";
import { api, distanceText, formatTime, IncidentDetail, label, OfferView, SeniorDetail } from "@/lib/api";
import { Button, Card, ErrorBox, Input } from "@/components/ui";

const DISPATCH_TEXT: Record<string, string> = {
  NOT_STARTED: "No responder requested yet",
  NOT_ALLOWED: "No responder sent: the senior hasn't agreed to home visits",
  NO_LOCATION: "No responder sent: the home location isn't set on the profile",
  SEARCHING: "Looking for the next nearest responder",
  OFFERED: "Asking the nearest verified responder",
  ASSIGNED: "A responder accepted and is on the way",
  ON_SITE: "The responder has reached the address",
  DONE: "Visit completed",
  NO_RESPONDER: "No responder available. The care team is arranging a visit",
  ADDRESS_PROBLEM: "The responder couldn't find the address. The care team is checking it",
};
const OFFER_TEXT: Record<string, { text: string; tone: string }> = {
  OFFERED: { text: "Waiting for answer", tone: "bg-amber-100 text-amber-900" },
  ACCEPTED: { text: "On the way", tone: "bg-teal-100 text-teal-900" },
  ARRIVED: { text: "At the address", tone: "bg-teal-100 text-teal-900" },
  COMPLETED: { text: "Visit done", tone: "bg-teal-700 text-white" },
  DECLINED: { text: "Can't go", tone: "bg-slate-200 text-slate-800" },
  EXPIRED: { text: "No answer in time", tone: "bg-slate-200 text-slate-800" },
  CANCELLED: { text: "Not needed", tone: "bg-slate-100 text-slate-600" },
  WITHDRAWN: { text: "Couldn't make it", tone: "bg-slate-200 text-slate-800" },
};
const RESTARTABLE = new Set(["NO_RESPONDER", "ADDRESS_PROBLEM", "NO_LOCATION", "NOT_ALLOWED"]);

/**
 * Who was asked, in which order, and what each person did. Rounds are listed top to bottom:
 * round 1 is the nearest responder(s), round 2 the next nearest, and so on.
 */
export function DispatchPanel({ d, staff, onChange }: { d: IncidentDetail; staff: boolean; onChange: (d: IncidentDetail) => void }) {
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  const rounds = new Map<number, OfferView[]>();
  d.dispatch.forEach((o) => rounds.set(o.wave, [...(rounds.get(o.wave) ?? []), o]));
  if (d.dispatchStatus === "NOT_STARTED" && d.dispatch.length === 0) return null;
  return (
    <Card title="Local responder">
      <div className="flex flex-col gap-3" data-testid="dispatch-panel">
        <p className="font-medium" data-testid="dispatch-status">{DISPATCH_TEXT[d.dispatchStatus] ?? label(d.dispatchStatus)}</p>
        <p className="text-sm text-slate-600">
          We ask the nearest CareCircle-verified responder who is on duty first. If they don&apos;t answer in time or can&apos;t go,
          we ask the next nearest. Responders do welfare visits, not medical care. Distances are straight-line and approximate.
        </p>
        {[...rounds.entries()].map(([wave, offers]) => (
          <div key={wave} className="rounded-lg border border-slate-200 p-3">
            <p className="mb-2 text-sm font-semibold text-slate-700">Round {wave}</p>
            <ol className="flex flex-col gap-2">
              {offers.map((o) => {
                const s = OFFER_TEXT[o.status] ?? { text: label(o.status), tone: "bg-slate-100" };
                return (
                  <li key={o.id} className="flex flex-col gap-1" data-testid="dispatch-offer">
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="font-medium">{o.responderName}</span>
                      <span className="text-slate-600">· {distanceText(o.distanceMeters)} away</span>
                      {staff && o.responderPhone && <a className="text-teal-800 underline" href={`tel:${o.responderPhone}`}>{o.responderPhone}</a>}
                      <span className={`rounded-full px-2 py-0.5 text-sm font-medium ${s.tone}`}>{s.text}</span>
                    </div>
                    <span className="text-sm text-slate-600">
                      Asked {formatTime(o.offeredAt)}
                      {o.status === "OFFERED" ? ` · answer by ${formatTime(o.expiresAt)}` : ""}
                      {o.respondedAt && o.status !== "OFFERED" ? ` · replied ${formatTime(o.respondedAt)}` : ""}
                      {o.arrivedAt ? ` · arrived ${formatTime(o.arrivedAt)}` : ""}
                      {o.completedAt ? ` · finished ${formatTime(o.completedAt)}` : ""}
                    </span>
                    {o.outcome && <span className="text-sm"><strong>{label(o.outcome)}</strong>{o.outcomeNote ? `: ${o.outcomeNote}` : ""}</span>}
                    {staff && o.reason && <span className="text-sm text-slate-600">Reason: {o.reason}</span>}
                  </li>
                );
              })}
            </ol>
          </div>
        ))}
        <ErrorBox error={error} />
        {staff && d.incident.status !== "RESOLVED" && RESTARTABLE.has(d.dispatchStatus) && (
          <div>
            <Button variant="secondary" disabled={busy} onClick={async () => {
              setBusy(true); setError(null);
              try { await api.post(`/incidents/${d.incident.id}/dispatch/retry`, {}); onChange(await api.get<IncidentDetail>(`/incidents/${d.incident.id}`)); }
              catch (e) { setError(e); } finally { setBusy(false); }
            }}>Search for a responder again</Button>
            <p className="mt-1 text-sm text-slate-600">People already asked for this alert are skipped. Fix the address or consent first if that was the problem.</p>
          </div>
        )}
      </div>
    </Card>
  );
}

/**
 * The home's map point, needed to find the nearest responder. Set from a phone standing at the
 * home, or pasted from a maps app. Never guessed from the address text.
 */
export function HomeLocationSection({ senior, onSaved }: { senior: SeniorDetail; onSaved: (s: SeniorDetail) => void }) {
  const a = senior.address;
  const [open, setOpen] = useState(false);
  const [text, setText] = useState(a.latitude != null ? `${a.latitude}, ${a.longitude}` : "");
  const [error, setError] = useState<unknown>(null);
  const [msg, setMsg] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const save = async (lat: number, lng: number) => {
    setBusy(true); setError(null); setMsg(null);
    try {
      const updated = await api.patch<SeniorDetail>(`/seniors/${senior.id}`, {
        version: senior.version,
        address: { ...a, latitude: Number(lat.toFixed(6)), longitude: Number(lng.toFixed(6)) },
      });
      onSaved(updated); setOpen(false); setMsg("Home location saved.");
    } catch (e) { setError(e); } finally { setBusy(false); }
  };
  const fromPhone = () => {
    if (!navigator.geolocation) { setMsg("This browser can't share location."); return; }
    setBusy(true);
    navigator.geolocation.getCurrentPosition((p) => void save(p.coords.latitude, p.coords.longitude),
      () => { setBusy(false); setMsg("Couldn't get the location. Allow location access and try again."); },
      { enableHighAccuracy: true, timeout: 20000, maximumAge: 0 });
  };
  const fromText = () => {
    const m = text.match(/(-?\d{1,2}\.\d+)\s*,\s*(-?\d{1,3}\.\d+)/);
    if (!m) { setMsg("Paste it as two numbers, e.g. 26.912434, 75.787270"); return; }
    void save(Number(m[1]), Number(m[2]));
  };

  return (
    <Card title="Home location (for local visits)" actions={!open ? <Button variant="secondary" onClick={() => setOpen(true)}>{a.latitude != null ? "Change" : "Set location"}</Button> : undefined}>
      <div className="flex flex-col gap-3">
        <p data-testid="home-location">{a.latitude != null
          ? <>Set ({a.latitude}, {a.longitude}). We use it to find the nearest responder if nobody can reach them.</>
          : <span className="text-amber-900">Not set. Without it we can&apos;t send the nearest responder; our care team will have to arrange visits by phone.</span>}</p>
        {msg && <p role="status" className="text-slate-800">{msg}</p>}
        <ErrorBox error={error} />
        {open && (
          <div className="flex flex-col gap-3 rounded-lg border border-slate-200 p-4">
            <Button disabled={busy} onClick={fromPhone}>Use this phone&apos;s location (I&apos;m at their home now)</Button>
            <p className="text-sm text-slate-600">Or, in Google Maps, long-press their home, copy the two numbers shown and paste them here.</p>
            <div className="flex flex-wrap items-end gap-2">
              <Input label="Latitude, longitude" value={text} onChange={(e) => setText(e.target.value)} placeholder="26.912434, 75.787270" />
              <Button variant="secondary" disabled={busy || !text.trim()} onClick={fromText}>Save</Button>
              <Button variant="secondary" onClick={() => setOpen(false)}>Cancel</Button>
            </div>
          </div>
        )}
      </div>
    </Card>
  );
}
