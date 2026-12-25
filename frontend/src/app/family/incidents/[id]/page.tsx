"use client";

import { useParams } from "next/navigation";
import { RequireAuth } from "@/components/require-auth";
import { BackLink, Page as Frame } from "@/components/ui";
import { IncidentView } from "@/components/incidents";

function Page_() {
  const { id } = useParams<{ id: string }>();
  return (
    <div className="flex flex-col gap-4">
      <BackLink href="/family">← Your family</BackLink>
      <IncidentView id={id} role="family" />
    </div>
  );
}

export default function Page() {
  return <Frame size="md"><RequireAuth roles={["FAMILY"]}><Page_ /></RequireAuth></Frame>;
}
