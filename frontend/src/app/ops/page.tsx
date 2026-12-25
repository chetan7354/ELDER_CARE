"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { api, SeniorSummary, label } from "@/lib/api";
import { RequireAuth } from "@/components/require-auth";
import { ErrorBox, LinkButton, Loading, StatusBadge } from "@/components/ui";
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
      <Link href={`/ops/seniors/${s.id}`} className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-slate-200 bg-white p-4 hover:border-teal-400">
        <span><span className="font-medium">{s.fullName}</span> <span className="text-slate-600">· {s.city} · {label(s.preferredLanguage)}</span></span>
        <StatusBadge status={s.status} />
      </Link>
    </li>
  );

  return (
    <div className="flex flex-col gap-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-2xl font-semibold">Care operations</h1>
        <div className="flex flex-wrap gap-2">
          <LinkButton href="/ops/responders">Local responders</LinkButton>
          <LinkButton href="/ops/simulator">Phone simulator (test mode)</LinkButton>
        </div>
      </div>
      <p className="text-slate-600">Every profile you open is recorded in the audit log.</p>
      <OpsSosList />
      <OpsIncidentList />
      <AttentionList />
      <ErrorBox error={error} />
      {!seniors && !error && <Loading />}
      {seniors && (
        <>
          <section>
            <h2 className="mb-2 text-lg font-semibold">Consent calls to make ({pending.length})</h2>
            {pending.length === 0 ? <p className="text-slate-600">None waiting.</p> : <ul className="flex flex-col gap-2">{pending.map(row)}</ul>}
          </section>
          <section>
            <h2 className="mb-2 text-lg font-semibold">All recent seniors</h2>
            <ul className="flex flex-col gap-2">{others.map(row)}</ul>
          </section>
        </>
      )}
    </div>
  );
}

export default function Page() {
  return <RequireAuth roles={["OPS_AGENT", "ADMIN"]}><OpsHome /></RequireAuth>;
}
