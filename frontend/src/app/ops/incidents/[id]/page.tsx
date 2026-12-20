"use client";

import Link from "next/link";
import { useParams } from "next/navigation";
import { RequireAuth } from "@/components/require-auth";
import { IncidentView } from "@/components/incidents";

function Page_() {
  const { id } = useParams<{ id: string }>();
  return (
    <div className="flex flex-col gap-4">
      <Link href="/ops" className="text-teal-800 underline">← Care operations</Link>
      <IncidentView id={id} role="staff" />
    </div>
  );
}

export default function Page() {
  return <RequireAuth roles={["OPS_AGENT", "ADMIN"]}><Page_ /></RequireAuth>;
}
