"use client";

import Link from "next/link";
import { ReactNode, useCallback, useEffect, useRef, useState } from "react";
import { Account, AccountKind, AccountPage, api, formatTime, label, OwnerOverview } from "@/lib/api";
import { useSession } from "@/lib/session";
import { RequireAuth } from "@/components/require-auth";
import { BlockDialog, DeleteDialog, VerifyDialog } from "@/components/account-dialogs";
import { Badge, Button, ErrorBox, Input, Loading, Note, Page as Frame, PageTitle, Tone } from "@/components/ui";

const KINDS: [AccountKind, string][] = [["FAMILY", "Families"], ["HELPER", "Helpers"], ["HOSPITAL", "Hospitals"], ["TEAM", "Team"]];
const VERIFY: Record<string, [string, Tone]> = {
  VERIFIED: ["Verified", "ok"], PENDING: ["Waiting for you to verify", "warn"], SUSPENDED: ["Taken off verified", "neutral"], REJECTED: ["Rejected", "bad"],
};
const SEARCH_HINT: Record<AccountKind, string> = {
  FAMILY: "Name, email, phone, or a parent's name", HELPER: "Name, email, phone or city", HOSPITAL: "Hospital, contact, phone or city", TEAM: "Name or email",
};

function Figure({ n, name, children, testid }: { n: number; name: string; children: ReactNode; testid: string }) {
  return (
    <div className="flex min-w-0 flex-col gap-1 py-5 lg:px-7 lg:first:pl-0">
      <dt className="font-semibold text-body">{name}</dt>
      <dd className="display text-6xl tabular-nums" data-testid={testid}>{n}</dd>
      <dd className="text-sm text-soft">{children}</dd>
    </div>
  );
}

function Overview({ o }: { o: OwnerOverview }) {
  return (
    <section aria-label="Numbers" className="flex flex-col gap-4">
      {(o.liveEmergencies > 0 || o.openAlerts > 0) && (
        <Link href="/ops" className={`flex flex-wrap items-center justify-between gap-3 rounded-[1.75rem] px-6 py-5 text-lg font-semibold ${o.liveEmergencies ? "bg-alarm text-white" : "bg-lamp-wash text-lamp-ink"}`}>
          <span>{o.liveEmergencies > 0 && `${o.liveEmergencies} ${o.liveEmergencies === 1 ? "emergency" : "emergencies"} running now. `}{o.openAlerts > 0 && `${o.openAlerts} open ${o.openAlerts === 1 ? "alert" : "alerts"}.`}</span>
          <span className="underline underline-offset-4">Open operations</span>
        </Link>
      )}
      <dl className="grid grid-cols-2 gap-x-6 divide-line border-y-2 border-ink lg:grid-cols-4 lg:gap-x-0 lg:divide-x">
        <Figure n={o.families} name="Families" testid="count-families">{o.newThisWeek} new sign-ups of all kinds in 7 days</Figure>
        <Figure n={o.parents} name="Parents looked after" testid="count-parents">{o.parentsWithCalls} with daily calls allowed</Figure>
        <Figure n={o.helpers} name="Helpers" testid="count-helpers">{o.helpersVerified} verified, {o.helpersPending} waiting</Figure>
        <Figure n={o.hospitals} name="Hospitals" testid="count-hospitals">{o.hospitalsVerified} verified, {o.hospitalsPending} waiting</Figure>
      </dl>
      <p className="text-body">{o.onDuty} on duty right now · {o.team} in the care team · {o.blocked} blocked</p>
    </section>
  );
}

type Action = { type: "verify" | "block" | "delete"; account: Account };

