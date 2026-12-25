"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import { api, CHECKIN_STATE, CheckinView, ScheduleView, SeniorDetail, formatTime, label } from "@/lib/api";
import { Badge, Button, Card, Checkbox, ChipCheckbox, ErrorBox, Input, Loading } from "./ui";

export function CheckinStateBadge({ state }: { state: string }) {
  const s = CHECKIN_STATE[state] ?? { text: label(state), tone: "neutral" as const };
  return <Badge tone={s.tone}>{s.text}</Badge>;
}

export function CheckinItem({ c }: { c: CheckinView }) {
  return (
    <li className="flex flex-col gap-1.5 py-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <span className="text-lg font-semibold">{label(c.slot)} · {formatTime(c.scheduledFor)}</span>
        <CheckinStateBadge state={c.state} />
      </div>
      {c.attempts.length > 0 && (
        <p className="text-sm text-soft">
          {c.attempts.map((a) => `Call ${a.attemptNumber}: ${a.outcome ? label(a.outcome) : "in progress"}`).join(" · ")}
        </p>
      )}
      {c.medicines && <p className="text-sm">Medicine: <strong>{label(c.medicines)}</strong></p>}
      {c.summary && <p className="text-sm text-ink">{c.summary}</p>}
      {c.concerns.length > 0 && <p className="text-sm text-lamp-ink">Follow-up: {c.concerns.map((x) => label(x)).join("; ")}</p>}
      {c.summaryHidden && <p className="text-sm text-soft">Conversation details are visible to family members with health access.</p>}
      {c.note && !c.summary && <p className="text-sm text-body">{c.note}</p>}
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
      {next && <p className="mb-2 rounded-2xl bg-peacock-wash px-4 py-3 font-semibold text-peacock-deep">Next: {label(next.slot)} call at {formatTime(next.scheduledFor)}</p>}
      {list && past.length === 0 && <p className="text-soft">No check-ins yet.</p>}
      <ul className="divide-y divide-line">{past.map((c) => <CheckinItem key={c.id} c={c} />)}</ul>
      <p className="mt-2 text-sm text-soft">Calls are currently made by the test phone simulator, not a real phone line.</p>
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
    return <Card title="Call schedule"><p className="text-body">The schedule starts after {senior.preferredName} agrees to check-in calls. Default: 9 AM, 2 PM and 8 PM.</p></Card>;
  }
  const update = (i: number, patch: Partial<ScheduleView>) => setRows(rows!.map((r, j) => (j === i ? { ...r, ...patch } : r)));
  return (
    <Card title="Call schedule">
      <ErrorBox error={error} />
      {!rows && !error && <Loading />}
      {rows && (
        <form onSubmit={save} className="flex flex-col gap-4">
          {rows.map((r, i) => (
            <fieldset key={r.id} className="flex flex-col gap-4 rounded-2xl bg-sunk/60 p-4 sm:p-5" disabled={!canEdit}>
              <legend className="sr-only">{label(r.slot)}</legend>
              <div className="flex flex-wrap items-center justify-between gap-4">
                <Checkbox label={`${label(r.slot)} call`} checked={r.enabled} onChange={(v) => update(i, { enabled: v })} />
                <div className="w-36"><Input label="Time" type="time" value={r.localTime.slice(0, 5)} onChange={(e) => update(i, { localTime: e.target.value })} /></div>
              </div>
              <div className="flex flex-wrap gap-2">
                {DAYS.map((d, k) => (
                  <ChipCheckbox key={d} label={d} checked={r.daysOfWeek.includes(k + 1)}
                    onChange={(v) => update(i, { daysOfWeek: v ? [...r.daysOfWeek, k + 1].sort() : r.daysOfWeek.filter((x) => x !== k + 1) })} />
                ))}
              </div>
            </fieldset>
          ))}
          <p className="text-sm text-soft">Times are in {senior.timezone}. Changes apply to calls not yet planned (about the next day and a half stays as is).</p>
          {canEdit && <div className="flex items-center gap-3"><Button type="submit">Save schedule</Button>{saved && <span role="status" className="text-peacock-deep">Saved</span>}</div>}
        </form>
      )}
    </Card>
  );
}
