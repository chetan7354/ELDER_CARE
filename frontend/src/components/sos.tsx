"use client";

import Link from "next/link";
import { ReactNode, useEffect, useRef, useState } from "react";
import { api, DevicePoint, devicePoint, distanceText, formatTime, label, SosNeed, SosView } from "@/lib/api";
import { Button, Card, ErrorBox, TextArea } from "@/components/ui";
import { SosMap } from "@/components/sos-map";

const COUNTDOWN = 5;
export const NEED_TEXT: Record<SosNeed, { title: string; hint: string }> = {
  ANYONE: { title: "Someone come to me", hint: "कोई मेरे पास आए" },
  HOSPITAL_RIDE: { title: "Take me to hospital", hint: "मुझे अस्पताल ले चलो" },
  AMBULANCE: { title: "Hospital team only", hint: "अस्पताल से मदद" },
};
const OUTCOME_TEXT: Record<string, string> = {
  HELPED_AT_PLACE: "The helper has finished helping.", REACHED_HOSPITAL: "Reached the hospital.",
  HANDED_TO_AMBULANCE: "Handed over to an ambulance.", PERSON_NOT_FOUND: "The helper could not find the person.",
  FALSE_ALARM: "Closed as a false alarm.",
};

/** Always on screen in an emergency: the phone numbers that don't depend on us. */
export function CallNow() {
  const cls = "inline-flex min-h-14 flex-1 items-center justify-center rounded-lg border-2 border-red-700 bg-white px-3 text-lg font-bold text-red-800 hover:bg-red-50 focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-red-700";
  return (
    <div className="flex gap-3">
      <a className={cls} href="tel:112">Call 112</a>
      <a className={cls} href="tel:108">Call 108</a>
    </div>
  );
}

/**
 * The one-tap button. The first press starts a short countdown so an accidental press can be stopped;
 * the phone looks for its position meanwhile, and the request goes out even if it can't find it.
 */
export function SosPress({ usesDevice, onSend }: { usesDevice: boolean; onSend: (need: SosNeed, at: DevicePoint | null) => Promise<void> }) {
  const [need, setNeed] = useState<SosNeed>("ANYONE");
  const [left, setLeft] = useState<number | null>(null);
  const [sending, setSending] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const point = useRef<Promise<DevicePoint | null> | null>(null);

  const send = async () => {
    setLeft(null); setSending(true); setError(null);
    try { await onSend(need, usesDevice ? await (point.current ?? devicePoint(8000)) : null); } catch (e) { setError(e); } finally { setSending(false); }
  };
  const sendRef = useRef(send);
  useEffect(() => { sendRef.current = send; });
  useEffect(() => {
    if (left === null) return;
    const t = setTimeout(() => { if (left <= 1) void sendRef.current(); else setLeft(left - 1); }, 1000);
    return () => clearTimeout(t);
  }, [left]);

  if (left !== null) {
    return (
      <div className="flex flex-col items-center gap-4 rounded-2xl bg-red-700 p-6 text-center text-white" role="alert">
        <p className="text-xl font-semibold">Asking for help in</p>
        <p className="text-7xl font-bold tabular-nums" data-testid="sos-countdown">{left}</p>
        <button className="min-h-16 w-full rounded-xl bg-white text-xl font-bold text-red-800" onClick={() => { point.current = null; setLeft(null); }}>
          Stop, I pressed by mistake
        </button>
        <button className="min-h-11 px-4 text-lg underline" onClick={() => void send()}>Send now</button>
      </div>
    );
  }
  return (
    <div className="flex flex-col gap-5">
      {error ? <ErrorBox error={error} /> : null}
      <button disabled={sending} data-testid="sos-press"
        onClick={() => { if (usesDevice) point.current = devicePoint(10000); setLeft(COUNTDOWN); }}
        className="mx-auto flex aspect-square w-full max-w-72 flex-col items-center justify-center rounded-full border-8 border-red-200 bg-red-700 text-white shadow-lg hover:bg-red-800 focus-visible:outline-4 focus-visible:outline-offset-4 focus-visible:outline-red-700 disabled:bg-red-900">
        <span className="text-4xl font-bold">{sending ? "Sending…" : "HELP"}</span>
        <span className="mt-1 text-2xl">मदद चाहिए</span>
      </button>
      <fieldset className="flex flex-col gap-2">
        <legend className="mb-2 font-medium">What do you need?</legend>
        {(Object.keys(NEED_TEXT) as SosNeed[]).map((n) => (
          <label key={n} className={`flex min-h-14 cursor-pointer items-center gap-3 rounded-lg border-2 bg-white px-4 py-2 ${need === n ? "border-red-700" : "border-slate-300"}`}>
            <input type="radio" name="need" className="h-5 w-5 accent-red-700" checked={need === n} onChange={() => setNeed(n)} />
            <span><span className="font-semibold">{NEED_TEXT[n].title}</span> <span className="text-slate-600">· {NEED_TEXT[n].hint}</span></span>
          </label>
        ))}
      </fieldset>
    </div>
  );
}

