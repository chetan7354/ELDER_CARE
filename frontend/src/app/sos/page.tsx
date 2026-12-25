"use client";

import { useEffect, useState, useSyncExternalStore } from "react";
import { ApiError, sosButton, SosButtonView, SosView } from "@/lib/api";
import { CallNow, SosLive, SosPress } from "@/components/sos";
import { ErrorBox, Loading } from "@/components/ui";

const onHash = (f: () => void) => { window.addEventListener("hashchange", f); return () => window.removeEventListener("hashchange", f); };

/**
 * The parent's own page: one big button, no sign-in. The private key sits after the # in the link, which
 * browsers never send to a server, so "Add to Home screen" keeps working and no log holds the key.
 */
export default function ParentButtonPage() {
  const token = useSyncExternalStore(onHash, () => window.location.hash.replace(/^#/, ""), () => null);
  const [v, setV] = useState<SosButtonView | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [dismissed, setDismissed] = useState<string | null>(null);

  useEffect(() => {
    if (!token) return;
    let alive = true;
    const load = () => sosButton("view", { token }).then((x) => { if (alive) { setV(x); setError(null); } }).catch((e) => { if (alive) setError(e); });
    void load();
    const t = setInterval(load, 3000);
    return () => { alive = false; clearInterval(t); };
  }, [token]);

  const off = token === "" || (error instanceof ApiError && error.code === "BUTTON_OFF");
  const current: SosView | null = v?.current && v.current.id !== dismissed ? v.current : null;
  return (
    <div className="mx-auto flex max-w-lg flex-col gap-5">
      {v && !off && <h1 className="text-2xl font-semibold">{v.personName}</h1>}
      {off ? (
        <p role="alert" className="rounded-lg border-2 border-red-700 bg-red-50 p-4 text-lg text-red-900">
          This emergency button is switched off. Ask your family for a new link. In an emergency call 112.
        </p>
      ) : <ErrorBox error={error} />}
      {!v && !error && !off && <Loading />}
      {token && v && !off && (current ? (
        <SosLive key={current.id} s={current} me actions={{
          cancel: async () => setV(await sosButton("cancel", { token })),
          findAnother: async () => setV(await sosButton("find-another", { token })),
          again: current.endedAt ? () => setDismissed(current.id)
            : () => void sosButton("start", { token, need: current.need }).then(setV).catch(setError),
        }} />
      ) : (
        <SosPress usesDevice onSend={async (need, at) => setV(await sosButton("start", { token, need, ...(at ?? {}) }))} />
      ))}
      {(!current || current.endedAt) && <CallNow />}
    </div>
  );
}
