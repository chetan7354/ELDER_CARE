"use client";

import Link from "next/link";
import { useParams } from "next/navigation";
import { RequireAuth } from "@/components/require-auth";
import { IncidentView } from "@/components/incidents";

function Page_() {
  const { id } = useParams<{ id: string }>();
  return (
    <div className="flex flex-col gap-4">
      <Link href="/family" className="text-teal-800 underline">← Your family</Link>
      <IncidentView id={id} role="family" />
    </div>
  );
}

export default function Page() {
  return <RequireAuth roles={["FAMILY"]}><Page_ /></RequireAuth>;
}
