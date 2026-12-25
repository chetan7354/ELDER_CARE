"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { api, formatTime, InboxItem, SAFETY_LABEL, SAFETY_TONE, SeniorToday } from "@/lib/api";
import { RequireAuth } from "@/components/require-auth";
import { ActiveSosBanner } from "@/components/sos";
import { DayRing } from "@/components/day-ring";
import { ErrorBox, LinkButton, Loading, Page as Frame, PageTitle, TONE_CLS } from "@/components/ui";

function ParentCard({ s }: { s: SeniorToday }) {
  const tone = TONE_CLS[SAFETY_TONE[s.safety.code] ?? "neutral"];
  const running = s.accountStatus === "ACTIVE";
  const facts: [string, string][] = [
    ["Check-ins done today", String(s.checkinsCompleted)], ["Still to come today", String(s.checkinsRemaining)],
    ["Medicines confirmed", s.medicines ? `${s.medicines.confirmed} of ${s.medicines.due}` : "Health access needed"],
    ["Open alerts", String(s.activeAlerts)],
  ];
  return (
    <li className="rounded-[2rem] border border-line bg-surface p-5 sm:p-8" data-testid="parent-card">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 className="display text-3xl sm:text-4xl"><Link href={`/family/seniors/${s.seniorId}`} className="underline-offset-8 hover:underline">{s.name}</Link></h2>
        <Link href={`/family/seniors/${s.seniorId}`} className="link inline-flex min-h-11 items-center" aria-hidden="true" tabIndex={-1}>Details</Link>
      </div>
      <div className="mt-5 grid items-center gap-6 lg:grid-cols-[1.15fr_1fr] lg:gap-10">
        <div className={`flex h-full items-center gap-5 rounded-3xl p-5 sm:p-6 ${tone}`}>
          {running && <DayRing done={s.checkinsCompleted} left={s.checkinsRemaining} className="hidden size-28 rounded-full bg-surface p-1.5 sm:block" />}
          <div data-testid="safety-status">
            <p className="title text-2xl">{SAFETY_LABEL[s.safety.code] ?? s.safety.code}</p>
            <p className="mt-1.5">{s.safety.text}{s.safety.at ? ` · ${formatTime(s.safety.at)}` : ""}</p>
          </div>
        </div>
        {running ? (
          <dl className="divide-y divide-line">
            {facts.map(([k, v]) => <div key={k} className="flex items-baseline justify-between gap-4 py-2.5"><dt className="text-body">{k}</dt><dd className="text-right text-xl font-bold">{v}</dd></div>)}
          </dl>
        ) : <p className="text-body">Check-in numbers appear here once calls are running.</p>}
      </div>
      {s.nextCheckinAt && <p className="mt-5 text-lg">Next check-in: <strong>{formatTime(s.nextCheckinAt)}</strong></p>}
      {s.timeline.length > 0 && (
        <details className="mt-4 border-t border-line pt-4">
          <summary className="font-semibold text-peacock-deep">Today so far ({s.timeline.length})</summary>
          <ol className="mt-3 flex flex-col gap-2">
            {s.timeline.map((t, n) => <li key={n} className="grid gap-x-4 sm:grid-cols-[11rem_1fr]"><span className="text-soft">{formatTime(t.at)}</span><span>{t.text}</span></li>)}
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
    <div className="flex flex-col gap-8">
      <PageTitle title="Your family" actions={<LinkButton href="/family/seniors/new">Add a parent</LinkButton>} />
      <ActiveSosBanner />
      <ErrorBox error={error} />
      {inbox.some((n) => !n.readAt) && (
        <section>
          <h2 className="title mb-3 text-2xl">Alerts for you</h2>
          <ul className="flex flex-col gap-3">
            {inbox.filter((n) => !n.readAt).map((n) => (
              <li key={n.id}>
                <Link href={n.incidentId ? `/family/incidents/${n.incidentId}` : "/family"}
                  onClick={() => { void api.post(`/me/notifications/${n.id}/read`); }}
                  className="block rounded-2xl border-l-8 border-lamp bg-lamp-wash px-5 py-4 text-lamp-ink transition-colors hover:border-lamp-ink">
                  <span className="block text-lg font-bold">{n.title}</span>
                  <span className="block">{formatTime(n.createdAt)} · {n.body}</span>
                </Link>
              </li>
            ))}
          </ul>
        </section>
      )}
      {!today && !error && <Loading />}
      {today?.length === 0 && (
        <div className="grid items-center gap-8 rounded-[2rem] bg-peacock-wash p-6 sm:p-10 md:grid-cols-[1fr_1fr]">
          {/* eslint-disable-next-line @next/next/no-img-element -- already sized and compressed */}
          <img src="/scene/morning.webp" alt="" width={900} height={900} className="mx-auto w-full max-w-sm" />
          <p className="text-xl text-peacock-deep">
            You haven&apos;t added anyone yet. Add your parent, and our care team will call them to explain the
            service and ask for their consent before any check-in calls start.
          </p>
        </div>
      )}
      <ul className="flex flex-col gap-6">{today?.map((s) => <ParentCard key={s.seniorId} s={s} />)}</ul>
      <p className="max-w-3xl text-soft">
        &quot;Check-in completed&quot; means our call with them finished today. &quot;Confirmed okay&quot; appears only when a person
        confirmed it. If we haven&apos;t spoken with them, we say so.
      </p>
    </div>
  );
}

export default function Page() {
  return <Frame><RequireAuth roles={["FAMILY"]}><FamilyHome /></RequireAuth></Frame>;
}
