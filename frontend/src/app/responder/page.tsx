"use client";

import { useEffect, useState } from "react";
import { api, distanceText, formatTime, label, ResponderProfile, VisitView } from "@/lib/api";
import { RequireAuth } from "@/components/require-auth";
import { HelperSos, LiveLocation } from "@/components/helper-sos";
import { Button, Card, Checkbox, ErrorBox, Loading, Page as Frame, Select, TextArea } from "@/components/ui";

const VERIFICATION_TEXT: Record<string, string> = {
  PENDING: "Our team is checking your identity. You will start getting requests once you are verified.",
  VERIFIED: "Verified. You can go on duty.",
  SUSPENDED: "Your account is paused. Please contact the CareCircle team.",
  REJECTED: "We could not verify your account.",
};
const OUTCOMES: { code: string; text: string }[] = [
  { code: "SAFE_AND_WELL", text: "I saw them. They are safe and well" },
  { code: "NEEDS_HELP", text: "They need some help (not an emergency)" },
  { code: "EMERGENCY_SERVICES_CALLED", text: "I called 112 / emergency services" },
  { code: "NO_ANSWER_AT_DOOR", text: "Nobody answered the door" },
  { code: "WRONG_ADDRESS", text: "I couldn't find them at this address" },
];

function useCountdown(until: string) {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => { const t = setInterval(() => setNow(Date.now()), 1000); return () => clearInterval(t); }, []);
  const left = Math.max(0, Math.floor((new Date(until).getTime() - now) / 1000));
  return `${Math.floor(left / 60)}:${String(left % 60).padStart(2, "0")}`;
}

function OfferCard({ v, onChange }: { v: VisitView; onChange: (v: VisitView) => void }) {
  const left = useCountdown(v.expiresAt);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const act = async (path: string, body?: unknown) => {
    setBusy(true); setError(null);
    try { onChange(await api.post<VisitView>(`/responder/visits/${v.id}/${path}`, body ?? {})); } catch (e) { setError(e); } finally { setBusy(false); }
  };
  return (
    <div className={`rounded-[1.75rem] border-[3px] p-5 sm:p-7 ${v.priority === "CRITICAL" ? "border-alarm bg-alarm-wash" : "border-peacock bg-peacock-wash"}`} data-testid="offer-card">
      <p className="title text-3xl">{v.priority === "CRITICAL" ? "Urgent: " : ""}Welfare visit request</p>
      <p className="mt-3 text-lg text-ink">{v.reason}.</p>
      <p className="mt-1 text-lg text-ink">{v.area} · about {distanceText(v.distanceMeters)} from you (straight line) · roughly {v.etaMinutesEstimate} min</p>
      <p className="mt-4 text-lg font-semibold">Answer within <span className="tabular-nums" data-testid="countdown">{left}</span>, or we ask the next nearest responder.</p>
      <p className="mt-2 text-sm text-body">The address is shown after you accept.</p>
      <ErrorBox error={error} />
      <div className="mt-5 flex flex-wrap gap-3">
        <Button disabled={busy} onClick={() => act("accept")}>Accept, I&apos;m going</Button>
        <Button variant="secondary" disabled={busy} onClick={() => act("decline", { reason: null })}>I can&apos;t go</Button>
      </div>
    </div>
  );
}

