"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { api, WellnessView } from "@/lib/api";
import { useSession } from "@/lib/session";
import { RequireAuth } from "@/components/require-auth";
import { Button, Card, ErrorBox, Loading, Note, Page as Frame, PageTitle } from "@/components/ui";

function MoodPrivacy() {
  const [view, setView] = useState<WellnessView | null>(null);
  const [sure, setSure] = useState(false);
  const [erased, setErased] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const load = useCallback(() => api.get<WellnessView>("/me/wellness").then(setView).catch(setError), []);
  useEffect(() => { void load(); }, [load]);
  async function erase() {
    setBusy(true); setError(null);
    try { await api.del("/me/wellness"); setErased(true); setSure(false); await load(); } catch (e) { setError(e); } finally { setBusy(false); }
  }
  return (
    <Card title="Mood check-ins">
      <div className="flex flex-col gap-4">
        <ErrorBox error={error} />
        {!view && !error && <Loading />}
        {erased && <Note tone="ok" role="status">Your mood check-ins are erased and switched off.</Note>}
        {view && !view.consented && !erased && <p className="text-body">Switched off. We keep nothing about your mood. You can start from <Link href="/home" className="link">Home</Link>.</p>}
        {view?.consented && (
          <>
            <p className="text-body">
              On since {new Date(view.consentedAt!).toLocaleDateString(undefined, { day: "numeric", month: "long", year: "numeric" })}. No page shows them to your family, helpers, the care team or the owner.
            </p>
            {!sure ? <div><Button variant="danger" onClick={() => setSure(true)}>Stop and erase them</Button></div> : (
              <div className="flex flex-col gap-3 rounded-2xl bg-sunk/60 p-5">
                <p className="font-semibold">Erase every mood and note you have saved? This can&apos;t be undone.</p>
                <div className="flex flex-wrap gap-3">
                  <Button variant="danger" disabled={busy} onClick={erase}>{busy ? "Erasing…" : "Yes, erase everything"}</Button>
                  <Button variant="secondary" disabled={busy} onClick={() => setSure(false)}>Keep them</Button>
                </div>
              </div>
            )}
          </>
        )}
      </div>
    </Card>
  );
}

function Profile() {
  const { user, signOut } = useSession();
  const router = useRouter();
  return (
    <div className="flex flex-col gap-6">
      <PageTitle title="Profile" />
      <Card title="Your account">
        <dl className="divide-y divide-line">
          {[["Name", user!.fullName], ["Email", user!.email], ["Phone", user!.phone]].filter(([, v]) => v).map(([k, v]) => (
            <div key={k} className="flex flex-wrap items-baseline justify-between gap-x-6 py-3"><dt className="text-soft">{k}</dt><dd className="min-w-0 break-words font-semibold">{v}</dd></div>
          ))}
        </dl>
        <div className="mt-5"><Button variant="secondary" onClick={async () => { await signOut(); router.push("/login"); }}>Sign out of this device</Button></div>
      </Card>
      <MoodPrivacy />
      <Card title="Need to talk to someone?">
        <p className="text-body">Free, trained help is there day and night. <Link href="/support" className="link">See who you can call</Link></p>
      </Card>
    </div>
  );
}

export default function Page() {
  return <Frame size="md"><RequireAuth roles={["FAMILY"]}><Profile /></RequireAuth></Frame>;
}