function useNow() {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => { const t = setInterval(() => setNow(Date.now()), 1000); return () => clearInterval(t); }, []);
  return now;
}

function ago(iso: string, now: number) {
  const s = Math.max(0, Math.round((now - new Date(iso).getTime()) / 1000));
  return s < 60 ? `${s} sec ago` : `${Math.round(s / 60)} min ago`;
}

function Headline({ tone, title, hindi, children }: { tone: "red" | "amber" | "teal"; title: string; hindi?: string; children?: ReactNode }) {
  const c = { red: "border-red-700 bg-red-50 text-red-950", amber: "border-amber-500 bg-amber-50 text-amber-950", teal: "border-teal-700 bg-teal-50 text-teal-950" }[tone];
  return (
    <div className={`rounded-xl border-2 p-4 ${c}`} role="status">
      <p className="text-2xl font-bold" data-testid="sos-status">{title}</p>
      {hindi && <p className="text-lg">{hindi}</p>}
      {children}
    </div>
  );
}

export type SosActions = {
  cancel: () => Promise<void>; findAnother: () => Promise<void>;
  /** Only when this phone is the person's own. */ shareLocation?: () => Promise<void>;
  again?: () => void;
};

/** One running emergency, for the person, their family or the care team. "me" = this is the person's own phone. */
export function SosLive({ s, me, actions }: { s: SosView; me: boolean; actions: SosActions }) {
  const now = useNow();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const [confirming, setConfirming] = useState(false);
  const run = async (f: () => Promise<void>) => { setBusy(true); setError(null); try { await f(); setConfirming(false); } catch (e) { setError(e); } finally { setBusy(false); } };
  const h = s.helper;
  const you = me ? "you" : s.personName;
  const asked = [s.askedPeople ? `${s.askedPeople} ${s.askedPeople === 1 ? "person" : "people"}` : "", s.askedHospitals ? `${s.askedHospitals} hospital${s.askedHospitals === 1 ? "" : "s"}` : ""].filter(Boolean).join(" and ");

  if (s.status === "COMPLETED" || s.status === "CANCELLED") {
    return (
      <div className="flex flex-col gap-4" data-testid="sos-live">
        <Headline tone={s.outcome === "PERSON_NOT_FOUND" ? "red" : "teal"} title={s.status === "CANCELLED" ? "Request cancelled" : "Help request finished"}>
          {s.outcome && <p className="mt-1">{OUTCOME_TEXT[s.outcome] ?? label(s.outcome)}{s.hospitalName ? ` (${s.hospitalName})` : ""}</p>}
        </Headline>
        {actions.again && <Button variant="secondary" onClick={actions.again}>I need help again</Button>}
      </div>
    );
  }
  return (
    <div className="flex flex-col gap-4" data-testid="sos-live">
      {s.status === "SEARCHING" && (
        <Headline tone="amber" title="Finding someone near you" hindi="मदद ढूँढ रहे हैं">
          <p className="mt-1" data-testid="sos-asked">{asked ? `Asked ${asked} nearby. Waiting for the first to accept.` : "Nobody nearby is on duty yet. We keep looking. Please also call 112 or 108."}</p>
          <p className="text-sm">Searching for {Math.max(0, Math.floor((now - new Date(s.createdAt).getTime()) / 60000))} min {Math.max(0, Math.floor((now - new Date(s.createdAt).getTime()) / 1000) % 60)} sec</p>
        </Headline>
      )}
      {s.status === "NO_HELPER" && (s.latitude == null ? (
        <Headline tone="red" title="We don't know where to send help" hindi="लोकेशन नहीं मिली">
          <p className="mt-1">{actions.shareLocation ? "Allow location on this phone, or call 112 now." : "No home location is saved and the phone did not send one. Call them and call 112 now."}</p>
        </Headline>
      ) : (
        <Headline tone="red" title="No helper found yet" hindi="अभी कोई नहीं मिला, 112 पर कॉल करें">
          <p className="mt-1">Please call 112 or 108 now. {asked ? `The ${asked} we asked can still accept.` : ""}</p>
        </Headline>
      ))}
      {h && (
        <>
          <Headline tone="teal"
            title={s.status === "ASSIGNED" ? `${h.name} is coming to ${you}` : s.status === "ARRIVED" ? `${h.name} is with ${you}` : `Going to ${s.hospitalName ?? "hospital"}`}
            hindi={s.status === "ASSIGNED" ? "मदद आ रही है" : s.status === "ARRIVED" ? "मदद पहुँच गई" : "अस्पताल जा रहे हैं"}>
            {s.status === "ASSIGNED" && (
              <p className="mt-1 text-lg" data-testid="sos-eta">
                {distanceText(h.distanceMeters)} away · about {h.etaMinutesEstimate} min
                <span className="block text-sm">Estimate, straight-line distance{h.locationUpdatedAt ? ` · position from ${ago(h.locationUpdatedAt, now)}` : h.kind === "HOSPITAL" ? " from the hospital" : ""}</span>
              </p>
            )}
          </Headline>
          <div className="flex items-center justify-between gap-3 rounded-xl border-2 border-slate-300 bg-white p-4">
            <div>
              <p className="font-semibold">Safety code</p>
              <p className="text-sm text-slate-600">Ask the helper for this code before letting them in.</p>
            </div>
            <p className="text-4xl font-bold tracking-widest" data-testid="safety-code">{s.safetyCode}</p>
          </div>
          <a className="inline-flex min-h-14 items-center justify-center rounded-lg bg-teal-700 px-4 text-lg font-bold text-white hover:bg-teal-800" href={`tel:${h.phone}`}>Call {h.name}</a>
        </>
      )}
      {s.latitude != null && s.longitude != null && s.status !== "TO_HOSPITAL" && s.status !== "ARRIVED" && (
        <LiveMap s={s} />
      )}
      <ErrorBox error={error} />
      <CallNow />
      <div className="flex flex-wrap gap-2">
        {actions.shareLocation && s.latitude == null && <Button disabled={busy} onClick={() => run(actions.shareLocation!)}>{busy ? "Getting location…" : "Send my location"}</Button>}
        {s.status === "NO_HELPER" && s.latitude != null && actions.again && <Button disabled={busy} onClick={actions.again}>Search again</Button>}
        {s.status === "ASSIGNED" && <Button variant="secondary" disabled={busy} onClick={() => run(actions.findAnother)}>Not coming? Find someone else</Button>}
        {!confirming ? <Button variant="secondary" disabled={busy} onClick={() => setConfirming(true)}>Cancel request</Button> : (
          <div className="flex w-full flex-wrap items-center gap-2 rounded-lg border border-slate-300 bg-white p-3">
            <span className="font-medium">{me ? "Are you safe now? The helper will be told not to come." : "Are they safe now? The helper will be told not to come."}</span>
            <Button variant="danger" disabled={busy} onClick={() => run(actions.cancel)}>Yes, cancel</Button>
            <Button disabled={busy} onClick={() => setConfirming(false)}>No, keep it</Button>
          </div>
        )}
      </div>
    </div>
  );
}

