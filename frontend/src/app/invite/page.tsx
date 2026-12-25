"use client";

import { useRouter, useSearchParams } from "next/navigation";
import { Suspense, useEffect, useState } from "react";
import { api } from "@/lib/api";
import { RequireAuth } from "@/components/require-auth";
import { AuthFrame } from "@/components/auth-frame";
import { Button, ErrorBox, Loading } from "@/components/ui";

type Preview = { seniorPreferredName: string; invitedByName: string; relationship: string; state: string; expiresAt: string };

function Accept() {
  const params = useSearchParams();
  const router = useRouter();
  const token = params.get("token") ?? "";
  const [p, setP] = useState<Preview | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (token) api.post<Preview>("/invitations/preview", { token }).then(setP).catch(setError);
  }, [token]);

  async function accept() {
    setBusy(true); setError(null);
    try {
      await api.post("/invitations/accept", { token });
      router.replace("/family");
    } catch (e) { setError(e); } finally { setBusy(false); }
  }

  if (!token) return <p className="text-lg">This invitation link is incomplete.</p>;
  return (
      <div className="flex flex-col gap-4">
        <ErrorBox error={error} />
        {!p && !error && <Loading />}
        {p && p.state === "PENDING" && (
          <>
            <p className="text-xl">{p.invitedByName} has invited you to join <strong>{p.seniorPreferredName}</strong>&apos;s family circle.</p>
            <div><Button onClick={accept} className="btn-lg" disabled={busy}>{busy ? "Joining…" : "Accept invitation"}</Button></div>
          </>
        )}
        {p && p.state !== "PENDING" && <p>This invitation is {p.state.toLowerCase()}. Ask the family member who invited you for a new link.</p>}
      </div>
  );
}

export default function Page() {
  return (
    <AuthFrame title="Family invitation" aside="One more person on the circle.">
      <RequireAuth roles={["FAMILY"]}><Suspense><Accept /></Suspense></RequireAuth>
    </AuthFrame>
  );
}
