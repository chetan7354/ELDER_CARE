"use client";

import Link from "next/link";
import { FormEvent, startTransition, useCallback, useEffect, useOptimistic, useState } from "react";
import { api, BREAKFREE_NOTICE_VERSION, BreakFreeView, Habit, ScreenMinutes, SmallTask, Week } from "@/lib/api";
import { AgreeForm } from "./agree-form";
import { Button, Card, ErrorBox, Input, LinkButton, Loading } from "./ui";

const API = "/me/breakfree";
type Run = (change: () => Promise<unknown>) => Promise<boolean>;

/** The person's own BreakFree data. "run" makes a change, then shows what the server has. */
export function useBreakFree() {
  const [view, setView] = useState<BreakFreeView | null>(null);
  const [error, setError] = useState<unknown>(null);
  const load = useCallback(() => api.get<BreakFreeView>(API).then((v) => { setView(v); setError(null); }).catch(setError), []);
  useEffect(() => { void load(); }, [load]);
  const run: Run = useCallback(async (change) => {
    try { await change(); } catch (e) { setError(e); return false; }
    await load();
    return true;
  }, [load]);
  return { view, error, load, run };
}

/** Days arrive as plain dates, so they are shown as they are, whatever the phone's time zone. */
const showDay = (d: string, o: Intl.DateTimeFormatOptions) => new Date(`${d}T00:00:00Z`).toLocaleDateString(undefined, { ...o, timeZone: "UTC" });
export const showMinutes = (m: number) => m < 60 ? `${m} min` : m % 60 ? `${Math.floor(m / 60)} h ${m % 60} min` : `${m / 60} h`;

export function BreakFreeStart({ onAgreed }: { onAgreed: () => Promise<void> }) {
  return (
    <Card title="Start small">
      <AgreeForm path={API} noticeVersion={BREAKFREE_NOTICE_VERSION} testId="breakfree-consent" onAgreed={onAgreed}
        intro="Habits, small tasks, a focus timer and a screen-time note. Before you start:"
        points={[
          "We keep the habits, tasks, focus sessions and screen time you enter, so you can see your progress.",
          "You type your screen time in yourself. CareCircle can't see or measure your other apps.",
          "No page shows any of it to your family, helpers, the care team or the owner.",
          "It isn't medical treatment. You can stop and erase it all at any time from Profile.",
        ]} />
    </Card>
  );
}

/** A tick shows at once, and goes back if saving it fails. */
function useTick(saved: boolean, save: (v: boolean) => Promise<unknown>) {
  const [checked, show] = useOptimistic(saved);
  return { checked, onChange: (v: boolean) => startTransition(async () => { show(v); await save(v); }) };
}

function TickRow({ checked: saved, label, onChange: save }: { checked: boolean; label: string; onChange: (v: boolean) => Promise<unknown> }) {
  const { checked, onChange } = useTick(saved, save);
  return (
    <label className="flex min-h-12 min-w-0 flex-1 cursor-pointer items-center gap-3 text-lg">
      <input type="checkbox" className="tick flex-none" checked={checked} onChange={(e) => onChange(e.target.checked)} />
      <span className={`min-w-0 break-words ${checked ? "text-soft line-through decoration-1" : ""}`}>{label}</span>
    </label>
  );
}

const setTask = (t: SmallTask, done: boolean) => api.put(`${API}/tasks/${t.id}`, { done });
const setHabitDay = (h: Habit, day: string, done: boolean) => done ? api.put(`${API}/habits/${h.id}/days/${day}`, {}) : api.del(`${API}/habits/${h.id}/days/${day}`);