function LiveVisitCard({ v, onChange }: { v: VisitView; onChange: (v: VisitView) => void }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const [outcome, setOutcome] = useState("SAFE_AND_WELL");
  const [note, setNote] = useState("");
  const act = async (path: string, body?: unknown) => {
    setBusy(true); setError(null);
    try { onChange(await api.post<VisitView>(`/responder/visits/${v.id}/${path}`, body ?? {})); } catch (e) { setError(e); } finally { setBusy(false); }
  };
  const address = [v.addressLine1, v.addressLine2, v.area].filter(Boolean).join(", ");
  return (
    <div className="rounded-[1.75rem] border-[3px] border-peacock bg-surface p-5 sm:p-7" data-testid="live-visit">
      <p role="alert" className="mb-5 rounded-2xl bg-alarm-wash p-4 text-alarm-ink">{v.emergencyNote} <a className="font-bold underline" href="tel:112">Call 112</a></p>
      <p className="title text-3xl">Visit {v.seniorName}</p>
      <p className="mt-2 text-xl text-ink" data-testid="visit-address">{address}</p>
      {v.accessNotes && <p className="mt-1 text-ink"><span className="font-medium">Access notes:</span> {v.accessNotes}</p>}
      <div className="mt-5 flex flex-wrap gap-3">
        {v.seniorPhone && <a className="btn btn-quiet" href={`tel:${v.seniorPhone}`}>Call {v.seniorName}</a>}
        <a className="btn btn-quiet" target="_blank" rel="noreferrer"
          href={`https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(address)}`}>Open in Maps</a>
      </div>
      <ErrorBox error={error} />
      {v.status === "ACCEPTED" && (
        <div className="mt-6 flex flex-wrap gap-3">
          <Button disabled={busy} onClick={() => act("arrive")}>I&apos;ve reached the address</Button>
          <Button variant="secondary" disabled={busy} onClick={() => act("withdraw", { reason: null })}>I can&apos;t make it after all</Button>
        </div>
      )}
      {v.status === "ARRIVED" && (
        <form className="mt-6 flex flex-col gap-4 rounded-2xl bg-sunk/60 p-4 sm:p-5" onSubmit={(e) => { e.preventDefault(); act("complete", { outcome, note: note || null }); }}>
          <p className="font-medium">Check it is the right person: ask their name. Then tell us what you found.</p>
          <Select label="What did you find?" value={outcome} onChange={(e) => setOutcome(e.target.value)}>
            {OUTCOMES.map((o) => <option key={o.code} value={o.code}>{o.text}</option>)}
          </Select>
          <TextArea label={outcome === "SAFE_AND_WELL" ? "Note (optional)" : "What happened? (required)"} maxLength={1000}
            required={outcome !== "SAFE_AND_WELL"} value={note} onChange={(e) => setNote(e.target.value)} />
          <div><Button type="submit" disabled={busy}>Send to family and care team</Button></div>
        </form>
      )}
    </div>
  );
}

