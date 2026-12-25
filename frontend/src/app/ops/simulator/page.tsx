"use client";

import { Fragment, useEffect, useRef, useState } from "react";
import { api, CheckinView, ConversationTurn, SeniorSummary, SimCall, formatTime, label } from "@/lib/api";
import { RequireAuth } from "@/components/require-auth";
import { BackLink, Button, Card, Checkbox, ErrorBox, Page as Frame, PageTitle, Select } from "@/components/ui";
import { CheckinItem } from "@/components/checkins";

type Status = { mode: string; telephonyOutage: boolean; note: string };
type Line = { who: "ai" | "parent"; text: string; emergency?: boolean };

const NOT_ANSWERED: [string, string][] = [
  ["NO_ANSWER", "Don't answer"], ["BUSY", "Busy"], ["REJECTED", "Reject call"], ["SWITCHED_OFF", "Phone switched off"],
  ["NETWORK_FAILURE", "Network failure"], ["INVALID_NUMBER", "Invalid number"], ["VOICEMAIL", "Voicemail picks up"],
];

/* Browser speech APIs: free, on-device or browser-provided. Optional; text input always works. */
type Recognition = { lang: string; interimResults: boolean; start(): void; stop(): void;
  onresult: ((e: { results: ArrayLike<ArrayLike<{ transcript: string }>> }) => void) | null; onend: (() => void) | null; onerror: (() => void) | null };
function getRecognition(): (new () => Recognition) | null {
  if (typeof window === "undefined") return null;
  const w = window as unknown as Record<string, unknown>;
  return (w.SpeechRecognition ?? w.webkitSpeechRecognition ?? null) as (new () => Recognition) | null;
}
function speak(text: string, lang: string, enabled: boolean) {
  if (!enabled || typeof window === "undefined" || !("speechSynthesis" in window)) return;
  const u = new SpeechSynthesisUtterance(text);
  u.lang = lang === "ENGLISH" ? "en-IN" : "hi-IN";
  u.rate = 0.95;
  window.speechSynthesis.cancel();
  window.speechSynthesis.speak(u);
}

