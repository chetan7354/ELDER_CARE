"use client";

import Link from "next/link";
import { FormEvent, ReactNode, useCallback, useEffect, useState } from "react";
import { api, Mood, MoodEntry, MoodSaved, WELLNESS_NOTICE_VERSION, WellnessView } from "@/lib/api";
import { CrisisCard } from "./crisis";
import { Button, Checkbox, ErrorBox, LinkButton, Loading, TextArea } from "./ui";

const eyes = <><circle cx="16" cy="20" r="2" fill="currentColor" stroke="none" /><circle cx="32" cy="20" r="2" fill="currentColor" stroke="none" /></>;
/** The words after saving never judge, diagnose or promise. */
const MOODS: Record<Mood, { text: string; reply: string; face: ReactNode }> = {
  HAPPY: { text: "Happy", reply: "Lovely to hear. Enjoy it.", face: <>{eyes}<path d="M15 29c4.5 6 13.5 6 18 0" /></> },
  NEUTRAL: { text: "Neutral", reply: "Thanks for checking in.", face: <>{eyes}<path d="M17 31h14" /></> },
  SAD: { text: "Sad", reply: "Sorry today feels heavy. Be gentle with yourself.", face: <>{eyes}<path d="M16 34c4-5 12-5 16 0" /></> },
  STRESSED: { text: "Stressed", reply: "That sounds like a lot. One small thing at a time is enough.", face: <><path d="m13 18 6 3m16-3-6 3" /><path d="m15 32 4-3 4 3 4-3 4 3 3-2" /></> },
  ANXIOUS: { text: "Anxious", reply: "Try letting each breath out a little slower than you take it in.", face: <><path d="M13 16c2-2 4-2 6-1m16 1c-2-2-4-2-6-1" />{eyes}<circle cx="24" cy="32" r="3" /></> },
  LONELY: { text: "Lonely", reply: "Is there someone you could call today, even for five minutes?", face: <><path d="M13 20c1.5 2 4.5 2 6 0m10 0c1.5 2 4.5 2 6 0" /><path d="M19 32c3-2 7-2 10 0" /></> },
};
const ORDER = Object.keys(MOODS) as Mood[];

function Face({ mood, className = "size-11" }: { mood: Mood; className?: string }) {
  return (
    <svg aria-hidden="true" viewBox="0 0 48 48" className={className} fill="none" stroke="currentColor" strokeWidth="2.6" strokeLinecap="round" strokeLinejoin="round">
      <circle cx="24" cy="24" r="20" />{MOODS[mood].face}
    </svg>
  );
}

const day = (d: Date) => `${d.getFullYear()}-${d.getMonth()}-${d.getDate()}`;
const clock = (iso: string) => new Date(iso).toLocaleTimeString(undefined, { hour: "numeric", minute: "2-digit" });

/** Asked once, before anything is kept. */
function PrivacyNote({ onAgreed }: { onAgreed: () => Promise<void> }) {
  const [adult, setAdult] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  async function agree(e: FormEvent) {
    e.preventDefault(); setBusy(true); setError(null);
    try { await api.post("/me/wellness/consent", { noticeVersion: WELLNESS_NOTICE_VERSION, adult }); await onAgreed(); }
    catch (err) { setError(err); } finally { setBusy(false); }
  }
  return (
    <form onSubmit={agree} className="flex flex-col gap-4" data-testid="wellness-consent">
      <p className="text-lg text-body">A small daily check-in with yourself. Before you start:</p>
      <ul className="flex list-disc flex-col gap-1.5 pl-5 text-body marker:text-peacock">
        <li>We keep the mood you pick, any note you add, and the time, so you can look back.</li>
        <li>No page shows it to your family, helpers, the care team or the owner.</li>
        <li>It isn&apos;t medical advice, and nobody is watching it for emergencies.</li>
        <li>You can stop and erase it all at any time from Profile.</li>
      </ul>
      <Checkbox label="I am 18 or older, and I agree to this" checked={adult} onChange={setAdult} />
      <ErrorBox error={error} />
      <div><Button type="submit" disabled={!adult || busy}>{busy ? "Starting…" : "Start"}</Button></div>
    </form>
  );
}

function LastSevenDays({ moods, onDelete }: { moods: MoodEntry[]; onDelete: (id: string) => void }) {
  const days = Array.from({ length: 7 }, (_, i) => { const d = new Date(); d.setDate(d.getDate() - 6 + i); return d; });
  return (
    <details className="border-t border-line pt-4">
      <summary className="min-h-11 content-center font-semibold text-peacock-deep">Your last 7 days</summary>
      <ol className="mt-3 grid grid-cols-7 gap-1 text-center">
        {days.map((d) => {
          const last = moods.find((m) => day(new Date(m.createdAt)) === day(d));
          return (
            <li key={day(d)} className="flex flex-col items-center gap-1 text-sm text-soft">
              {last ? <span className="text-peacock"><Face mood={last.mood} className="size-9" /></span> : <span aria-hidden="true" className="size-9 rounded-full border-2 border-dashed border-line-strong" />}
              <span aria-hidden="true">{d.toLocaleDateString(undefined, { weekday: "short" })}</span>
              <span className="sr-only">{d.toLocaleDateString(undefined, { weekday: "long" })}: {last ? MOODS[last.mood].text : "no check-in"}</span>
            </li>
          );
        })}
      </ol>
      <ul className="mt-4 divide-y divide-line">
        {moods.map((m) => (
          <li key={m.id} className="flex items-start justify-between gap-3 py-2.5">
            <p className="min-w-0 break-words">
              <strong>{MOODS[m.mood].text}</strong> <span className="text-soft">{new Date(m.createdAt).toLocaleDateString(undefined, { weekday: "short", day: "numeric", month: "short" })}, {clock(m.createdAt)}</span>
              {m.note && <span className="block text-body">{m.note}</span>}
            </p>
            <button onClick={() => onDelete(m.id)} className="link min-h-11 flex-none px-2" aria-label={`Delete ${MOODS[m.mood].text}, ${clock(m.createdAt)}`}>Delete</button>
          </li>
        ))}
      </ul>
    </details>
  );
}

