"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { api, directionsUrl, distanceText, HelperJob, ResponderProfile } from "@/lib/api";
import { Button, ErrorBox, Input, Select, TextArea } from "@/components/ui";
import { NEED_TEXT } from "@/components/sos";

const LIVE = new Set(["ACCEPTED", "ARRIVED", "TO_HOSPITAL"]);
const OUTCOMES = [
  ["HELPED_AT_PLACE", "I helped them where they were"], ["REACHED_HOSPITAL", "They are at the hospital"],
  ["HANDED_TO_AMBULANCE", "I handed them to an ambulance"], ["PERSON_NOT_FOUND", "I couldn't find them"], ["FALSE_ALARM", "It was a false alarm"],
] as const;

/** Loud, short alarm made in the browser. Browsers allow sound only after the person has tapped the page once. */
function alarm() {
  try { navigator.vibrate?.([400, 200, 400, 200, 400]); } catch { /* not supported */ }
  try {
    const ctx = new AudioContext();
    for (let i = 0; i < 6; i++) {
      const o = ctx.createOscillator(), g = ctx.createGain();
      o.frequency.value = i % 2 ? 660 : 880; g.gain.value = 0.3;
      o.connect(g).connect(ctx.destination);
      o.start(ctx.currentTime + i * 0.3); o.stop(ctx.currentTime + i * 0.3 + 0.25);
    }
    setTimeout(() => void ctx.close(), 2500);
  } catch { /* no sound */ }
}

/** Emergencies asked of this helper: ring, accept, go, finish. */
export function HelperSos({ onDuty, onHelping }: { onDuty: boolean; onHelping: (v: boolean) => void }) {
  const [jobs, setJobs] = useState<HelperJob[]>([]);
  const [error, setError] = useState<unknown>(null);
  const rung = useRef(new Set<string>());
  const load = useCallback(() => api.get<HelperJob[]>("/responder/sos").then((x) => { setJobs(x); setError(null); }).catch(setError), []);
  useEffect(() => { void load(); const t = setInterval(load, 4000); return () => clearInterval(t); }, [load]);
  const helping = jobs.some((j) => LIVE.has(j.status));
  const offers = jobs.filter((j) => j.status === "OFFERED");
  const offerIds = offers.map((j) => j.id).join(",");
  useEffect(() => { onHelping(helping); }, [helping, onHelping]);
  useEffect(() => {
    const fresh = offerIds.split(",").filter((id) => id && !rung.current.has(id));
    fresh.forEach((id) => rung.current.add(id));
    if (fresh.length) alarm();
  }, [offerIds]);
  const replace = (v: HelperJob) => { setJobs((xs) => xs.map((x) => (x.id === v.id ? v : x))); void load(); };

  return (
    <>
      <ErrorBox error={error} />
      {jobs.filter((j) => LIVE.has(j.status)).map((j) => <LiveJob key={j.id} j={j} onChange={replace} />)}
      {offers.map((j) => <OfferCard key={j.id} j={j} onChange={replace} />)}
      {onDuty && !helping && offers.length === 0 && <p className="rounded-lg bg-teal-50 p-3 text-teal-900">Ready. Keep this page open: it rings when someone near you needs help.</p>}
    </>
  );
}

function useAct(j: HelperJob, onChange: (v: HelperJob) => void) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const act = async (path: string, body?: unknown) => {
    setBusy(true); setError(null);
    try { onChange(await api.post<HelperJob>(`/responder/sos/${j.id}/${path}`, body)); } catch (e) { setError(e); } finally { setBusy(false); }
  };
  return { busy, error, act };
}

function OfferCard({ j, onChange }: { j: HelperJob; onChange: (v: HelperJob) => void }) {
  const { busy, error, act } = useAct(j, onChange);
  return (
    <div className="flex flex-col gap-3 rounded-xl border-4 border-red-700 bg-red-50 p-4" role="alert" data-testid="sos-offer">
      <p className="text-2xl font-bold text-red-900">Emergency {distanceText(j.distanceMeters)} from you</p>
      <p className="text-lg">{j.forSenior ? "An elderly person" : "Someone"} needs help: <strong>{NEED_TEXT[j.need].title.replace(" me", " them")}</strong>.{j.area ? ` ${j.area}.` : ""} About {j.etaMinutesEstimate} min to reach.</p>
      <p className="text-sm text-slate-700">You see the exact place and phone number after accepting. They see your name, number and live position.</p>
      <ErrorBox error={error} />
      <button disabled={busy} onClick={() => act("accept")} className="min-h-16 rounded-xl bg-red-700 text-xl font-bold text-white hover:bg-red-800 disabled:opacity-60">Accept, I&apos;m going now</button>
      <Button variant="secondary" disabled={busy} onClick={() => act("decline")}>I can&apos;t go</Button>
    </div>
  );
}

