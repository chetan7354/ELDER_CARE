"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { api, formatTime, IncidentDetail, IncidentSummary, label } from "@/lib/api";
import { Arrow, Button, Card, ErrorBox, Input, Loading, Note, Select, TextArea } from "@/components/ui";
import { ActiveSosBanner } from "@/components/sos";
import { DispatchPanel } from "@/components/dispatch";

const PRIORITY_STYLE: Record<string, string> = {
  CRITICAL: "bg-alarm text-white", HIGH: "bg-lamp text-ink", MEDIUM: "bg-lamp-wash text-lamp-ink", LOW: "bg-sunk text-ink",
};
const STATUS_TEXT: Record<string, string> = {
  OPEN: "Waiting for family", ESCALATED: "Care team handling", RESOLVED: "Closed",
};
const DELIVERY_TEXT: Record<string, string> = {
  SENT: "Sent", PENDING: "Sending…", FAILED: "Failed", NOT_CONFIGURED: "Not set up (no email account configured)",
};

const categoryText = (c: string) => (c === "SOS_BUTTON" ? "Emergency button pressed" : label(c));

export function PriorityBadge({ p }: { p: string }) {
  return <span className={`rounded-full px-3 py-1 text-sm font-semibold ${PRIORITY_STYLE[p] ?? ""}`}>{label(p)}</span>;
}

export function IncidentRow({ i, href }: { i: IncidentSummary; href: string }) {
  return (
    <li>
      <Link href={href} className="row-link flex flex-wrap items-center justify-between gap-x-4 gap-y-2 rounded-2xl border border-line bg-surface p-4" data-testid="incident-row">
        <span className="flex min-w-0 flex-1 basis-60 flex-col">
          <span className="text-lg font-semibold">{categoryText(i.category)} · {i.seniorName}</span>
          <span className="text-sm text-soft">{i.reference} · {formatTime(i.createdAt)} · {STATUS_TEXT[i.status]}{i.assignedToName ? ` · ${i.assignedToName}` : ""}</span>
        </span>
        <span className="flex items-center gap-3"><PriorityBadge p={i.priority} /><Arrow /></span>
      </Link>
    </li>
  );
}

/** Care team: unresolved incidents, most urgent first. */
export function OpsIncidentList() {
  const [items, setItems] = useState<IncidentSummary[] | null>(null);
  const [error, setError] = useState<unknown>(null);
  useEffect(() => {
    let alive = true;
    const load = () => api.get<IncidentSummary[]>("/ops/incidents").then((x) => { if (alive) setItems(x); }).catch((e) => { if (alive) setError(e); });
    void load();
    const t = setInterval(load, 10000);
    return () => { alive = false; clearInterval(t); };
  }, []);
  return (
    <Card title={`Open incidents${items ? ` (${items.length})` : ""}`}>
      <ErrorBox error={error} />
      {!items && !error && <Loading />}
      {items?.length === 0 && <p className="text-soft">No open incidents.</p>}
      <ul className="flex flex-col gap-2">{items?.map((i) => <IncidentRow key={i.id} i={i} href={`/ops/incidents/${i.id}`} />)}</ul>
    </Card>
  );
}