function CallPanel({ call, voice, onChange, onEnded, onDismiss }:
  { call: SimCall; voice: boolean; onChange: () => void; onEnded: (c: SimCall) => void; onDismiss: (id: string) => void }) {
  const [lines, setLines] = useState<Line[]>([]);
  const [text, setText] = useState("");
  const [busy, setBusy] = useState(false);
  const [ended, setEnded] = useState(false);
  const [listening, setListening] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const rec = useRef<Recognition | null>(null);
  const base = `/simulator/calls/${encodeURIComponent(call.callId)}`;

  const turn = async (t: ConversationTurn) => {
    setLines((l) => [...l, { who: "ai", text: t.aiText, emergency: t.emergency }]);
    speak(t.aiText, call.language, voice);
    if (t.ended) {
      // The AI said goodbye: the simulated line hangs up and sends the same "completed" status a real provider would.
      await api.post(`${base}/events`, { event: "COMPLETED" });
      setEnded(true);
      onEnded(call);
      onChange();
    }
  };
  const run = async (fn: () => Promise<void>) => {
    setBusy(true); setError(null);
    try { await fn(); } catch (e) { setError(e); } finally { setBusy(false); }
  };
  const event = (ev: string) => run(async () => { await api.post(`${base}/events`, { event: ev }); onChange(); });
  const answer = () => run(async () => {
    await api.post(`${base}/events`, { event: "ANSWERED" });
    await turn(await api.post<ConversationTurn>(`${base}/conversation`));
  });
  const say = (msg: string) => run(async () => {
    const m = msg.trim();
    if (!m) return;
    setLines((l) => [...l, { who: "parent", text: m }]);
    setText("");
    await turn(await api.post<ConversationTurn>(`${base}/say`, { text: m }));
  });
  const Rec = getRecognition();
  const mic = () => {
    if (!Rec) return;
    if (listening) { rec.current?.stop(); return; }
    const r = new Rec();
    r.lang = call.language === "ENGLISH" ? "en-IN" : "hi-IN";
    r.interimResults = false;
    r.onresult = (e) => { const t = e.results[0]?.[0]?.transcript ?? ""; if (t) say(t); };
    r.onend = () => setListening(false);
    r.onerror = () => setListening(false);
    rec.current = r;
    setListening(true);
    r.start();
  };

  const answered = !!call.answeredAt || lines.length > 0;
  return (
    <li className="rounded-3xl bg-night p-5 text-white sm:p-6" data-testid="sim-call">
      <div className="mb-3 flex flex-wrap items-baseline justify-between gap-2">
        <p className="title flex items-center gap-4 text-2xl"><span aria-hidden="true" className={`size-3.5 rounded-full bg-lamp text-lamp ${!answered ? "pulse" : ""}`} />Simulated call to {call.seniorName}</p>
        <p className="text-white/75">{label(call.slot)} check-in · attempt {call.attemptNumber} · rang at {formatTime(call.requestedAt)}</p>
      </div>
      {!answered && (
        <div className="flex flex-col gap-3">
          <p className="text-lg">The phone is ringing. What does the parent do?</p>
          <div className="flex flex-wrap gap-2">
            <Button onClick={answer} disabled={busy}>Answer the call</Button>
            {NOT_ANSWERED.map(([ev, text]) => <Button key={ev} variant="secondary" onClick={() => event(ev)} disabled={busy}>{text}</Button>)}
          </div>
        </div>
      )}
      {answered && (
        <div className="flex flex-col gap-3">
          {call.conversationStarted && lines.length === 0 && (
            <p className="text-white/80">This call was answered in another tab. Continue it there, or hang up.</p>
          )}
          <ol className="flex max-h-96 flex-col gap-2 overflow-y-auto" aria-live="polite">
            {lines.map((l, i) => (
              <li key={i} className={`max-w-[85%] animate-[rise_280ms_var(--ease-settle)] rounded-3xl px-4 py-3 text-ink ${l.who === "ai" ? "self-start rounded-bl-md bg-peacock-wash" : "self-end rounded-br-md bg-surface"} ${l.emergency ? "border-2 border-alarm" : ""}`}>
                <span className="block text-sm font-semibold text-soft">{l.who === "ai" ? "AI companion" : "Parent (you)"}</span>
                {l.text}
                {l.emergency && <span className="mt-1 block text-sm font-semibold text-alarm-ink">Flagged as a possible emergency. The care team has been alerted.</span>}
              </li>
            ))}
          </ol>
          {!ended && (
            <form className="flex flex-wrap gap-2" onSubmit={(e) => { e.preventDefault(); say(text); }}>
              <label className="sr-only" htmlFor={`say-${call.callId}`}>What the parent says</label>
              <input id={`say-${call.callId}`} value={text} onChange={(e) => setText(e.target.value)} maxLength={1000}
                placeholder="Type what the parent says, e.g. 'haan theek hoon, dawai le li'"
                className="field w-auto min-w-0 flex-1 basis-64" />
              <Button type="submit" disabled={busy || !text.trim()}>Send</Button>
              {Rec && <Button type="button" variant="secondary" onClick={mic} disabled={busy}>{listening ? "Stop mic" : "Speak"}</Button>}
              <Button type="button" variant="danger" onClick={() => event("COMPLETED")} disabled={busy}>Hang up</Button>
            </form>
          )}
          {ended && (
            <div className="flex flex-wrap items-center gap-3">
              <p className="text-lg font-semibold">Call ended.</p>
              <Button variant="secondary" onClick={() => onDismiss(call.callId)}>Close</Button>
            </div>
          )}
        </div>
      )}
      <div className="mt-3"><ErrorBox error={error} /></div>
    </li>
  );
}

