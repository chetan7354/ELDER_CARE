"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { api, formatTime, SeniorDetail, SosButtonStatus } from "@/lib/api";
import { Button, Card, ErrorBox, Input } from "@/components/ui";

/** Emergency for one parent: press it for them, or put their own one-tap button on their phone. */
export function SosButtonSection({ senior }: { senior: SeniorDetail }) {
  const [st, setSt] = useState<SosButtonStatus | null>(null);
  const [link, setLink] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const url = `/seniors/${senior.id}/sos-button`;
  useEffect(() => { api.get<SosButtonStatus>(url).then(setSt).catch(setError); }, [url]);
  const canManage = senior.myAccess.isPrimary || senior.myAccess.canManageFamily;
  const run = async (f: () => Promise<void>) => { setBusy(true); setError(null); try { await f(); setSt(await api.get<SosButtonStatus>(url)); } catch (e) { setError(e); } finally { setBusy(false); } };

  return (
    <Card title="Emergency help">
      <div className="flex flex-col gap-4">
        <Link href={`/emergency?for=${senior.id}`} className="inline-flex min-h-14 items-center justify-center rounded-lg bg-red-700 px-4 text-lg font-bold text-white hover:bg-red-800 focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-red-700">
          Get help for {senior.preferredName} now
        </Link>
        {senior.address.latitude == null && <p className="text-amber-900">Set the home location below first. Without it we don&apos;t know where to send help.</p>}
        <div className="flex flex-col gap-3 rounded-lg border border-slate-200 p-4">
          <p className="font-semibold">{senior.preferredName}&apos;s own one-tap button</p>
          <p className="text-slate-700">Open this link on their phone and choose &quot;Add to Home screen&quot;. They press one big button; no password. You are alerted at once.</p>
          <p data-testid="sos-button-status">{st?.active ? `On since ${formatTime(st.createdAt)}${st.lastOpenedAt ? ` · last opened ${formatTime(st.lastOpenedAt)}` : " · not opened on their phone yet"}` : "Not set up yet."}</p>
          <ErrorBox error={error} />
          {link && (
            <div className="flex flex-col gap-2 rounded-lg bg-slate-50 p-3">
              <Input label="Private link (shown only now)" readOnly value={link} onFocus={(e) => e.target.select()} />
              <div className="flex flex-wrap gap-2">
                <Button variant="secondary" onClick={() => { void navigator.clipboard?.writeText(link).then(() => setCopied(true)); }}>{copied ? "Copied" : "Copy link"}</Button>
                <a className="inline-flex min-h-11 items-center rounded-lg border border-slate-300 bg-white px-4 font-medium" target="_blank" rel="noreferrer"
                  href={`https://wa.me/?text=${encodeURIComponent(`Emergency button: ${link}`)}`}>Send on WhatsApp</a>
              </div>
              <p className="text-sm text-slate-600">Anyone with this link can press the button, so send it only to their phone.</p>
            </div>
          )}
          {canManage && (
            <div className="flex flex-wrap gap-2">
              <Button variant={st?.active ? "secondary" : "primary"} disabled={busy} onClick={() => run(async () => {
                const { token } = await api.post<{ token: string }>(url);
                setLink(`${window.location.origin}/sos#${token}`); setCopied(false);
              })}>{st?.active ? "Make a new link (old one stops)" : "Create the button link"}</Button>
              {st?.active && <Button variant="danger" disabled={busy} onClick={() => run(async () => { await api.del(url); setLink(null); })}>Switch off</Button>}
            </div>
          )}
        </div>
      </div>
    </Card>
  );
}
