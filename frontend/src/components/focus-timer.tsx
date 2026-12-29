"use client";

import { useEffect, useRef, useState } from "react";
import { api } from "@/lib/api";
import { Button, Card, ErrorBox } from "./ui";

/** "id" is made at the start, so a session saved twice is counted once. */
type Running = { id: string; kind: "focus" | "break"; minutes: number; endsAt: number };
const LENGTHS = [15, 25, 45];
const BREAK_MINUTES = 5;
/** Coming back later than this after the end, we can't say the time was spent focusing. */
const LATE_MS = 30 * 60_000;

const clock = (ms: number) => { const s = Math.max(0, Math.ceil(ms / 1000)); return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`; };

function restore(key: string): Running | null {
  try { return JSON.parse(localStorage.getItem(key) ?? "null"); } catch { return null; }
}

/**
 * The end time is kept in this browser, so the timer survives a reload or a visit to another page.
 * A reminder shows on the page; a closed or sleeping phone is not woken.
 */
export function FocusTimer({ userId, minutesToday, onSaved }: { userId: string; minutesToday: number; onSaved: () => Promise<void> }) {
  const key = `focus-timer:${userId}`;
  const [length, setLength] = useState(25);
  const [running, setRunning] = useState<Running | null>(() => restore(key));
  const [now, setNow] = useState(() => Date.now());
  const [ended, setEnded] = useState<"focus" | "break" | "late" | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [unsaved, setUnsaved] = useState<Running | null>(null);
  const finishing = useRef<string | null>(null);

  function keep(r: Running | null) {
    if (r) localStorage.setItem(key, JSON.stringify(r)); else localStorage.removeItem(key);
    setRunning(r);
  }
  function start(kind: Running["kind"], minutes: number) {
    const at = Date.now();
    setNow(at); setEnded(null); setError(null);
    keep({ id: crypto.randomUUID(), kind, minutes, endsAt: at + minutes * 60_000 });
  }
  async function save(r: Running) {
    setError(null);
    try { await api.post("/me/breakfree/focus", { id: r.id, minutes: r.minutes }); setUnsaved(null); await onSaved(); }
    catch (e) { setUnsaved(r); setError(e); }
  }

  useEffect(() => {
    if (!running) return;
    const tick = () => {
      const at = Date.now();
      setNow(at);
      if (at < running.endsAt || finishing.current === running.id) return;
      finishing.current = running.id;
      keep(null);
      if (running.kind === "break") return setEnded("break");
      if (at - running.endsAt > LATE_MS) return setEnded("late");
      setEnded("focus");
      void save(running);
    };
    const t = setInterval(tick, 500);
    return () => clearInterval(t);
    // eslint-disable-next-line react-hooks/exhaustive-deps -- keep and save only use props that stay the same while a timer runs
  }, [running]);

  const left = running ? running.endsAt - now : length * 60_000;
  const share = running ? Math.min(1, Math.max(0, left / (running.minutes * 60_000))) : 1;
  return (
    <Card title="Focus timer">
      <div className="flex flex-col items-center gap-5 sm:flex-row sm:gap-8">
        <div className="relative size-44 flex-none" data-testid="focus-clock">
          <svg aria-hidden="true" viewBox="0 0 100 100" className="size-full -rotate-90" fill="none" strokeWidth="7">
            <circle cx="50" cy="50" r="45" className="stroke-line" />
            <circle cx="50" cy="50" r="45" pathLength="1" strokeDasharray="1" strokeDashoffset={1 - share} strokeLinecap="butt" className={running?.kind === "break" ? "stroke-lamp" : "stroke-peacock"} />
          </svg>
          <p className="absolute inset-0 grid place-content-center text-center" role="timer">
            <span className="display text-4xl tabular-nums">{clock(left)}</span>
            {running && <span className="text-soft">{running.kind === "break" ? "Break" : "Focus"}</span>}
          </p>
        </div>
        <div className="flex w-full min-w-0 flex-col gap-4 max-sm:items-center max-sm:text-center">
          <div role="status">
            {ended === "focus" && <p className="text-lg"><strong>Well done, time for a short break.</strong> Stand up, stretch or drink some water.</p>}
            {ended === "break" && <p className="text-lg"><strong>Break over.</strong> Start again whenever you are ready.</p>}
            {ended === "late" && <p className="text-lg">Your last session ended while you were away, so we didn&apos;t count it. Start a new one whenever you like.</p>}
            {!ended && !running && <p className="text-lg text-body">Pick one thing, put other apps away, and give it a little time.</p>}
            {running?.kind === "focus" && <p className="text-lg text-body">Just this one thing for now. Keep this page open to see when your break starts.</p>}
            {running?.kind === "break" && <p className="text-lg text-body">Rest your eyes. Try a break without your phone.</p>}
          </div>
          <ErrorBox error={error} />
          {unsaved && <div><Button onClick={() => save(unsaved)}>Try saving again</Button></div>}
          {!running && (
            <>
              <fieldset className="flex flex-wrap gap-2 max-sm:justify-center">
                <legend className="sr-only">Minutes</legend>
                {LENGTHS.map((m) => (
                  <label key={m} className={`relative inline-flex min-h-11 cursor-pointer items-center rounded-full border-[1.5px] px-4 font-semibold transition-colors has-[:focus-visible]:outline-3 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-peacock ${length === m ? "border-peacock bg-peacock-wash text-peacock-deep" : "border-line-strong bg-white text-body"}`}>
                    <input type="radio" name="focus-length" checked={length === m} onChange={() => setLength(m)} className="absolute inset-0 cursor-pointer opacity-0" />
                    {m} min
                  </label>
                ))}
              </fieldset>
              <div className="flex flex-wrap gap-3 max-sm:justify-center">
                {ended === "focus" && <Button onClick={() => start("break", BREAK_MINUTES)}>Start a {BREAK_MINUTES}-minute break</Button>}
                <Button variant={ended === "focus" ? "secondary" : "primary"} onClick={() => start("focus", length)}>Start focusing</Button>
              </div>
            </>
          )}
          {running && <div><Button variant="secondary" onClick={() => keep(null)}>{running.kind === "break" ? "End break" : "Stop early"}</Button></div>}
          <p className="text-soft">{minutesToday > 0 ? `${minutesToday} minutes of focus today` : "No focus sessions yet today"}</p>
        </div>
      </div>
    </Card>
  );
}
