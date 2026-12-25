"use client";

import { useParams } from "next/navigation";
import { useEffect, useState } from "react";
import { api, SeniorDetail, label } from "@/lib/api";
import { RequireAuth } from "@/components/require-auth";
import { BackLink, ErrorBox, Loading, Page as Frame, SectionIndex, StatusBadge } from "@/components/ui";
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

  if (error) return <div className="flex flex-col gap-4"><ErrorBox error={error} /><BackLink href="/family">Back</BackLink></div>;
  if (!s) return <Loading />;
  return (
    <div className="flex flex-col gap-6">
      <div>
        <BackLink href="/family">← Your family</BackLink>
        <div className="mt-2 flex flex-wrap items-start justify-between gap-4">
          <div>
            <h1 className="display text-5xl sm:text-6xl">{s.preferredName}{s.honorific ? ` ${s.honorific}` : ""}</h1>
            <p className="mt-4 text-lg text-body">{s.fullName} · {s.phone} · Calls in {label(s.preferredLanguage)}</p>
            <p className="text-soft">{[s.address.line1, s.address.locality, s.address.city, s.address.state, s.address.postalCode].filter(Boolean).join(", ")}</p>
          </div>
          <StatusBadge status={s.status} />
        </div>
        <p className="mt-5 max-w-3xl rounded-2xl bg-sunk px-5 py-4 text-ink">{statusExplanation(s)}</p>
        {s.accessNotes && <p className="mt-4 text-body"><span className="font-medium">Access notes:</span> {s.accessNotes}</p>}
      </div>
      <SectionIndex>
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
      </SectionIndex>
    </div>
  );
}

export default function Page() {
  return <Frame><RequireAuth roles={["FAMILY"]}><SeniorPage /></RequireAuth></Frame>;
}
