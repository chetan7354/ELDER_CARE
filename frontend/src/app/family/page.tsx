"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { api, SeniorSummary, label } from "@/lib/api";
import { RequireAuth } from "@/components/require-auth";
import { Card, ErrorBox, LinkButton, Loading, StatusBadge } from "@/components/ui";

function FamilyHome() {
  const [seniors, setSeniors] = useState<SeniorSummary[] | null>(null);
  const [error, setError] = useState<unknown>(null);
  useEffect(() => { api.get<SeniorSummary[]>("/seniors").then(setSeniors).catch(setError); }, []);

  return (
    <div className="flex flex-col gap-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-2xl font-semibold">Your family</h1>
        <LinkButton href="/family/seniors/new">Add a parent</LinkButton>
      </div>
      <ErrorBox error={error} />
      {!seniors && !error && <Loading />}
      {seniors?.length === 0 && (
        <Card>
          <p className="text-slate-700">
            You haven&apos;t added anyone yet. Add your parent, and our care team will call them to explain the
            service and ask for their consent before any check-in calls start.
          </p>
        </Card>
      )}
      <ul className="flex flex-col gap-3">
        {seniors?.map((s) => (
          <li key={s.id}>
            <Link href={`/family/seniors/${s.id}`}
              className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-slate-200 bg-white p-5 shadow-sm hover:border-teal-400 focus-visible:outline-3 focus-visible:outline-teal-600">
              <div>
                <p className="text-lg font-semibold">{s.preferredName}{s.honorific ? ` ${s.honorific}` : ""}</p>
                <p className="text-slate-600">{s.fullName} · {s.city}{s.myRelationship ? ` · You: ${label(s.myRelationship)}` : ""}</p>
              </div>
              <StatusBadge status={s.status} />
            </Link>
          </li>
        ))}
      </ul>
      <p className="text-sm text-slate-600">
        Daily check-in results and alerts will appear here once calling is switched on. Until then nothing on this
        page means your parent has been checked on.
      </p>
    </div>
  );
}

export default function Page() {
  return <RequireAuth roles={["FAMILY"]}><FamilyHome /></RequireAuth>;
}