export function IncidentView({ id, role }: { id: string; role: "family" | "staff" }) {
  const [d, setD] = useState<IncidentDetail | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  const [note, setNote] = useState("");
  const [outcome, setOutcome] = useState("SAFE_CONFIRMED_BY_STAFF");
  const [resolveNote, setResolveNote] = useState("");
  const [done, setDone] = useState<string | null>(null);

  useEffect(() => {
    let alive = true;
    const load = () => api.get<IncidentDetail>(`/incidents/${id}`).then((x) => { if (alive) setD(x); }).catch((e) => { if (alive) setError(e); });
    void load();
    const t = setInterval(load, 10000);
    return () => { alive = false; clearInterval(t); };
  }, [id]);

  const act = async (path: string, body: unknown, message: string) => {
    setBusy(true); setError(null); setDone(null);
    try { setD(await api.post<IncidentDetail>(path, body)); setNote(""); setDone(message); } catch (e) { setError(e); } finally { setBusy(false); }
  };

  if (!d) return error ? <ErrorBox error={error} /> : <Loading />;
  const i = d.incident;
  const closed = i.status === "RESOLVED";
  return (
    <div className="flex flex-col gap-6">
      <Card>
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <h1 className="display text-4xl">{categoryText(i.category)}</h1>
            <p className="mt-3 text-body">{i.reference} · {i.seniorName} · {d.city} · <a className="underline" href={`tel:${d.phone}`}>{d.phone}</a></p>
            <p className="text-soft">Raised {formatTime(i.createdAt)} from {label(i.triggerSource)}</p>
          </div>
          <div className="flex flex-col items-end gap-2">
            <PriorityBadge p={i.priority} />
            <span className="font-semibold" data-testid="incident-status">{STATUS_TEXT[i.status]}</span>
          </div>
        </div>
        {i.priority === "CRITICAL" && !closed && (
          <p role="alert" className="mt-5 rounded-2xl bg-alarm-wash p-4 text-lg text-alarm-ink">
            If you think this is a medical emergency, call <a className="font-bold underline" href="tel:112">112</a> now. Our care team is not an ambulance service.
          </p>
        )}
        {d.detail && <p className="mt-3 text-ink"><span className="font-medium">Details:</span> {d.detail}</p>}
        {d.detailHidden && <p className="mt-3 text-sm text-soft">Details are visible only to people with health access.</p>}
        {closed && <p className="mt-5 rounded-2xl bg-sunk/60 p-4">Closed {formatTime(i.resolvedAt)}: <strong>{label(i.resolutionOutcome ?? "")}</strong>{d.resolutionNote ? `: ${d.resolutionNote}` : ""}</p>}
        {!closed && i.status === "OPEN" && i.escalateAt && (
          <p className="mt-3 text-body">If nobody in the family responds by {formatTime(i.escalateAt)}, our care team takes over.</p>
        )}
      </Card>

      {i.category === "SOS_BUTTON" && !closed && role === "family" && <ActiveSosBanner seniorId={i.seniorId} />}
      <ErrorBox error={error} />
      {done && <Note tone="ok" role="status">{done}</Note>}

      {!closed && role === "family" && (
        <Card title="What did you find out?">
          <div className="flex flex-col gap-3">
            <TextArea label="Note (optional)" maxLength={1000} value={note} onChange={(e) => setNote(e.target.value)} />
            <div className="flex flex-wrap gap-2">
              <Button disabled={busy} onClick={() => act(`/incidents/${id}/family-response`, { action: "CONTACTED_SAFE", note: note || null }, "Thank you. We've recorded that you spoke to them.")}>
                I spoke to them, they&apos;re okay
              </Button>
              <Button variant="secondary" disabled={busy} onClick={() => act(`/incidents/${id}/family-response`, { action: "REQUEST_CALL_AGAIN", note: note || null }, "We're calling them again now.")}>
                Please call them again
              </Button>
              <Button variant="secondary" disabled={busy} onClick={() => act(`/incidents/${id}/family-response`, { action: "REQUEST_VISIT", note: note || null }, "We're asking the nearest verified responder to check on them, and our care team is following up.")}>
                Send someone to check
              </Button>
              <Button variant="danger" disabled={busy} onClick={() => act(`/incidents/${id}/family-response`, { action: "ESCALATE_EMERGENCY", note: note || null }, "Marked as an emergency. Call 112 if they need medical help now.")}>
                It&apos;s an emergency
              </Button>
            </div>
          </div>
        </Card>
      )}

      {!closed && role === "staff" && (
        <Card title="Care team actions">
          <div className="flex flex-col gap-4">
            {!i.assignedToName && <div><Button disabled={busy} onClick={() => act(`/incidents/${id}/assign`, {}, "Assigned to you.")}>I&apos;ll handle this</Button></div>}
            <form className="flex flex-wrap items-end gap-2" onSubmit={(e) => { e.preventDefault(); act(`/incidents/${id}/notes`, { note }, "Note added."); }}>
              <Input label="Add a note to the timeline" maxLength={1000} value={note} onChange={(e) => setNote(e.target.value)} />
              <Button type="submit" variant="secondary" disabled={busy || !note.trim()}>Add note</Button>
            </form>
            <form className="flex flex-col gap-4 rounded-2xl bg-sunk/60 p-4 sm:p-5" onSubmit={(e) => { e.preventDefault(); act(`/incidents/${id}/resolve`, { outcome, note: resolveNote }, "Incident closed."); }}>
              <Select label="Outcome" value={outcome} onChange={(e) => setOutcome(e.target.value)}>
                {["SAFE_CONFIRMED_BY_STAFF", "HELP_ARRANGED", "EMERGENCY_SERVICES_INVOLVED", "FALSE_ALARM", "OTHER"].map((o) => <option key={o} value={o}>{label(o)}</option>)}
              </Select>
              <TextArea label="What was confirmed, and how?" required maxLength={1000} value={resolveNote} onChange={(e) => setResolveNote(e.target.value)} />
              <div><Button type="submit" disabled={busy || !resolveNote.trim()}>Close with this outcome</Button></div>
            </form>
            <p className="text-sm text-soft">Closing needs a note saying what was actually confirmed and how.</p>
          </div>
        </Card>
      )}

      <DispatchPanel d={d} staff={role === "staff"} onChange={setD} />

      <Card title="Timeline">
        <ol className="relative ml-1.5 flex flex-col gap-5 border-l-2 border-line pl-6" aria-label="Incident timeline">
          {d.timeline.map((e, n) => (
            <li key={n} className="relative flex flex-wrap gap-x-3 before:absolute before:-left-[1.98rem] before:top-1.5 before:size-3 before:rounded-full before:border-2 before:border-surface before:bg-peacock">
              <span className="text-soft">{formatTime(e.at)}</span>
              <span className="font-semibold">{label(e.type)}</span>
              <span className="text-soft">{e.actor}</span>
              {e.note && <span className="basis-full text-ink">{e.note}</span>}
            </li>
          ))}
        </ol>
      </Card>

      <Card title="Who was alerted">
        {d.deliveries.length === 0 ? <p className="text-soft">No family member was alerted (nobody is set to receive alerts).</p> : (
          <ul className="flex flex-col divide-y divide-line [&>li]:py-2.5">
            {d.deliveries.map((x, n) => (
              <li key={n}>{x.recipientName} · {x.channel === "IN_APP" ? "In the app" : "Email"}: <strong>{DELIVERY_TEXT[x.status] ?? x.status}</strong>{x.readAt ? " · read" : ""}</li>
            ))}
          </ul>
        )}
      </Card>
    </div>
  );
}