function AddLine({ label, button, maxLength, onAdd }: { label: string; button: string; maxLength: number; onAdd: (text: string) => Promise<boolean> }) {
  const [text, setText] = useState("");
  const [busy, setBusy] = useState(false);
  async function add(e: FormEvent) {
    e.preventDefault(); setBusy(true);
    if (await onAdd(text.trim())) setText("");
    setBusy(false);
  }
  return (
    <form onSubmit={add} className="flex flex-wrap items-end gap-3">
      <div className="min-w-0 flex-[1_1_14rem]"><Input label={label} maxLength={maxLength} value={text} onChange={(e) => setText(e.target.value)} /></div>
      <Button type="submit" variant="secondary" disabled={!text.trim() || busy}>{button}</Button>
    </form>
  );
}

export function TasksCard({ tasks, run }: { tasks: SmallTask[]; run: Run }) {
  return (
    <Card title="Today's small tasks">
      <div className="flex flex-col gap-4">
        {tasks.length === 0 && <p className="text-body">Write down one thing small enough to finish today. A big task gets easier once you name its first step.</p>}
        <ul className="divide-y divide-line">
          {tasks.map((t) => (
            <li key={t.id} className="flex items-center gap-2 py-1">
              <TickRow checked={t.done} label={t.title} onChange={(v) => run(() => setTask(t, v))} />
              <button onClick={() => run(() => api.del(`${API}/tasks/${t.id}`))} className="link min-h-11 flex-none px-2" aria-label={`Remove ${t.title}`}>Remove</button>
            </li>
          ))}
        </ul>
        <AddLine label="Add a small task" button="Add task" maxLength={120} onAdd={(title) => run(() => api.post(`${API}/tasks`, { title }))} />
        <p className="text-sm text-soft">Anything unfinished stays here for a week, then clears itself.</p>
      </div>
    </Card>
  );
}

const IDEAS = ["Read for 15 minutes", "Take a short walk", "Exercise", "Meditate", "Drink enough water", "Sleep on time", "Time with family", "30 minutes without my phone"];

function HabitDay({ habit, day, isToday, run }: { habit: Habit; day: string; isToday: boolean; run: Run }) {
  const { checked, onChange } = useTick(habit.doneDays.includes(day), (v) => run(() => setHabitDay(habit, day, v)));
  const ring = checked ? "border-peacock bg-peacock text-white" : isToday ? "border-peacock bg-white" : "border-line-strong bg-white";
  return (
    <li>
      <label className="relative flex cursor-pointer flex-col items-center gap-1 rounded-xl py-1 text-sm text-soft has-[:focus-visible]:outline-3 has-[:focus-visible]:outline-peacock">
        <input type="checkbox" checked={checked} onChange={(e) => onChange(e.target.checked)}
          aria-label={`${habit.name}, ${isToday ? "today" : showDay(day, { weekday: "long" })}`} className="absolute inset-0 cursor-pointer opacity-0" />
        <span aria-hidden="true" className={`grid size-9 place-content-center rounded-full border-2 transition-colors ${ring}`}>
          {checked && <svg viewBox="0 0 20 20" className="size-5" fill="none" stroke="currentColor" strokeWidth="2.6" strokeLinecap="round" strokeLinejoin="round"><path d="m4.5 10.5 3.7 3.7 7.3-8" /></svg>}
        </span>
        <span aria-hidden="true" className={isToday ? "font-bold text-ink" : ""}>{isToday ? "Today" : showDay(day, { weekday: "short" })}</span>
      </label>
    </li>
  );
}

function HabitRow({ habit, days, today, run }: { habit: Habit; days: string[]; today: string; run: Run }) {
  const [sure, setSure] = useState(false);
  return (
    <li className="py-4" data-testid="habit-row">
      <div className="flex items-start justify-between gap-3">
        <p className="min-w-0 break-words text-lg font-semibold">{habit.name} <span className="block text-base font-normal text-soft">{habit.doneDays.length} of the last 7 days</span></p>
        <button onClick={() => setSure(true)} className="link min-h-11 flex-none px-2" aria-label={`Remove ${habit.name}`}>Remove</button>
      </div>
      {sure ? (
        <div className="mt-2 flex flex-wrap items-center gap-3 rounded-2xl bg-sunk/60 p-4">
          <p className="w-full font-semibold">Remove this habit and its past ticks?</p>
          <Button variant="danger" onClick={() => run(() => api.del(`${API}/habits/${habit.id}`))}>Yes, remove</Button>
          <Button variant="secondary" onClick={() => setSure(false)}>Keep it</Button>
        </div>
      ) : (
        <ul className="mt-2 grid max-w-md grid-cols-7 gap-1">
          {days.map((d) => <HabitDay key={d} habit={habit} day={d} isToday={d === today} run={run} />)}
        </ul>
      )}
    </li>
  );
}

