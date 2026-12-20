"use client";

import Link from "next/link";
import { FormEvent, useCallback, useEffect, useState } from "react";
import { api, CheckinView, formatTime, label } from "@/lib/api";
import { Button, Card, ErrorBox, Input } from "./ui";
import { CheckinStateBadge } from "./checkins";

export function AttentionList() {
  const [items, setItems] = useState<CheckinView[] | null>(null);
  const [error, setError] = useState<unknown>(null);
  const load = useCallback(() => api.get<CheckinView[]>("/ops/attention").then(setItems).catch(setError), []);
  useEffect(() => {
    void load();
    const t = setInterval(load, 10000);
    return () => clearInterval(t);
  }, [load]);

  return (
    <Card title={`Needs attention${items ? ` (${items.length})` : ""}`}>
      <ErrorBox error={error} />
      {items?.length === 0 && <p className="text-slate-600">Nothing waiting. This list refreshes every 10 seconds.</p>}
      <ul className="flex flex-col gap-3">
        {items?.map((c) => <AttentionItem key={c.id} c={c} onDone={load} />)}
      </ul>
    </Card>
  );
}

function AttentionItem({ c, onDone }: { c: CheckinView; onDone: () => void }) {
  const [note, setNote] = useState("");
  const [error, setError] = useState<unknown>(null);
  async function resolve(e: FormEvent) {
    e.preventDefault();
    setError(null);
    try { await api.post(`/ops/attention/${c.id}/resolve`, { note }); onDone(); } catch (err) { setError(err); }
  }
  const urgent = c.state === "EMERGENCY_FLAGGED";
  return (
    <li className={`rounded-lg border p-4 ${urgent ? "border-red-300 bg-red-50" : "border-slate-200"}`}>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <Link href={`/ops/seniors/${c.seniorId}`} className="font-semibold text-teal-900 underline">{c.seniorName}</Link>
        <CheckinStateBadge state={c.state} />
      </div>
      <p className="text-sm text-slate-700">{label(c.slot)} check-in · {formatTime(c.scheduledFor)} · {c.attemptsMade} call(s)</p>
      {c.note && <p className="mt-1">{c.note}</p>}
      {c.concerns.length > 0 && <p className="mt-1 text-sm text-amber-900">{c.concerns.map((x) => label(x)).join("; ")}</p>}
      {urgent && <p className="mt-2 font-medium text-red-900">Call the senior and family now. For a medical emergency, guide them to 112.</p>}
      <form onSubmit={resolve} className="mt-3 flex flex-col gap-2">
        <ErrorBox error={error} />
        <Input label="What did you do / find out?" required value={note} onChange={(e) => setNote(e.target.value)}
          hint="e.g. Spoke to daughter, she reached father; he is fine." />
        <div><Button type="submit" variant="secondary">Mark resolved</Button></div>
      </form>
    </li>
  );
}