export function MoodCard() {
  const [view, setView] = useState<WellnessView | null>(null);
  const [picked, setPicked] = useState<Mood | null>(null);
  const [note, setNote] = useState("");
  const [saved, setSaved] = useState<MoodSaved | null>(null);
  const [again, setAgain] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  const load = useCallback(() => api.get<WellnessView>("/me/wellness?days=7").then((v) => { setView(v); setError(null); }).catch(setError), []);
  useEffect(() => { void load(); }, [load]);

  async function save(e: FormEvent) {
    e.preventDefault(); setBusy(true); setError(null);
    try {
      const s = await api.post<MoodSaved>("/me/wellness/moods", { mood: picked, note: note.trim() || null });
      setSaved(s); setPicked(null); setNote(""); setAgain(false);
      await load();
    } catch (err) { setError(err); } finally { setBusy(false); }
  }
  async function remove(id: string) {
    setError(null);
    try { await api.del(`/me/wellness/moods/${id}`); if (saved?.entry.id === id) setSaved(null); await load(); } catch (err) { setError(err); }
  }

  const latest = view?.moods.find((m) => day(new Date(m.createdAt)) === day(new Date()));
  const asking = view?.consented && (!latest || again);
  return (
    <section aria-labelledby="mood-title" className="min-w-0 rounded-[2rem] border border-line bg-surface p-5 sm:p-8" data-testid="mood-card">
      <h2 id="mood-title" className="title text-2xl sm:text-3xl">How are you feeling today?</h2>
      <div className="mt-4 flex flex-col gap-5">
        <ErrorBox error={error} />
        {!view && !error && <Loading />}
        {!view && !!error && <div><Button variant="secondary" onClick={() => { setError(null); void load(); }}>Try again</Button></div>}
        {view && !view.consented && <PrivacyNote onAgreed={load} />}
        {asking && (
          <form onSubmit={save} className="flex flex-col gap-5">
            <fieldset className="grid grid-cols-3 gap-2 sm:grid-cols-6 sm:gap-3">
              <legend className="sr-only">Pick one</legend>
              {ORDER.map((m) => (
                <label key={m} className={`relative flex min-h-24 cursor-pointer flex-col items-center justify-center gap-1.5 rounded-3xl border-2 p-2 font-semibold transition-colors has-[:focus-visible]:outline-3 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-peacock ${picked === m ? "border-peacock bg-peacock-wash text-peacock-deep" : "border-line bg-white text-body hover:border-line-strong"}`}>
                  <input type="radio" name="mood" value={m} checked={picked === m} onChange={() => setPicked(m)} className="absolute inset-0 cursor-pointer opacity-0" />
                  <Face mood={m} />{MOODS[m].text}
                </label>
              ))}
            </fieldset>
            {picked && (
              <>
                <TextArea label="Anything you want to note? (optional)" rows={2} maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} hint="No page shows this to anyone else." />
                <div><Button type="submit" className="btn-lg" disabled={busy}>{busy ? "Saving…" : "Save"}</Button></div>
              </>
            )}
          </form>
        )}
        {view?.consented && latest && !again && (
          saved?.support === "CRISIS" ? <CrisisCard /> : (
            <div className="flex flex-col gap-4">
              <div className="flex items-center gap-4" role="status" data-testid="mood-today">
                <span className="text-peacock"><Face mood={latest.mood} className="size-16" /></span>
                <p><span className="title block text-xl">{MOODS[latest.mood].text}, {clock(latest.createdAt)}</span><span className="text-lg text-body">{MOODS[latest.mood].reply}</span></p>
              </div>
              {saved?.support === "EMERGENCY" && (
                <div role="alert" className="flex flex-col items-start gap-3 rounded-2xl bg-alarm-wash p-5 text-alarm-ink">
                  <p className="text-lg font-semibold">What you wrote may need help right now. For a medical emergency call <a className="underline underline-offset-4" href="tel:112">112</a>.</p>
                  <LinkButton href="/emergency" variant="alarm">Open Emergency</LinkButton>
                </div>
              )}
            </div>
          )
        )}
        {view?.consented && latest && !again && <div><Button variant="secondary" onClick={() => { setSaved(null); setAgain(true); }}>Check in again</Button></div>}
        {view?.consented && view.moods.length > 0 && <LastSevenDays moods={view.moods} onDelete={remove} />}
        <p className="text-soft">Having a very hard time? <Link href="/support" className="link">Talk to someone now</Link></p>
      </div>
    </section>
  );
}