/** Family: alerts for one parent, plus "ask someone to check on them". */
export function SeniorAlertsSection({ seniorId }: { seniorId: string }) {
  const [items, setItems] = useState<IncidentSummary[] | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [note, setNote] = useState("");
  const [open, setOpen] = useState(false);
  const [tick, setTick] = useState(0);
  useEffect(() => {
    let alive = true;
    api.get<IncidentSummary[]>(`/seniors/${seniorId}/incidents`).then((x) => { if (alive) setItems(x); }).catch((e) => { if (alive) setError(e); });
    return () => { alive = false; };
  }, [seniorId, tick]);
  return (
    <Card title="Alerts" actions={!open ? <Button variant="secondary" onClick={() => setOpen(true)}>Ask someone to check on them</Button> : undefined}>
      <div className="flex flex-col gap-3">
        <ErrorBox error={error} />
        {open && (
          <form className="flex flex-col gap-4 rounded-2xl bg-sunk/60 p-4 sm:p-5" onSubmit={async (e) => {
            e.preventDefault();
            try { await api.post(`/seniors/${seniorId}/incidents/visit-request`, { note }); setOpen(false); setNote(""); setTick((n) => n + 1); } catch (err) { setError(err); }
          }}>
            <TextArea label="What's worrying you?" required maxLength={1000} value={note} onChange={(e) => setNote(e.target.value)} />
            <p className="text-sm text-soft">We ask the nearest verified responder to visit, and our care team follows up. For a medical emergency call 112.</p>
            <div className="flex gap-2"><Button type="submit" disabled={!note.trim()}>Send request</Button><Button type="button" variant="secondary" onClick={() => setOpen(false)}>Cancel</Button></div>
          </form>
        )}
        {items?.length === 0 && <p className="text-soft">No alerts in the last 30 days.</p>}
        <ul className="flex flex-col gap-2">{items?.map((i) => <IncidentRow key={i.id} i={i} href={`/family/incidents/${i.id}`} />)}</ul>
      </div>
    </Card>
  );
}