export function HabitsCard({ view, run }: { view: BreakFreeView; run: Run }) {
  const add = (name: string) => run(() => api.post(`${API}/habits`, { name }));
  const ideas = IDEAS.filter((i) => !view.habits.some((h) => h.name === i));
  return (
    <Card title="Habits">
      <div className="flex flex-col gap-4">
        {view.habits.length === 0 && <p className="text-body">Choose one or two to begin with. Missing a day is fine: just tick the next one.</p>}
        <ul className="divide-y divide-line">{view.habits.map((h) => <HabitRow key={h.id} habit={h} days={view.days} today={view.today} run={run} />)}</ul>
        <details open={view.habits.length === 0 || undefined}>
          <summary className="min-h-11 content-center font-semibold text-peacock-deep">Add a habit</summary>
          <div className="mt-2 flex flex-col gap-4">
            <ul className="flex flex-wrap gap-2">
              {ideas.map((i) => <li key={i}><button onClick={() => add(i)} className="min-h-11 rounded-full border-[1.5px] border-line-strong bg-white px-4 font-semibold text-body transition-colors hover:border-peacock hover:text-peacock-deep">{i}</button></li>)}
            </ul>
            <AddLine label="Or write your own" button="Add habit" maxLength={60} onAdd={add} />
          </div>
        </details>
      </div>
    </Card>
  );
}

function MinutesForm({ start, button, onSave, onCancel }:
  { start: ScreenMinutes | null; button: string; onSave: (m: ScreenMinutes) => Promise<boolean>; onCancel?: () => void }) {
  const [social, setSocial] = useState(start ? String(start.socialMinutes) : "");
  const [reels, setReels] = useState(start?.reelsMinutes == null ? "" : String(start.reelsMinutes));
  const [busy, setBusy] = useState(false);
  async function save(e: FormEvent) {
    e.preventDefault(); setBusy(true);
    await onSave({ socialMinutes: Number(social), reelsMinutes: reels === "" ? null : Number(reels) });
    setBusy(false);
  }
  const number = { type: "number", inputMode: "numeric", min: 0, max: 1440, step: 1 } as const;
  return (
    <form onSubmit={save} className="flex flex-col gap-4">
      <div className="grid items-end gap-4 sm:grid-cols-2">
        <Input {...number} label="Social media, minutes" required value={social} onChange={(e) => setSocial(e.target.value)} />
        <Input {...number} label="Of that, reels (optional)" value={reels} onChange={(e) => setReels(e.target.value)} />
      </div>
      <div className="flex flex-wrap gap-3">
        <Button type="submit" disabled={busy}>{busy ? "Saving…" : button}</Button>
        {onCancel && <Button type="button" variant="secondary" onClick={onCancel}>Cancel</Button>}
      </div>
    </form>
  );
}

const both = (m: ScreenMinutes) => `${showMinutes(m.socialMinutes)}${m.reelsMinutes == null ? "" : `, with ${showMinutes(m.reelsMinutes)} of reels`}`;