function Row({ a, canVerify, onAct }: { a: Account; canVerify: boolean; onAct: (x: Action) => void }) {
  const h = a.helper;
  const act = (type: Action["type"]) => () => onAct({ type, account: a });
  return (
    <li className="grid gap-x-8 gap-y-4 py-6 lg:grid-cols-[minmax(0,1fr)_auto] lg:items-center" data-testid="account-row">
      <div className="flex min-w-0 flex-col items-start gap-2">
        <h3 className="title text-2xl break-words">{h?.organisationName ?? a.fullName}</h3>
        <p className="max-w-full break-words text-body">
          {h?.organisationName ? `Contact ${a.fullName} · ` : ""}{h ? `${h.city} · ` : ""}{a.phone && <><a className="link" href={`tel:${a.phone}`}>{a.phone}</a> · </>}{a.email}
        </p>
        <div className="flex flex-wrap gap-2">
          {a.status === "SUSPENDED" && <Badge tone="bad">Blocked</Badge>}
          {h && <Badge tone={VERIFY[h.verificationStatus]?.[1] ?? "neutral"}>{VERIFY[h.verificationStatus]?.[0] ?? label(h.verificationStatus)}</Badge>}
          {h?.onDuty && a.status === "ACTIVE" && <Badge tone="ok">On duty</Badge>}
          {a.kind === "TEAM" && <Badge tone="neutral">{a.role === "ADMIN" ? "Owner" : "Care team"}</Badge>}
          {a.self && <Badge tone="neutral">You</Badge>}
        </div>
        {a.kind === "FAMILY" && (a.parents.length === 0 ? <p className="text-sm text-soft">No parent added yet</p> : (
          <p className="text-body">Looks after {a.parents.map((p, i) => (
            <span key={p.id}>{i > 0 && ", "}<Link className="link" href={`/ops/seniors/${p.id}`}>{p.name}</Link> in {p.city} (as {label(p.relationship).toLowerCase()})</span>
          ))}</p>
        ))}
        {h?.verificationNote && <p className="text-sm text-body">Note{h.verifiedByName ? ` by ${h.verifiedByName}` : ""}: {h.verificationNote}</p>}
        <p className="text-sm text-soft">
          Joined {formatTime(a.createdAt)} · {a.lastLoginAt ? `last signed in ${formatTime(a.lastLoginAt)}` : "not signed in again since joining"}
          {h ? ` · ${h.completedJobs} ${h.completedJobs === 1 ? "person" : "people"} helped${a.kind === "HELPER" && h.hasVehicle ? " · has a vehicle" : ""}` : ""}
        </p>
      </div>
      {!a.self && (
        <div className="flex flex-wrap gap-3">
          {h && canVerify && <Button variant={h.verificationStatus === "VERIFIED" ? "secondary" : "primary"} onClick={act("verify")}>{h.verificationStatus === "VERIFIED" ? "Change" : "Verify"}</Button>}
          <Button variant="secondary" onClick={act("block")}>{a.status === "ACTIVE" ? "Block" : "Unblock"}</Button>
          <Button variant="danger" onClick={act("delete")}>Delete</Button>
        </div>
      )}
    </li>
  );
}

