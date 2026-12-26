"use client";

import Link from "next/link";
import { ReactNode, useEffect, useRef, useState } from "react";
import { Account, api, DeletionPreview } from "@/lib/api";
import { Button, ErrorBox, Input, Loading, Note, TextArea } from "@/components/ui";

const nameOf = (a: Account) => a.helper?.organisationName ?? a.fullName;

function Dialog({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => { ref.current?.showModal(); }, []);
  return (
    <dialog ref={ref} aria-label={title} onClose={onClose}
      className="m-auto w-[min(36rem,calc(100vw-2rem))] rounded-[1.75rem] bg-surface p-6 text-ink backdrop:bg-night/60 sm:p-8">
      <h2 className="title mb-4 text-2xl">{title}</h2>
      <div className="flex flex-col gap-5">{children}</div>
    </dialog>
  );
}

type Props = { account: Account; onClose: () => void; onDone: (message: string) => void };

function useSubmit(run: () => Promise<unknown>, done: () => void) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const submit = async () => {
    setBusy(true); setError(null);
    try { await run(); done(); } catch (e) { setError(e); setBusy(false); }
  };
  return { busy, error, submit };
}

export function VerifyDialog({ account: a, onClose, onDone }: Props) {
  const [note, setNote] = useState("");
  const h = a.helper!;
  const [status, setStatus] = useState(h.verificationStatus === "VERIFIED" ? "SUSPENDED" : "VERIFIED");
  const { busy, error, submit } = useSubmit(() => api.post(`/admin/responders/${h.responderId}/verification`, { status, note }),
    () => onDone(status === "VERIFIED" ? `${nameOf(a)} is verified and can now go on duty.` : `${nameOf(a)} will not be asked to help anyone.`));
  const choices = h.verificationStatus === "VERIFIED"
    ? [["SUSPENDED", "Take off verified", "They stop getting requests at once."]]
    : [["VERIFIED", "Verify", "They can go on duty and get emergency requests."],
      ...(h.verificationStatus === "PENDING" ? [["REJECTED", "Reject", "They can sign in but never get requests."]] : [])];
  return (
    <Dialog title={h.verificationStatus === "VERIFIED" ? `Take ${nameOf(a)} off verified` : `Check ${nameOf(a)}`} onClose={onClose}>
      <p className="text-body">See their ID and papers yourself, and call them on {a.phone ? <a className="link" href={`tel:${a.phone}`}>{a.phone}</a> : "their number"}, before you verify. They will go to people&apos;s homes.</p>
      {choices.length > 1 && (
        <fieldset className="flex flex-col gap-2">
          <legend className="mb-2 font-semibold">Your decision</legend>
          {choices.map(([code, text, hint]) => (
            <label key={code} className={`flex min-h-14 cursor-pointer items-center gap-3 rounded-2xl border-2 px-4 py-2 ${status === code ? "border-peacock bg-peacock-wash" : "border-line-strong bg-white"}`}>
              <input type="radio" name="decision" className="size-5 flex-none accent-peacock" checked={status === code} onChange={() => setStatus(code)} />
              <span><span className="font-semibold">{text}</span><span className="block text-sm text-body">{hint}</span></span>
            </label>
          ))}
        </fieldset>
      )}
      <TextArea label={h.verificationStatus === "VERIFIED" ? "Why?" : "What did you check?"} hint="Kept on record. For example: Aadhaar seen in person." maxLength={1000} value={note} onChange={(e) => setNote(e.target.value)} />
      <ErrorBox error={error} />
      <div className="flex flex-wrap gap-3">
        <Button disabled={busy || !note.trim()} onClick={submit}>{busy ? "Saving…" : "Save decision"}</Button>
        <Button variant="secondary" disabled={busy} onClick={onClose}>Cancel</Button>
      </div>
    </Dialog>
  );
}

