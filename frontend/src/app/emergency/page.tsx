"use client";

import { useSearchParams } from "next/navigation";
import { Suspense, useCallback, useEffect, useState } from "react";
import { api, ApiError, devicePoint, SeniorSummary, SosView } from "@/lib/api";
import { useSession } from "@/lib/session";
import { RequireAuth } from "@/components/require-auth";
import { CallNow, SosLive, SosPress } from "@/components/sos";
import { ErrorBox, Input, Loading } from "@/components/ui";

const PHONE_KEY = "carecircle.sos.phone";
const savedPhone = () => { try { return localStorage.getItem(PHONE_KEY) ?? ""; } catch { return ""; } };

function Emergency({ initial }: { initial: string }) {
  const { user } = useSession();
  const [who, setWho] = useState(initial);
  const [seniors, setSeniors] = useState<SeniorSummary[]>([]);
  const [open, setOpen] = useState<SosView[] | null>(null);
  const [ended, setEnded] = useState<SosView | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [phone, setPhone] = useState(() => user?.phone ?? (savedPhone() || "+91"));

  const mine = open?.find((s) => (who === "me" ? s.source === "SELF" : s.seniorId === who)) ?? null;
  const currentId = mine?.id;

  useEffect(() => {
    if (user?.role === "FAMILY") api.get<SeniorSummary[]>("/seniors").then(setSeniors).catch(() => undefined);
  }, [user?.role]);
  useEffect(() => {
    let alive = true;
    const load = async () => {
      try {
        const now = await api.get<SosView[]>("/sos/active");
        // The one we were following has ended: show how it ended instead of dropping back to the button.
        const last = currentId && !now.some((s) => s.id === currentId) ? await api.get<SosView>(`/sos/${currentId}`) : null;
        if (!alive) return;
        setOpen(now); setError(null);
        if (last) setEnded(last);
      } catch (e) { if (alive) setError(e); }
    };
    void load();
    const t = setInterval(load, 3000);
    return () => { alive = false; clearInterval(t); };
  }, [currentId]);

  const put = useCallback((v: SosView) => {
    if (v.endedAt) { setEnded(v); setOpen((xs) => (xs ?? []).filter((x) => x.id !== v.id)); }
    else { setEnded(null); setOpen((xs) => [v, ...(xs ?? []).filter((x) => x.id !== v.id)]); }
  }, []);

  const cleanPhone = phone.replace(/[\s-]/g, "");
  const phoneOk = /^\+[1-9][0-9]{7,14}$/.test(cleanPhone);
  const start = async (need: string, at: { latitude: number; longitude: number; accuracyM: number } | null) => {
    if (who === "me" && phoneOk) { try { localStorage.setItem(PHONE_KEY, cleanPhone); } catch { /* private mode */ } }
    put(await api.post<SosView>("/sos", { seniorId: who === "me" ? null : who, need, ...(at ?? {}), contactPhone: who === "me" && phoneOk ? cleanPhone : null }));
  };
  const shown = mine ?? (ended && (who === "me" ? ended.source === "SELF" : ended.seniorId === who) ? ended : null);
  const chosen = seniors.find((s) => s.id === who);

  return (
    <div className="mx-auto flex max-w-lg flex-col gap-5">
      <h1 className="text-2xl font-semibold">Emergency help</h1>
      <ErrorBox error={error} />
      {open === null && !error ? <Loading /> : shown ? (
        <SosLive key={shown.id} s={shown} me={shown.source === "SELF"} actions={{
          cancel: async () => put(await api.post<SosView>(`/sos/${shown.id}/cancel`)),
          findAnother: async () => put(await api.post<SosView>(`/sos/${shown.id}/find-another`)),
          shareLocation: shown.source !== "SELF" ? undefined : async () => {
            const p = await devicePoint(15000);
            if (!p) throw new ApiError(0, "NO_LOCATION", "This phone couldn't find your location. Allow location in the browser settings, or call 112.");
            put(await api.put<SosView>(`/sos/${shown.id}/location`, p));
          },
          again: shown.endedAt ? () => setEnded(null) : () => void start(shown.need, null).catch(setError),
        }} />
      ) : (
        <>
          {seniors.length > 0 && (
            <fieldset>
              <legend className="mb-2 font-medium">Who needs help?</legend>
              <div className="flex flex-wrap gap-2">
                {[{ id: "me", name: "Me" }, ...seniors.map((s) => ({ id: s.id, name: `${s.preferredName}${s.honorific ? ` ${s.honorific}` : ""}` }))].map((o) => (
                  <label key={o.id} className={`inline-flex min-h-11 cursor-pointer items-center gap-2 rounded-full border-2 bg-white px-4 ${who === o.id ? "border-red-700 font-semibold" : "border-slate-300"}`}>
                    <input type="radio" name="who" className="h-4 w-4 accent-red-700" checked={who === o.id} onChange={() => setWho(o.id)} />{o.name}
                  </label>
                ))}
              </div>
            </fieldset>
          )}
          <SosPress key={who} usesDevice={who === "me"} onSend={start} />
          <p className="text-slate-700">
            {who === "me"
              ? "We send your location, name and number to the verified helper or hospital who accepts. Others only see how far away you are."
              : `Help goes to the home saved for ${chosen?.preferredName ?? "them"}, not to where you are now.`}
          </p>
          {who === "me" && !user?.phone && (
            <Input label="Your mobile number, so the helper can call you" inputMode="tel" autoComplete="tel" value={phone} onChange={(e) => setPhone(e.target.value)}
              hint="With country code, e.g. +919876543210. This phone remembers it." />
          )}
          <CallNow />
          <p className="text-sm text-slate-600">CareCircle is not an ambulance service. If life is in danger, call 112 first.</p>
        </>
      )}
    </div>
  );
}

/** Keyed by the link's person: the browser may keep this page alive, and a stale choice would send help to the wrong home. */
function ForPerson() {
  const initial = useSearchParams().get("for") ?? "me";
  return <Emergency key={initial} initial={initial} />;
}

export default function Page() {
  return (
    <Suspense fallback={<Loading />}>
      <RequireAuth roles={["FAMILY", "RESPONDER"]}><ForPerson /></RequireAuth>
    </Suspense>
  );
}
