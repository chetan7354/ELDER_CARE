"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { api, SeniorSummary, label } from "@/lib/api";
import { RequireAuth } from "@/components/require-auth";
import { Arrow, Card, ErrorBox, LinkButton, Loading, Page as Frame, PageTitle, StatusBadge } from "@/components/ui";
import { AttentionList } from "@/components/attention";
import { OpsSosList } from "@/components/sos";
import { OpsIncidentList } from "@/components/incidents";

function OpsHome() {
  const [seniors, setSeniors] = useState<SeniorSummary[] | null>(null);
  const [error, setError] = useState<unknown>(null);
  useEffect(() => { api.get<SeniorSummary[]>("/seniors").then(setSeniors).catch(setError); }, []);
  const pending = seniors?.filter((s) => s.status === "PENDING_CONSENT") ?? [];
  const others = seniors?.filter((s) => s.status !== "PENDING_CONSENT") ?? [];

  const row = (s: SeniorSummary) => (
    <li key={s.id}>
      <Link href={`/ops/seniors/${s.id}`} className="row-link flex flex-wrap items-center justify-between gap-x-4 gap-y-2 rounded-xl px-3 py-3.5">
        <span><span className="text-lg font-semibold">{s.fullName}</span> <span className="block text-sm text-soft">{s.city} · {label(s.preferredLanguage)}</span></span>
        <span className="flex items-center gap-3"><StatusBadge status={s.status} /><Arrow /></span>
      </Link>
    </li>
  );

  return (
    <div className="flex flex-col gap-8">
      <PageTitle title="Care operations" intro="Every profile you open is recorded in the audit log." actions={<>
        <LinkButton href="/ops/responders">Local responders</LinkButton>
        <LinkButton href="/ops/simulator" variant="secondary">Phone simulator (test mode)</LinkButton>
      </>} />
      <div className="grid items-start gap-6 xl:grid-cols-[1.5fr_1fr]">
        <div className="flex min-w-0 flex-col gap-6">
          <OpsSosList />
          <OpsIncidentList />
          <AttentionList />
        </div>
        <div className="flex min-w-0 flex-col gap-6">
          <ErrorBox error={error} />
          {!seniors && !error && <Loading />}
          {seniors && (
            <>
              <Card title={`Consent calls to make (${pending.length})`}>
                {pending.length === 0 ? <p className="text-soft">None waiting.</p> : <ul className="-mx-3 divide-y divide-line">{pending.map(row)}</ul>}
              </Card>
              <Card title="All recent seniors">
                {others.length === 0 ? <p className="text-soft">None yet.</p> : <ul className="-mx-3 divide-y divide-line">{others.map(row)}</ul>}
              </Card>
            </>
          )}
        </div>
      </div>
    </div>
  );
}

export default function Page() {
  return <Frame size="xl"><RequireAuth roles={["OPS_AGENT", "ADMIN"]}><OpsHome /></RequireAuth></Frame>;
}