export function BlockDialog({ account: a, onClose, onDone }: Props) {
  const block = a.status === "ACTIVE";
  const [reason, setReason] = useState("");
  const { busy, error, submit } = useSubmit(
    () => api.patch(`/admin/users/${a.id}/status`, { status: block ? "SUSPENDED" : "ACTIVE", reason }),
    () => onDone(block ? `${nameOf(a)} is blocked and signed out everywhere.` : `${nameOf(a)} can sign in again.`));
  return (
    <Dialog title={`${block ? "Block" : "Unblock"} ${nameOf(a)}?`} onClose={onClose}>
      <p className="text-body">
        {!block ? "They can sign in again with the same password." : a.kind === "FAMILY"
          ? "They are signed out and can't sign in. Nothing is deleted, and you can unblock them any time. Calls to their parents go on, but this person gets no alerts while blocked."
          : "They are signed out and can't sign in, and get no requests. Nothing is deleted, and you can unblock them any time."}
      </p>
      <Input label="Reason" hint="Kept on record." maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} />
      <ErrorBox error={error} />
      <div className="flex flex-wrap gap-3">
        <Button variant={block ? "danger" : "primary"} disabled={busy || !reason.trim()} onClick={submit}>{block ? "Block account" : "Unblock account"}</Button>
        <Button variant="secondary" disabled={busy} onClick={onClose}>Cancel</Button>
      </div>
    </Dialog>
  );
}

export function DeleteDialog({ account: a, onClose, onDone }: Props) {
  const [plan, setPlan] = useState<DeletionPreview | null>(null);
  const [loadError, setLoadError] = useState<unknown>(null);
  const [reason, setReason] = useState("");
  const [typed, setTyped] = useState("");
  const load = () => api.get<DeletionPreview>(`/admin/accounts/${a.id}/deletion`).then(setPlan).catch(setLoadError);
  // eslint-disable-next-line react-hooks/exhaustive-deps
  useEffect(() => { void load(); }, [a.id]);
  const { busy, error, submit } = useSubmit(async () => {
    try {
      await api.post(`/admin/accounts/${a.id}/deletion`, { reason, parentsErased: plan!.parentsErased.map((p) => p.id) });
    } catch (e) { setTyped(""); await load(); throw e; } // show what is true now before they agree again
  }, () => onDone(`${nameOf(a)} was deleted.`));
  const stuck = !!plan && plan.blockers.length > 0;
  return (
    <Dialog title={`Delete ${nameOf(a)}?`} onClose={onClose}>
      <ErrorBox error={loadError} />
      {!plan && !loadError && <Loading />}
      {stuck && (
        <Note tone="warn">
          <p className="font-semibold">This account can&apos;t be deleted yet.</p>
          <ul className="mt-1 flex flex-col gap-1">{plan.blockers.map((b) => <li key={b.text}>{b.text} <Link className="link" href={b.link}>Open</Link></li>)}</ul>
        </Note>
      )}
      {plan && !stuck && (
        <>
          <p className="text-body">Their name, email, phone and password are erased for good. This can&apos;t be undone. To stop someone for a while, block them instead.</p>
          {plan.parentsErased.length > 0 && (
            <Note tone="bad" data-testid="parents-erased">
              <strong>{plan.parentsErased.map((p) => p.name).join(", ")}</strong> will be deleted too, because nobody else in the family is on CareCircle.
              Their calls stop, and their health details, medicines and contacts are erased.
            </Note>
          )}
          {plan.handOvers.map((h) => (
            <Note key={h.parentId} tone="ok"><strong>{h.newPrimaryName}</strong> becomes the main family member for {h.parentName}. Nothing about {h.parentName} is deleted.</Note>
          ))}
          <Input label="Reason" hint="Kept on record." maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} />
          <Input label="Type DELETE to confirm" autoComplete="off" autoCapitalize="characters" value={typed} onChange={(e) => setTyped(e.target.value)} />
        </>
      )}
      <ErrorBox error={error} />
      <div className="flex flex-wrap gap-3">
        {plan && !stuck && <Button variant="danger" disabled={busy || !reason.trim() || typed.trim().toUpperCase() !== "DELETE"} onClick={submit}>{busy ? "Deleting…" : "Delete for good"}</Button>}
        <Button variant="secondary" disabled={busy} onClick={onClose}>{stuck ? "Close" : "Keep account"}</Button>
      </div>
    </Dialog>
  );
}
