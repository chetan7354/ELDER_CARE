"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import { api, CHECKIN_STATE, CheckinView, ScheduleView, SeniorDetail, formatTime, label } from "@/lib/api";
import { Button, Card, Checkbox, ErrorBox, Input, Loading } from "./ui";

const toneCls = {
  ok: "border-teal-300 bg-teal-50 text-teal-900",
  warn: "border-amber-300 bg-amber-50 text-amber-900",
  bad: "border-red-300 bg-red-50 text-red-900",
  neutral: "border-slate-300 bg-slate-50 text-slate-800",
};

export function CheckinStateBadge({ state }: { state: string }) {
  const s = CHECKIN_STATE[state] ?? { text: label(state), tone: "neutral" as const };
  return <span className={`inline-block rounded-full border px-3 py-1 text-sm font-medium ${toneCls[s.tone]}`}>{s.text}</span>;
}

export function CheckinItem({ c }: { c: CheckinView }) {
  return (
    <li className="flex flex-col gap-1 py-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <span className="font-medium">{label(c.slot)} · {formatTime(c.scheduledFor)}</span>
        <CheckinStateBadge state={c.state} />
      </div>
      {c.attempts.length > 0 && (
        <p className="text-sm text-slate-600">
          {c.attempts.map((a) => `Call ${a.attemptNumber}: ${a.outcome ? label(a.outcome) : "in progress"}`).join(" · ")}
        </p>
      )}
      {c.medicines && <p className="text-sm">Medicine: <strong>{label(c.medicines)}</strong></p>}
      {c.summary && <p className="text-sm text-slate-800">{c.summary}</p>}
      {c.concerns.length > 0 && <p className="text-sm text-amber-900">Follow-up: {c.concerns.map((x) => label(x)).join("; ")}</p>}
      {c.summaryHidden && <p className="text-sm text-slate-600">Conversation details are visible to family members with health access.</p>}
      {c.note && !c.summary && <p className="text-sm text-slate-700">{c.note}</p>}
    </li>
  );
}

export function CheckinHistory({ seniorId }: { seniorId: string }) {
  const [list, setList] = useState<CheckinView[] | null>(null);
  const [error, setError] = useState<unknown>(null);
  useEffect(() => {
    const load = () => api.get<CheckinView[]>(`/seniors/${seniorId}/checkins?days=3`).then(setList).catch(setError);
    void load();
    const t = setInterval(load, 15000);
    return () => clearInterval(t);
  }, [seniorId]);
  // Split by state, not by the browser clock: a planned check-in stays "next" until the server starts it.
  const past = list?.filter((c) => c.state !== "SCHEDULED") ?? [];
  const next = list?.filter((c) => c.state === "SCHEDULED").reverse()[0];
  return (
    <Card title="Check-ins">
      <ErrorBox error={error} />
      {!list && !error && <Loading />}
      {next && <p className="mb-2 text-slate-700">Next: {label(next.slot)} call at {formatTime(next.scheduledFor)}</p>}
      {list && past.length === 0 && <p className="text-slate-600">No check-ins yet.</p>}
      <ul className="divide-y divide-slate-100">{past.map((c) => <CheckinItem key={c.id} c={c} />)}</ul>
      <p className="mt-2 text-sm text-slate-600">Calls are currently made by the test phone simulator, not a real phone line.</p>
    </Card>
  );
}

const DAYS = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];

export function ScheduleSection({ senior }: { senior: SeniorDetail }) {
  const canEdit = senior.myAccess.staff || senior.myAccess.isPrimary || senior.myAccess.canManageSchedule;
  const [rows, setRows] = useState<ScheduleView[] | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [saved, setSaved] = useState(false);
  const load = useCallback(() => api.get<ScheduleView[]>(`/seniors/${senior.id}/call-schedules`).then(setRows).catch(setError), [senior.id]);
  useEffect(() => { void load(); }, [load]);

  async function save(e: FormEvent) {
    e.preventDefault();
    if (!rows) return;
    setError(null); setSaved(false);
    try {
      setRows(await api.put<ScheduleView[]>(`/seniors/${senior.id}/call-schedules`,
        rows.map((r) => ({ slot: r.slot, localTime: r.localTime.slice(0, 5), daysOfWeek: r.daysOfWeek, enabled: r.enabled }))));
      setSaved(true);
    } catch (err) { setError(err); }
  }

  if (senior.status === "PENDING_CONSENT") {
    return <Card title="Call schedule"><p className="text-slate-700">The schedule starts after {senior.preferredName} agrees to check-in calls. Default: 9 AM, 2 PM and 8 PM.</p></Card>;
  }
  const update = (i: number, patch: Partial<ScheduleView>) => setRows(rows!.map((r, j) => (j === i ? { ...r, ...patch } : r)));
  return (
    <Card title="Call schedule">
      <ErrorBox error={error} />
      {!rows && !error && <Loading />}
      {rows && (
        <form onSubmit={save} className="flex flex-col gap-4">
          {rows.map((r, i) => (
            <fieldset key={r.id} className="flex flex-col gap-2 rounded-lg bg-slate-50 p-3" disabled={!canEdit}>
              <legend className="sr-only">{label(r.slot)}</legend>
              <div className="flex flex-wrap items-end gap-4">
                <Checkbox label={`${label(r.slot)} call`} checked={r.enabled} onChange={(v) => update(i, { enabled: v })} />
                <div className="w-36"><Input label="Time" type="time" value={r.localTime.slice(0, 5)} onChange={(e) => update(i, { localTime: e.target.value })} /></div>
              </div>
              <div className="flex flex-wrap gap-3">
                {DAYS.map((d, k) => (
                  <Checkbox key={d} label={d} checked={r.daysOfWeek.includes(k + 1)}
                    onChange={(v) => update(i, { daysOfWeek: v ? [...r.daysOfWeek, k + 1].sort() : r.daysOfWeek.filter((x) => x !== k + 1) })} />
                ))}
              </div>
            </fieldset>
          ))}
          <p className="text-sm text-slate-600">Times are in {senior.timezone}. Changes apply to calls not yet planned (about the next day and a half stays as is).</p>
          {canEdit && <div className="flex items-center gap-3"><Button type="submit">Save schedule</Button>{saved && <span role="status" className="text-teal-800">Saved</span>}</div>}
        </form>
      )}
    </Card>
  );
}
