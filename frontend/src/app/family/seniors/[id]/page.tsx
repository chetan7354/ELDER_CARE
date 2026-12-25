"use client";

import Link from "next/link";
import { useParams } from "next/navigation";
import { useEffect, useState } from "react";
import { api, SeniorDetail, label } from "@/lib/api";
import { RequireAuth } from "@/components/require-auth";
import { Card, ErrorBox, Loading, StatusBadge } from "@/components/ui";
import { CheckinHistory, ScheduleSection } from "@/components/checkins";
import { MedicationsSection } from "@/components/medications";
import { SeniorAlertsSection } from "@/components/incidents";
import { HomeLocationSection } from "@/components/dispatch";
import { SosButtonSection } from "@/components/sos-button-section";
import { ConsentSection, ContactsSection, FamilySection, HealthSection, statusExplanation } from "@/components/senior-sections";

function SeniorPage() {
  const { id } = useParams<{ id: string }>();
  const [s, setS] = useState<SeniorDetail | null>(null);
  const [error, setError] = useState<unknown>(null);
  useEffect(() => { api.get<SeniorDetail>(`/seniors/${id}`).then(setS).catch(setError); }, [id]);

  if (error) return <div className="flex flex-col gap-4"><ErrorBox error={error} /><Link className="text-teal-800 underline" href="/family">Back</Link></div>;
  if (!s) return <Loading />;
  return (
    <div className="flex flex-col gap-6">
      <Link href="/family" className="text-teal-800 underline">← Your family</Link>
      <Card>
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <h1 className="text-2xl font-semibold">{s.preferredName}{s.honorific ? ` ${s.honorific}` : ""}</h1>
            <p className="text-slate-600">{s.fullName} · {s.phone} · Calls in {label(s.preferredLanguage)}</p>
            <p className="text-slate-600">{[s.address.line1, s.address.locality, s.address.city, s.address.state, s.address.postalCode].filter(Boolean).join(", ")}</p>
          </div>
          <StatusBadge status={s.status} />
        </div>
        <p className="mt-4 rounded-lg bg-slate-50 p-3 text-slate-800">{statusExplanation(s)}</p>
        {s.accessNotes && <p className="mt-3 text-slate-700"><span className="font-medium">Access notes:</span> {s.accessNotes}</p>}
      </Card>
      <SeniorAlertsSection seniorId={s.id} />
      <SosButtonSection senior={s} />
      <HomeLocationSection senior={s} onSaved={setS} />
      {s.status !== "PENDING_CONSENT" && <CheckinHistory seniorId={s.id} />}
      {s.myAccess.canViewHealth && <MedicationsSection senior={s} />}
      <ScheduleSection senior={s} />
      <ConsentSection seniorId={s.id} />
      <FamilySection senior={s} />
      <ContactsSection senior={s} />
      {s.myAccess.canViewHealth && <HealthSection senior={s} />}
    </div>
  );
}

export default function Page() {
  return <RequireAuth roles={["FAMILY"]}><SeniorPage /></RequireAuth>;
}
