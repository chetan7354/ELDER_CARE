"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { api } from "@/lib/api";
import { useSession } from "@/lib/session";
import { RequireAuth } from "@/components/require-auth";
import { Button, Card, ErrorBox, Loading, Note, Page as Frame, PageTitle } from "@/components/ui";

/** One private feature: whether it is on, and one step to stop it and erase what it kept. */
function PrivateData({ title, path, start, erasedText, question }:
  { title: string; path: string; start: { href: string; text: string }; erasedText: string; question: string }) {
  const [view, setView] = useState<{ consented: boolean; consentedAt: string | null } | null>(null);
  const [sure, setSure] = useState(false);
  const [erased, setErased] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const load = useCallback(() => api.get<{ consented: boolean; consentedAt: string | null }>(path).then(setView).catch(setError), [path]);
  useEffect(() => { void load(); }, [load]);
  async function erase() {
    setBusy(true); setError(null);
    try { await api.del(path); setErased(true); setSure(false); await load(); } catch (e) { setError(e); } finally { setBusy(false); }
  }
  return (
    <Card title={title}>
      <div className="flex flex-col gap-4">
        <ErrorBox error={error} />
        {!view && !error && <Loading />}
        {erased && <Note tone="ok" role="status">{erasedText}</Note>}
        {view && !view.consented && !erased && <p className="text-body">Switched off, so we keep nothing here. You can start from <Link href={start.href} className="link">{start.text}</Link>.</p>}
        {view?.consented && (
          <>
            <p className="text-body">
              On since {new Date(view.consentedAt!).toLocaleDateString(undefined, { day: "numeric", month: "long", year: "numeric" })}. No page shows them to your family, helpers, the care team or the owner.
            </p>
            {!sure ? <div><Button variant="danger" onClick={() => setSure(true)}>Stop and erase them</Button></div> : (
              <div className="flex flex-col gap-3 rounded-2xl bg-sunk/60 p-5">
                <p className="font-semibold">{question} This can&apos;t be undone.</p>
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
      <PrivateData title="Mood check-ins" path="/me/wellness" start={{ href: "/home", text: "Home" }}
        erasedText="Your mood check-ins are erased and switched off." question="Erase every mood and note you have saved?" />
      <PrivateData title="BreakFree" path="/me/breakfree" start={{ href: "/breakfree", text: "BreakFree" }}
        erasedText="Everything in BreakFree is erased and switched off." question="Erase all your habits, tasks, focus sessions and screen time?" />
      <Card title="Need to talk to someone?">
        <p className="text-body">Free, trained help is there day and night. <Link href="/support" className="link">See who you can call</Link></p>
      </Card>
    </div>
  );
}

export default function Page() {
  return <Frame size="md"><RequireAuth roles={["FAMILY"]}><Profile /></RequireAuth></Frame>;
}