function Simulator() {
  const [status, setStatus] = useState<Status | null>(null);
  const [calls, setCalls] = useState<SimCall[]>([]);
  const [endedCalls, setEndedCalls] = useState<SimCall[]>([]);
  const [seniors, setSeniors] = useState<SeniorSummary[]>([]);
  const [seniorId, setSeniorId] = useState("");
  const [slot, setSlot] = useState("MORNING");
  const [checkins, setCheckins] = useState<CheckinView[]>([]);
  const [voice, setVoice] = useState(true);
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);

  // Keep a finished conversation on screen until it is closed, so its transcript doesn't vanish on the next poll.
  const shown = [...calls, ...endedCalls.filter((e) => !calls.some((c) => c.callId === e.callId))];
  const active = seniors.filter((s) => s.status === "ACTIVE");
  const selected = seniorId || active[0]?.id || "";

  const [tick, setTick] = useState(0);
  const refresh = () => setTick((n) => n + 1);

  useEffect(() => { api.get<SeniorSummary[]>("/seniors").then(setSeniors).catch(setError); }, []);
  useEffect(() => {
    let alive = true;
    const load = async () => {
      try {
        const [st, cs] = await Promise.all([api.get<Status>("/simulator/status"), api.get<SimCall[]>("/simulator/calls")]);
        const ck = selected ? await api.get<CheckinView[]>(`/seniors/${selected}/checkins?days=1`) : [];
        if (!alive) return;
        setStatus(st); setCalls(cs); setCheckins(ck.filter((c) => c.state !== "SCHEDULED"));
      } catch (e) { if (alive) setError(e); }
    };
    void load();
    const t = setInterval(load, 2000);
    return () => { alive = false; clearInterval(t); };
  }, [selected, tick]);

  const act = async (fn: () => Promise<unknown>) => {
    setBusy(true); setError(null);
    try { await fn(); refresh(); } catch (e) { setError(e); } finally { setBusy(false); }
  };

  return (
    <div className="flex flex-col gap-6">
      <div><BackLink href="/ops">← Operations</BackLink><PageTitle title="Phone simulator" /></div>
      <div role="note" className="rounded-[1.75rem] bg-lamp-wash p-5 text-lamp-ink sm:p-6">
        <p className="text-xl font-bold">SIMULATION · test mode</p>
        <p>No real phone calls are made. You play the parent. Everything after the phone line (retries, transcripts, safety rules, care-team alerts) is the real system, and every result is labelled as coming from the simulator.</p>
      </div>
      <ErrorBox error={error} />

      <Card title="Start a check-in now">
        {active.length === 0 ? (
          <p className="text-soft">No senior has check-ins allowed yet. Record a parent&apos;s consent first (Care operations → Consent calls to make).</p>
        ) : (
          <div className="flex flex-wrap items-end gap-3">
            <Select label="Senior" value={selected} onChange={(e) => setSeniorId(e.target.value)}>
              {active.map((s) => <option key={s.id} value={s.id}>{s.fullName} ({s.city})</option>)}
            </Select>
            <Select label="Which check-in" value={slot} onChange={(e) => setSlot(e.target.value)}>
              <option value="MORNING">Morning</option><option value="AFTERNOON">Afternoon</option><option value="EVENING">Evening</option>
            </Select>
            <Button disabled={busy || !selected} onClick={() => act(() => api.post("/simulator/checkins", { seniorId: selected, slot }))}>Ring the phone</Button>
          </div>
        )}
      </Card>

      <Card title="Ringing and active calls" actions={
        <Checkbox label="Speak AI replies aloud" checked={voice} onChange={setVoice} />}>
        {shown.length === 0 ? <p className="text-soft">No phone is ringing right now.</p> : (
          <ul className="flex flex-col gap-4">{shown.map((c) => (
            <CallPanel key={c.callId} call={c} voice={voice} onChange={refresh}
              onEnded={(x) => setEndedCalls((l) => [...l, x])}
              onDismiss={(id) => setEndedCalls((l) => l.filter((x) => x.callId !== id))} />
          ))}</ul>
        )}
      </Card>

      {selected && (
        <Card title="Today's check-ins for this senior">
          {checkins.length === 0 ? <p className="text-soft">None started today.</p> : (
            <ul className="flex flex-col divide-y divide-line">
              {checkins.map((c) => (
                <Fragment key={c.id}>
                  <CheckinItem c={c} />
                  {c.state === "RETRY_WAIT" && (
                    <li><Button variant="secondary" disabled={busy} onClick={() => act(() => api.post(`/simulator/checkins/${c.id}/fast-forward`))}>
                      Skip the wait: retry now
                    </Button></li>
                  )}
                </Fragment>
              ))}
            </ul>
          )}
        </Card>
      )}

      <Card title="Failure drills">
        <div className="flex flex-wrap items-center gap-3">
          <p className="text-body">Telephony provider: <strong>{status ? (status.telephonyOutage ? "DOWN (simulated outage)" : "working") : "…"}</strong></p>
          {status && (
            <Button variant={status.telephonyOutage ? "primary" : "danger"} disabled={busy}
              onClick={() => act(() => api.put("/simulator/outage", { down: !status.telephonyOutage }))}>
              {status.telephonyOutage ? "End the outage" : "Simulate a provider outage"}
            </Button>
          )}
        </div>
        <p className="mt-2 text-sm text-soft">During an outage, calls can&apos;t be placed. The system keeps retrying and, if it still can&apos;t reach the parent, raises it for the care team instead of dropping it.</p>
      </Card>
    </div>
  );
}

export default function Page() {
  return <Frame><RequireAuth roles={["OPS_AGENT", "ADMIN"]}><Simulator /></RequireAuth></Frame>;
}
