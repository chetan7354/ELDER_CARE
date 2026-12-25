"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { api, formatTime, InboxItem, SAFETY_LABEL, SAFETY_TONE, SeniorToday } from "@/lib/api";
import { RequireAuth } from "@/components/require-auth";
import { ActiveSosBanner } from "@/components/sos";
import { Card, ErrorBox, LinkButton, Loading } from "@/components/ui";

const TONE = {
  ok: "border-teal-300 bg-teal-50 text-teal-950", warn: "border-amber-400 bg-amber-50 text-amber-950",
  bad: "border-red-600 bg-red-50 text-red-950", neutral: "border-slate-300 bg-slate-50 text-slate-900",
};

function Stat({ label, value }: { label: string; value: string }) {
  return (
    <div className="rounded-lg border border-slate-200 p-3">
      <p className="text-sm text-slate-600">{label}</p>
      <p className="text-lg font-semibold">{value}</p>
    </div>
  );
}

function ParentCard({ s }: { s: SeniorToday }) {
  const tone = TONE[SAFETY_TONE[s.safety.code] ?? "neutral"];
  return (
    <li className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm" data-testid="parent-card">
      <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
        <h2 className="text-xl font-semibold"><Link href={`/family/seniors/${s.seniorId}`} className="text-teal-900 underline-offset-4 hover:underline">{s.name}</Link></h2>
        <Link href={`/family/seniors/${s.seniorId}`} className="text-teal-800 underline" aria-hidden="true" tabIndex={-1}>Details →</Link>
      </div>
      <div className={`rounded-lg border-2 p-4 ${tone}`} data-testid="safety-status">
        <p className="text-lg font-bold">{SAFETY_LABEL[s.safety.code] ?? s.safety.code}</p>
        <p>{s.safety.text}{s.safety.at ? ` · ${formatTime(s.safety.at)}` : ""}</p>
      </div>
      {s.accountStatus === "ACTIVE" && (
        <div className="mt-3 grid grid-cols-2 gap-2 sm:grid-cols-4">
          <Stat label="Check-ins done today" value={String(s.checkinsCompleted)} />
          <Stat label="Still to come today" value={String(s.checkinsRemaining)} />
          <Stat label="Medicines confirmed" value={s.medicines ? `${s.medicines.confirmed} of ${s.medicines.due}` : "Health access needed"} />
          <Stat label="Open alerts" value={String(s.activeAlerts)} />
        </div>
      )}
      {s.nextCheckinAt && <p className="mt-3 text-slate-700">Next check-in: {formatTime(s.nextCheckinAt)}</p>}
      {s.timeline.length > 0 && (
        <details className="mt-3">
          <summary className="cursor-pointer font-medium">Today so far ({s.timeline.length})</summary>
          <ol className="mt-2 flex flex-col gap-1 text-sm">
            {s.timeline.map((t, n) => <li key={n}><span className="text-slate-600">{formatTime(t.at)}</span> · {t.text}</li>)}
          </ol>
        </details>
      )}
    </li>
  );
}

function FamilyHome() {
  const [today, setToday] = useState<SeniorToday[] | null>(null);
  const [inbox, setInbox] = useState<InboxItem[]>([]);
  const [error, setError] = useState<unknown>(null);
  useEffect(() => {
    let alive = true;
    const load = () => Promise.all([api.get<SeniorToday[]>("/family/dashboard"), api.get<InboxItem[]>("/me/notifications?limit=5")])
      .then(([d, n]) => { if (alive) { setToday(d); setInbox(n); } }).catch((e) => { if (alive) setError(e); });
    void load();
    const t = setInterval(load, 30000);
    return () => { alive = false; clearInterval(t); };
  }, []);

  return (
    <div className="flex flex-col gap-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-2xl font-semibold">Your family</h1>
        <LinkButton href="/family/seniors/new">Add a parent</LinkButton>
      </div>
      <ActiveSosBanner />
      <ErrorBox error={error} />
      {inbox.some((n) => !n.readAt) && (
        <Card title="Alerts for you">
          <ul className="flex flex-col gap-2">
            {inbox.filter((n) => !n.readAt).map((n) => (
              <li key={n.id}>
                <Link href={n.incidentId ? `/family/incidents/${n.incidentId}` : "/family"}
                  onClick={() => { void api.post(`/me/notifications/${n.id}/read`); }}
                  className="block rounded-lg border-2 border-amber-400 bg-amber-50 p-3 hover:border-amber-600">
                  <span className="block font-semibold">{n.title}</span>
                  <span className="block text-sm text-slate-700">{formatTime(n.createdAt)} · {n.body}</span>
                </Link>
              </li>
            ))}
          </ul>
        </Card>
      )}
      {!today && !error && <Loading />}
      {today?.length === 0 && (
        <Card>
          <p className="text-slate-700">
            You haven&apos;t added anyone yet. Add your parent, and our care team will call them to explain the
            service and ask for their consent before any check-in calls start.
          </p>
        </Card>
      )}
      <ul className="flex flex-col gap-4">{today?.map((s) => <ParentCard key={s.seniorId} s={s} />)}</ul>
      <p className="text-sm text-slate-600">
        &quot;Check-in completed&quot; means our call with them finished today. &quot;Confirmed okay&quot; appears only when a person
        confirmed it. If we haven&apos;t spoken with them, we say so.
      </p>
    </div>
  );
}

export default function Page() {
  return <RequireAuth roles={["FAMILY"]}><FamilyHome /></RequireAuth>;
}