function OwnerHome() {
  const { user } = useSession();
  const [overview, setOverview] = useState<OwnerOverview | null>(null);
  const [kind, setKind] = useState<AccountKind>("FAMILY");
  const [show, setShow] = useState("ALL");
  const [typed, setTyped] = useState("");
  const [q, setQ] = useState("");
  const [page, setPage] = useState(0);
  const [list, setList] = useState<{ key: string; data: AccountPage } | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [action, setAction] = useState<Action | null>(null);
  const [message, setMessage] = useState("");
  const latest = useRef("");

  const key = new URLSearchParams({ kind, show, q, page: String(page) }).toString();
  const load = useCallback(() => {
    latest.current = key;
    api.get<OwnerOverview>("/admin/overview").then(setOverview).catch(setError);
    api.get<AccountPage>(`/admin/accounts?${key}`).then((data) => {
      if (latest.current !== key) return; // an older search answered late
      setError(null);
      if (data.items.length === 0 && data.page > 0) setPage(data.page - 1); // the last one on the page was deleted
      else setList({ key, data });
    }).catch((e) => { if (latest.current === key) setError(e); });
  }, [key]);
  useEffect(() => { load(); }, [load]);
  useEffect(() => { const t = setTimeout(() => { setQ(typed.trim()); setPage(0); }, 300); return () => clearTimeout(t); }, [typed]);

  const pick = (k: AccountKind) => { setKind(k); setShow("ALL"); setPage(0); setTyped(""); setQ(""); };
  const counts: Record<AccountKind, number | undefined> = { FAMILY: overview?.families, HELPER: overview?.helpers, HOSPITAL: overview?.hospitals, TEAM: overview?.team };
  const filters = [["ALL", "All"], ...(kind === "HELPER" || kind === "HOSPITAL" ? [["PENDING", "Waiting to verify"]] : []), ["BLOCKED", "Blocked"]];
  const data = list && new URLSearchParams(list.key).get("kind") === kind ? list.data : null;
  const pages = data ? Math.ceil(data.total / data.pageSize) : 0;
  const close = () => setAction(null);
  const done = (m: string) => { setAction(null); setMessage(m); load(); };

  return (
    <div className="flex flex-col gap-10">
      <PageTitle title="Everyone on CareCircle" intro="See who has joined, verify helpers and hospitals, and block or delete accounts." />
      {overview ? <Overview o={overview} /> : !error && <Loading />}
      <section aria-label="Accounts" className="flex flex-col gap-5">
        <div role="group" aria-label="Kind of account" className="flex flex-wrap gap-2">
          {KINDS.map(([k, text]) => (
            <button key={k} aria-pressed={kind === k} onClick={() => pick(k)}
              className="min-h-12 rounded-full border-[1.5px] border-line-strong bg-white px-5 text-lg font-semibold transition-colors hover:bg-sunk aria-pressed:border-ink aria-pressed:bg-ink aria-pressed:text-white">
              {text}{counts[k] !== undefined && <span className="ml-2 tabular-nums opacity-75">{counts[k]}</span>}
            </button>
          ))}
        </div>
        <div className="flex flex-wrap items-end gap-4">
          <div className="min-w-0 flex-1 basis-72"><Input label="Search" type="search" placeholder={SEARCH_HINT[kind]} value={typed} onChange={(e) => setTyped(e.target.value)} /></div>
          <div role="group" aria-label="Show" className="flex flex-wrap gap-1">
            {filters.map(([code, text]) => (
              <button key={code} aria-pressed={show === code} onClick={() => { setShow(code); setPage(0); }}
                className="min-h-12 rounded-full px-4 font-semibold text-body transition-colors hover:bg-sunk aria-pressed:bg-peacock-wash aria-pressed:text-peacock-deep">{text}</button>
            ))}
          </div>
        </div>
        <div role="status">{message && <Note tone="ok">{message}</Note>}</div>
        <ErrorBox error={error} />
        {!data && !error && <Loading />}
        {data && data.items.length === 0 && (
          <p className="border-t-2 border-ink py-8 text-lg text-soft">{q || show !== "ALL" ? "Nobody matches this." : "Nobody has joined here yet."}</p>
        )}
        {data && data.items.length > 0 && (
          <ul className="divide-y divide-line-strong/50 border-t-2 border-ink">
            {data.items.map((a) => <Row key={a.id} a={a} canVerify={!!user?.staffPermissions.includes("RESPONDER_VERIFY")} onAct={(x) => { setMessage(""); setAction(x); }} />)}
          </ul>
        )}
        {pages > 1 && (
          <nav aria-label="Pages" className="flex items-center gap-4">
            <Button variant="secondary" disabled={page === 0} onClick={() => setPage(page - 1)}>Previous</Button>
            <span className="text-body">Page {page + 1} of {pages}</span>
            <Button variant="secondary" disabled={page + 1 >= pages} onClick={() => setPage(page + 1)}>Next</Button>
          </nav>
        )}
      </section>
      {action?.type === "verify" && <VerifyDialog account={action.account} onClose={close} onDone={done} />}
      {action?.type === "block" && <BlockDialog account={action.account} onClose={close} onDone={done} />}
      {action?.type === "delete" && <DeleteDialog account={action.account} onClose={close} onDone={done} />}
    </div>
  );
}

export default function Page() {
  return <Frame size="xl"><RequireAuth roles={["ADMIN"]}><OwnerHome /></RequireAuth></Frame>;
}