export function ScreenCard({ view, run }: { view: BreakFreeView; run: Run }) {
  const [editing, setEditing] = useState<"goal" | "today" | null>(null);
  const goal = view.screenGoal;
  const today = view.screen.find((s) => s.day === view.today);
  const top = Math.max(60, goal?.socialMinutes ?? 0, ...view.screen.map((s) => s.socialMinutes));
  const save = async (change: () => Promise<unknown>) => { const ok = await run(change); if (ok) setEditing(null); return ok; };
  return (
    <Card title="Screen time">
      <div className="flex flex-col gap-5">
        <p className="text-body">You type this in yourself. Your phone&apos;s settings show it under Digital Wellbeing or Screen Time.</p>
        {!goal || editing === "goal" ? (
          <section>
            <h3 className="mb-3 text-lg font-semibold">Your daily goal, at most</h3>
            <MinutesForm start={goal} button="Save goal" onSave={(m) => save(() => api.put(`${API}/screen-goal`, m))} onCancel={goal ? () => setEditing(null) : undefined} />
          </section>
        ) : (
          <>
            <div className="flex flex-wrap items-center justify-between gap-x-6">
              <p className="text-lg"><span className="text-soft">Daily goal:</span> <strong>{both(goal)}</strong></p>
              <p>
                <button onClick={() => setEditing("goal")} className="link min-h-11 px-2">Change goal</button>
                <button onClick={() => run(() => api.del(`${API}/screen-goal`))} className="link min-h-11 px-2">Remove goal</button>
              </p>
            </div>
            {!today || editing === "today" ? (
              <section>
                <h3 className="mb-3 text-lg font-semibold">How much today?</h3>
                <MinutesForm start={today ?? null} button="Save today" onSave={(m) => save(() => api.put(`${API}/screen-days/${view.today}`, m))} onCancel={today ? () => setEditing(null) : undefined} />
              </section>
            ) : (
              <div className="flex flex-wrap items-center justify-between gap-x-6 rounded-2xl bg-sunk/60 px-5 py-3" data-testid="screen-today">
                <p className="text-lg"><strong>Today: {both(today)}.</strong> {today.socialMinutes <= goal.socialMinutes ? "Within your goal." : "More than you planned. Tomorrow is a new day."}</p>
                <button onClick={() => setEditing("today")} className="link min-h-11 px-2">Change today</button>
              </div>
            )}
          </>
        )}
        {view.screen.length > 0 && (
          <figure>
            <figcaption className="mb-3 font-semibold">Social media, last 7 days</figcaption>
            <ol className="relative grid grid-cols-7 gap-1 text-center text-sm text-soft">
              {goal && <li aria-hidden="true" className="absolute inset-x-0 border-t-2 border-dashed border-lamp-ink" style={{ top: `${8 - (8 * goal.socialMinutes) / top}rem` }} />}
              {view.days.map((d) => {
                const s = view.screen.find((x) => x.day === d);
                return (
                  <li key={d}>
                    <div aria-hidden="true" className="flex h-32 items-end justify-center"><div className={`w-7 rounded-t-lg ${s ? "bg-peacock" : ""}`} style={{ height: s ? `max(3px, ${(100 * s.socialMinutes) / top}%)` : 0 }} /></div>
                    <span aria-hidden="true" className="block border-t border-line-strong pt-1">{showDay(d, { weekday: "short" })}</span>
                    <span aria-hidden="true" className="block font-semibold text-ink">{s ? s.socialMinutes : "–"}</span>
                    <span className="sr-only">{showDay(d, { weekday: "long" })}: {s ? showMinutes(s.socialMinutes) : "not filled in"}</span>
                  </li>
                );
              })}
            </ol>
            <p className="mt-2 text-sm text-soft">Minutes a day.{goal && " The dashed line is your goal."}</p>
          </figure>
        )}
      </div>
    </Card>
  );
}

function change(now: Week, before: Week) {
  if (now.averageSocialMinutes == null || before.averageSocialMinutes == null) return null;
  const d = before.averageSocialMinutes - now.averageSocialMinutes;
  if (d === 0) return "Your average social media time is the same as the week before.";
  return d > 0 ? `That is ${showMinutes(d)} less social media a day than the week before.`
    : `That is ${showMinutes(-d)} more social media a day than the week before. Some weeks are like that.`;
}

