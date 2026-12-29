"use client";

import { FormEvent, useState } from "react";
import { api } from "@/lib/api";
import { Button, Checkbox, ErrorBox } from "./ui";

/** Asked once, before a private feature keeps anything. "path" is the feature's API, "points" its privacy note. */
export function AgreeForm({ path, noticeVersion, intro, points, onAgreed, testId }:
  { path: string; noticeVersion: string; intro: string; points: string[]; onAgreed: () => Promise<void>; testId: string }) {
  const [adult, setAdult] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  async function agree(e: FormEvent) {
    e.preventDefault(); setBusy(true); setError(null);
    try { await api.post(`${path}/consent`, { noticeVersion, adult }); await onAgreed(); }
    catch (err) { setError(err); } finally { setBusy(false); }
  }
  return (
    <form onSubmit={agree} className="flex flex-col gap-4" data-testid={testId}>
      <p className="text-lg text-body">{intro}</p>
      <ul className="flex list-disc flex-col gap-1.5 pl-5 text-body marker:text-peacock">{points.map((p) => <li key={p}>{p}</li>)}</ul>
      <Checkbox label="I am 18 or older, and I agree to this" checked={adult} onChange={setAdult} />
      <ErrorBox error={error} />
      <div><Button type="submit" disabled={!adult || busy}>{busy ? "Starting…" : "Start"}</Button></div>
    </form>
  );
}