function LiveMap({ s }: { s: SosView }) {
  const h = s.helper;
  return <SosMap person={{ lat: s.latitude!, lng: s.longitude! }} helper={h?.latitude != null && h.longitude != null ? { lat: h.latitude, lng: h.longitude } : null} />;
}

/** Family home and alert page: any emergency running now, one tap away. */
export function ActiveSosBanner({ seniorId }: { seniorId?: string }) {
  const [items, setItems] = useState<SosView[]>([]);
  useEffect(() => {
    let alive = true;
    const load = () => api.get<SosView[]>("/sos/active").then((x) => { if (alive) setItems(x); }).catch(() => undefined);
    void load();
    const t = setInterval(load, 8000);
    return () => { alive = false; clearInterval(t); };
  }, []);
  return items.filter((s) => !seniorId || s.seniorId === seniorId).map((s) => (
    <Link key={s.id} href={s.seniorId ? `/emergency?for=${s.seniorId}` : "/emergency"} data-testid="active-sos"
      className="block rounded-xl border-2 border-red-700 bg-red-700 p-4 text-white hover:bg-red-800">
      <span className="block text-lg font-bold">Emergency: {s.source === "SELF" ? "your request" : s.personName}</span>
      <span className="block">{s.helper ? `${s.helper.name} accepted. ` : s.status === "SEARCHING" ? "Finding a helper. " : "No helper yet. "}Follow live →</span>
    </Link>
  ));
}