export function WeeksCard({ weeks }: { weeks: Week[] }) {
  const facts = (w: Week): [string, string][] => [
    ["Tasks finished", String(w.tasksDone)], ["Focus time", showMinutes(w.focusMinutes)], ["Habit ticks", String(w.habitTicks)],
    ["Social media a day", w.averageSocialMinutes == null ? "Not filled in" : showMinutes(w.averageSocialMinutes)],
    ["Reels a day", w.averageReelsMinutes == null ? "Not filled in" : showMinutes(w.averageReelsMinutes)],
  ];
  const range = (w: Week) => `${showDay(w.from, { day: "numeric", month: "short" })} to ${showDay(w.to, { day: "numeric", month: "short" })}`;
  const [now, ...earlier] = weeks;
  const told = change(now, earlier[0]);
  return (
    <Card title="Your last 7 days">
      <dl className="divide-y divide-line" data-testid="week-now">
        {facts(now).map(([k, v]) => <div key={k} className="flex items-baseline justify-between gap-6 py-3 text-lg"><dt className="text-body">{k}</dt><dd className="font-semibold">{v}</dd></div>)}
      </dl>
      {told && <p className="mt-3 text-lg text-body">{told}</p>}
      <p className="mt-3 text-sm text-soft">Screen-time averages cover only the days you filled in{now.screenDays > 0 && ` (${now.screenDays} of 7)`}.</p>
      <details className="mt-4 border-t border-line pt-4">
        <summary className="min-h-11 content-center font-semibold text-peacock-deep">Earlier weeks</summary>
        {earlier.map((w) => (
          <section key={w.from} className="mt-4">
            <h3 className="font-semibold">{range(w)}</h3>
            <dl className="mt-1 grid gap-x-6 sm:grid-cols-2">{facts(w).map(([k, v]) => <div key={k} className="flex justify-between gap-4 py-1"><dt className="text-soft">{k}</dt><dd>{v}</dd></div>)}</dl>
          </section>
        ))}
      </details>
    </Card>
  );
}

/** Home's short list: today's tasks and habits, to tick off. Adding and history live in BreakFree. */
export function SmallGoals() {
  const { view, error, run } = useBreakFree();
  const goals = view ? view.tasks.length + view.habits.length : 0;
  return (
    <section aria-labelledby="goals-title" className="min-w-0 rounded-[2rem] border border-line bg-surface p-5 sm:p-8" data-testid="small-goals">
      <div className="flex flex-wrap items-center justify-between gap-x-6">
        <h2 id="goals-title" className="title text-2xl sm:text-3xl">Today&apos;s small goals</h2>
        {goals > 0 && <Link href="/breakfree" className="link inline-flex min-h-11 items-center">Open BreakFree</Link>}
      </div>
      <div className="mt-3 flex flex-col gap-4">
        <ErrorBox error={error} />
        {!view && !error && <Loading />}
        {view && goals === 0 && (
          <>
            <p className="text-lg text-body">Read for 15 minutes, take a short walk, scroll a little less. Small steps count.</p>
            <div><LinkButton href="/breakfree" variant="secondary">{view.consented ? "Choose a small goal" : "See BreakFree"}</LinkButton></div>
          </>
        )}
        {view && goals > 0 && (
          <ul className="divide-y divide-line">
            {view.tasks.map((t) => <li key={t.id} className="flex py-1"><TickRow checked={t.done} label={t.title} onChange={(v) => run(() => setTask(t, v))} /></li>)}
            {view.habits.map((h) => <li key={h.id} className="flex py-1"><TickRow checked={h.doneDays.includes(view.today)} label={h.name} onChange={(v) => run(() => setHabitDay(h, view.today, v))} /></li>)}
          </ul>
        )}
      </div>
    </section>
  );
}