function ResponderHome() {
  const [me, setMe] = useState<ResponderProfile | null>(null);
  const [visits, setVisits] = useState<VisitView[] | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [helping, setHelping] = useState(false);
  const [locBusy, setLocBusy] = useState(false);
  const [locError, setLocError] = useState<string | null>(null);

  useEffect(() => {
    let alive = true;
    const load = () => Promise.all([api.get<ResponderProfile>("/responder/me"), api.get<VisitView[]>("/responder/visits")])
      .then(([p, v]) => { if (alive) { setMe(p); setVisits(v); } })
      .catch((e) => { if (alive) setError(e); });
    void load();
    const t = setInterval(load, 10000);
    return () => { alive = false; clearInterval(t); };
  }, []);

  const updateLocation = () => {
    setLocError(null);
    if (!navigator.geolocation) { setLocError("This browser can't share location."); return; }
    setLocBusy(true);
    navigator.geolocation.getCurrentPosition(async (pos) => {
      try {
        setMe(await api.put<ResponderProfile>("/responder/me/location", {
          latitude: pos.coords.latitude, longitude: pos.coords.longitude, accuracyM: Math.round(pos.coords.accuracy),
        }));
      } catch (e) { setError(e); } finally { setLocBusy(false); }
    }, (err) => { setLocError(err.code === 1 ? "Location permission was denied. Allow it in your browser settings." : "Couldn't get your location. Try again outdoors."); setLocBusy(false); },
    { enableHighAccuracy: true, timeout: 20000, maximumAge: 0 });
  };

  const replace = (v: VisitView) => setVisits((xs) => xs?.map((x) => (x.id === v.id ? v : x)) ?? null);

  if (!me) return error ? <ErrorBox error={error} /> : <Loading />;
  const offers = visits?.filter((v) => v.status === "OFFERED") ?? [];
  const live = visits?.filter((v) => v.status === "ACCEPTED" || v.status === "ARRIVED") ?? [];
  const past = visits?.filter((v) => !["OFFERED", "ACCEPTED", "ARRIVED"].includes(v.status)) ?? [];
  const verified = me.verificationStatus === "VERIFIED";

  return (
    <div className="flex flex-col gap-6">
      <h1 className="display text-4xl sm:text-5xl">Hello, {me.organisationName ?? me.fullName.split(" ")[0]}</h1>
      <ErrorBox error={error} />
      <HelperSos onDuty={me.available} onHelping={setHelping} />
      {live.map((v) => <LiveVisitCard key={v.id} v={v} onChange={replace} />)}
      {offers.map((v) => <OfferCard key={v.id} v={v} onChange={replace} />)}

      <section className={`rounded-[2rem] p-6 transition-colors duration-500 sm:p-9 ${me.available ? "bg-peacock-deep text-white" : "bg-sunk"}`}>
        <h2 className="sr-only">Your status</h2>
        <div className="flex flex-wrap items-center justify-between gap-6">
          <div className="flex items-center gap-6">
            <span aria-hidden="true" className={`ml-2 size-5 flex-none rounded-full ${me.available ? "pulse bg-lamp text-lamp" : "bg-line-strong"}`} />
            <span className="display text-3xl sm:text-5xl">You are <strong data-testid="duty">{me.available ? "on duty" : "off duty"}</strong></span>
          </div>
          <Button variant={me.available ? "secondary" : "primary"} className="btn-lg" disabled={!verified}
            onClick={async () => { try { setMe(await api.put<ResponderProfile>("/responder/me/availability", { available: !me.available })); } catch (e) { setError(e); } }}>
            {me.available ? "Go off duty" : "Go on duty"}
          </Button>
        </div>
      </section>

      <Card title="Your details">
        <div className="flex flex-col gap-6">
          <p className={`rounded-2xl px-4 py-3 font-medium ${verified ? "bg-peacock-wash text-peacock-deep" : "bg-lamp-wash text-lamp-ink"}`} data-testid="verification">{VERIFICATION_TEXT[me.verificationStatus]}{me.verificationNote && !verified ? ` (${me.verificationNote})` : ""}</p>
          <div className="flex flex-col gap-3">
            <p>
              {me.locationUpdatedAt
                ? <>Location shared {formatTime(me.locationUpdatedAt)}{me.locationAccuracyM != null ? `, accurate to about ${me.locationAccuracyM} m` : ""}.</>
                : <>You haven&apos;t shared your location yet.</>}
              {!me.locationFresh && <span className="text-lamp-ink"> {me.kind === "HOSPITAL" ? "Share it once from the hospital, so we can find you for emergencies nearby." : "Requests only reach you if your location was shared in the last 12 hours."}</span>}
            </p>
            {me.kind === "PERSON" && me.available && <LiveLocation fast={helping} onUpdate={setMe} />}
            {locError && <p className="text-alarm-ink">{locError}</p>}
            <div><Button variant="secondary" disabled={locBusy} onClick={updateLocation}>{locBusy ? "Getting location…" : "Share my current location"}</Button></div>
          </div>
          {me.kind === "PERSON" && (
            <Checkbox label="I can take someone to hospital in my vehicle" checked={me.hasVehicle}
              onChange={async (v) => { try { setMe(await api.put<ResponderProfile>("/responder/me/vehicle", { hasVehicle: v })); } catch (e) { setError(e); } }} />
          )}
          <Select label="How far can you travel?" value={String(me.serviceRadiusKm)}
            onChange={async (e) => { try { setMe(await api.put<ResponderProfile>("/responder/me/radius", { serviceRadiusKm: Number(e.target.value) })); } catch (err) { setError(err); } }}>
            {(me.kind === "HOSPITAL" ? [5, 10, 15, 25] : [1, 2, 3, 5, 8, 10]).map((k) => <option key={k} value={k}>{k} km</option>)}
          </Select>
        </div>
      </Card>

      <Card title="Past requests (7 days)">
        {past.length === 0 ? <p className="text-soft">None yet.</p> : (
          <ul className="divide-y divide-line [&>li]:py-3">
            {past.map((v) => <li key={v.id}>{formatTime(v.offeredAt)} · {v.area} · {distanceText(v.distanceMeters)} · <strong>{label(v.status)}</strong>{v.outcome ? ` (${label(v.outcome)})` : ""}</li>)}
          </ul>
        )}
      </Card>
    </div>
  );
}

export default function ResponderPage() {
  return <Frame size="md"><RequireAuth roles={["RESPONDER"]}><ResponderHome /></RequireAuth></Frame>;
}
