"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { api, formatTime, InboxItem, SeniorToday } from "@/lib/api";

/** Today's status of each parent and the latest alerts, kept fresh while the page is open. */
export function useFamilyToday() {
  const [today, setToday] = useState<SeniorToday[] | null>(null);
  const [inbox, setInbox] = useState<InboxItem[]>([]);
  const [error, setError] = useState<unknown>(null);
  useEffect(() => {
    let alive = true;
    const load = () => Promise.all([api.get<SeniorToday[]>("/family/dashboard"), api.get<InboxItem[]>("/me/notifications?limit=5")])
      .then(([d, n]) => { if (alive) { setToday(d); setInbox(n); setError(null); } }).catch((e) => { if (alive) setError(e); });
    void load();
    const t = setInterval(load, 30000);
    return () => { alive = false; clearInterval(t); };
  }, []);
  return { today, inbox, error };
}

export function AlertsForYou({ inbox }: { inbox: InboxItem[] }) {
  if (!inbox.some((n) => !n.readAt)) return null;
  return (
    <section>
      <h2 className="title mb-3 text-2xl">Alerts for you</h2>
      <ul className="flex flex-col gap-3">
        {inbox.filter((n) => !n.readAt).map((n) => (
          <li key={n.id}>
            <Link href={n.incidentId ? `/family/incidents/${n.incidentId}` : "/family"}
              onClick={() => { void api.post(`/me/notifications/${n.id}/read`); }}
              className="block rounded-2xl border-l-8 border-lamp bg-lamp-wash px-5 py-4 text-lamp-ink transition-colors hover:border-lamp-ink">
              <span className="block text-lg font-bold">{n.title}</span>
              <span className="block">{formatTime(n.createdAt)} · {n.body}</span>
            </Link>
          </li>
        ))}
      </ul>
    </section>
  );
}