function LiveJob({ j, onChange }: { j: HelperJob; onChange: (v: HelperJob) => void }) {
  const { busy, error, act } = useAct(j, onChange);
  const [hospital, setHospital] = useState("");
  const [outcome, setOutcome] = useState<string>(j.status === "TO_HOSPITAL" ? "REACHED_HOSPITAL" : "HELPED_AT_PLACE");
  const [note, setNote] = useState("");
  const link = "inline-flex min-h-14 flex-1 items-center justify-center rounded-lg px-4 text-lg font-bold";
  return (
    <div className="flex flex-col gap-4 rounded-xl border-4 border-teal-700 bg-white p-4" data-testid="sos-job">
      <div>
        <p className="text-2xl font-bold">{j.status === "ACCEPTED" ? `Go to ${j.personName}` : j.status === "ARRIVED" ? `You are with ${j.personName}` : `Taking ${j.personName} to ${j.hospitalName ?? "hospital"}`}</p>
        <p className="text-lg">{NEED_TEXT[j.need].title.replace(" me", " them")}</p>
        {j.address && <p data-testid="sos-address">{j.address}</p>}
        {j.accessNotes && <p><span className="font-medium">Access notes:</span> {j.accessNotes}</p>}
      </div>
      <p className="rounded-lg bg-slate-100 p-3">Tell them this code so they know it&apos;s you: <strong className="text-2xl tracking-widest" data-testid="job-code">{j.safetyCode}</strong></p>
      <div className="flex flex-wrap gap-2">
        {j.status === "ACCEPTED" && j.latitude != null && j.longitude != null && <a className={`${link} bg-teal-700 text-white`} target="_blank" rel="noreferrer" href={directionsUrl(j.latitude, j.longitude)}>Directions</a>}
        {j.status !== "ACCEPTED" && j.latitude != null && <a className={`${link} bg-teal-700 text-white`} target="_blank" rel="noreferrer" href={`https://www.google.com/maps/search/hospital/@${j.latitude},${j.longitude},14z`}>Hospitals nearby</a>}
        {j.contactPhone && <a className={`${link} border-2 border-teal-700 text-teal-900`} href={`tel:${j.contactPhone}`}>Call {j.personName}</a>}
        <a className={`${link} border-2 border-red-700 text-red-800`} href="tel:112">Call 112</a>
      </div>
      <p className="text-sm text-slate-700">If they are unconscious, not breathing well or bleeding badly, call 112 or 108 first and don&apos;t move them unless told to.</p>
      <ErrorBox error={error} />
      {j.status === "ACCEPTED" && (
        <div className="flex flex-wrap gap-2">
          <Button disabled={busy} onClick={() => act("arrive")}>I&apos;ve reached them</Button>
          <Button variant="secondary" disabled={busy} onClick={() => act("withdraw")}>I can&apos;t make it after all</Button>
        </div>
      )}
      {j.status === "ARRIVED" && (
        <form className="flex flex-col gap-2 rounded-lg border border-slate-200 p-3" onSubmit={(e) => { e.preventDefault(); void act("to-hospital", { hospitalName: hospital || null }); }}>
          <Input label="Taking them to hospital? Which one (optional)" maxLength={200} value={hospital} onChange={(e) => setHospital(e.target.value)} />
          <div><Button type="submit" disabled={busy}>We are leaving for hospital</Button></div>
        </form>
      )}
      {j.status !== "ACCEPTED" && (
        <form className="flex flex-col gap-2 rounded-lg border border-slate-200 p-3" onSubmit={(e) => { e.preventDefault(); void act("complete", { outcome, note: note || null }); }}>
          <Select label="How did it end?" value={outcome} onChange={(e) => setOutcome(e.target.value)}>
            {OUTCOMES.map(([c, t]) => <option key={c} value={c}>{t}</option>)}
          </Select>
          <TextArea label={outcome === "PERSON_NOT_FOUND" ? "Where did you look? (required)" : "Note (optional)"} required={outcome === "PERSON_NOT_FOUND"} maxLength={1000} value={note} onChange={(e) => setNote(e.target.value)} />
          <div><Button type="submit" disabled={busy}>Finish</Button></div>
        </form>
      )}
    </div>
  );
}

/**
 * While this page is open and the helper is on duty, keeps their position fresh: about every 10 seconds
 * on the way to someone, every 2 minutes otherwise. Stops when the page closes or they go off duty.
 */
export function LiveLocation({ fast, onUpdate }: { fast: boolean; onUpdate: (p: ResponderProfile) => void }) {
  const [blocked, setBlocked] = useState(false);
  useEffect(() => {
    if (!navigator.geolocation) return;
    const gap = fast ? 10_000 : 120_000;
    let last = 0;
    let waiting: { latitude: number; longitude: number; accuracyM: number } | null = null;
    // The newest reading is never dropped: one that comes too soon after the last is sent by the timer below.
    // A reading is sent once only, so an old position is never shown as a fresh one.
    const flush = () => {
      if (!waiting || Date.now() - last < gap) return;
      const point = waiting;
      waiting = null;
      last = Date.now();
      api.put<ResponderProfile>("/responder/me/location", point).then(onUpdate).catch(() => { waiting ??= point; });
    };
    const id = navigator.geolocation.watchPosition((p) => {
      setBlocked(false);
      waiting = { latitude: p.coords.latitude, longitude: p.coords.longitude, accuracyM: Math.min(100000, Math.round(p.coords.accuracy)) };
      flush();
    }, (e) => setBlocked(e.code === 1), { enableHighAccuracy: fast, maximumAge: 10_000 });
    const timer = setInterval(flush, 2000);
    return () => { navigator.geolocation.clearWatch(id); clearInterval(timer); };
  }, [fast, onUpdate]);
  return blocked
    ? <p className="text-amber-900">Location is blocked in this browser, so people can&apos;t see you coming. Allow it in the browser settings.</p>
    : <p className="text-sm text-slate-600">Your position updates by itself while this page is open and you are on duty.</p>;
}