/** Care team: running emergencies first, then the last 24 hours. */
export function OpsSosList() {
  const [items, setItems] = useState<SosView[] | null>(null);
  const [error, setError] = useState<unknown>(null);
  useEffect(() => {
    let alive = true;
    const load = () => api.get<SosView[]>("/ops/sos").then((x) => { if (alive) { setItems(x); setError(null); } }).catch((e) => { if (alive) setError(e); });
    void load();
    const t = setInterval(load, 5000);
    return () => { alive = false; clearInterval(t); };
  }, []);
  const replace = (v: SosView) => setItems((xs) => xs?.map((x) => (x.id === v.id ? v : x)) ?? null);
  const open = items?.filter((s) => !s.endedAt).length ?? 0;
  return (
    <Card title={`Emergency requests (${open} open)`}>
      <ErrorBox error={error} />
      {items?.length === 0 && <p className="text-slate-600">None in the last 24 hours.</p>}
      <ul className="flex flex-col gap-3">{items?.map((s) => <OpsSosRow key={s.id} s={s} onChange={replace} />)}</ul>
    </Card>
  );
}

function OpsSosRow({ s, onChange }: { s: SosView; onChange: (v: SosView) => void }) {
  const [note, setNote] = useState("");
  const [error, setError] = useState<unknown>(null);
  return (
    <li className={`rounded-lg border-2 p-4 ${s.endedAt ? "border-slate-200" : s.helper ? "border-teal-700" : "border-red-700 bg-red-50"}`} data-testid="ops-sos">
      <p className="font-semibold">{s.personName} · {label(s.status)} · {NEED_TEXT[s.need].title}</p>
      <p className="text-sm text-slate-700">
        {s.reference} · {formatTime(s.createdAt)} · people asked: {s.askedPeople}, hospitals asked: {s.askedHospitals}
        {s.contactPhone && <> · <a className="underline" href={`tel:${s.contactPhone}`}>{s.contactPhone}</a></>}
        {s.latitude != null && <> · <a className="underline" target="_blank" rel="noreferrer" href={`https://www.google.com/maps/search/?api=1&query=${s.latitude},${s.longitude}`}>Map</a></>}
        {s.incidentId && <> · <Link className="underline" href={`/ops/incidents/${s.incidentId}`}>Alert</Link></>}
        {s.outcome ? ` · ${label(s.outcome)}` : ""}
      </p>
      {s.helper && <p className="text-sm">Helper: {s.helper.name} · <a className="underline" href={`tel:${s.helper.phone}`}>{s.helper.phone}</a> · accepted {formatTime(s.helper.acceptedAt)}{s.helper.arrivedAt ? ` · arrived ${formatTime(s.helper.arrivedAt)}` : ` · ${distanceText(s.helper.distanceMeters)} away`}</p>}
      <ErrorBox error={error} />
      {!s.endedAt && (
        <details className="mt-2">
          <summary className="cursor-pointer text-sm font-medium">Close this request</summary>
          <form className="mt-2 flex flex-col gap-2" onSubmit={async (e) => { e.preventDefault(); setError(null); try { onChange(await api.post<SosView>(`/ops/sos/${s.id}/close`, { note })); } catch (x) { setError(x); } }}>
            <TextArea label="Why is this request being closed?" required maxLength={1000} value={note} onChange={(e) => setNote(e.target.value)} />
            <div><Button type="submit" variant="danger" disabled={!note.trim()}>Close and release the helper</Button></div>
          </form>
        </details>
      )}
    </li>
  );
}
