"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import {
  api, ConsentOverview, EmergencyContact, FamilyMember, HealthProfile, Invitation, RELATIONSHIPS, SeniorDetail, label,
} from "@/lib/api";
import { Button, Card, Checkbox, ErrorBox, Input, Loading, Select, TextArea, fieldError } from "./ui";

export function statusExplanation(s: SeniorDetail) {
  switch (s.status) {
    case "PENDING_CONSENT":
      return `No calls are being made yet. Our care team needs to speak with ${s.preferredName} and record their consent first.`;
    case "ACTIVE":
      return `${s.preferredName} has agreed to check-in calls. Check-in results will appear here once calling is switched on. This status does not mean they have been checked on today.`;
    case "PAUSED":
      return `Check-in calls are paused, usually because ${s.preferredName} asked us to stop. We respect that; our team will follow up.`;
    default:
      return "This profile is inactive.";
  }
}

export function ConsentSection({ seniorId }: { seniorId: string }) {
  const [c, setC] = useState<ConsentOverview | null>(null);
  const [error, setError] = useState<unknown>(null);
  useEffect(() => { api.get<ConsentOverview>(`/seniors/${seniorId}/consents`).then(setC).catch(setError); }, [seniorId]);
  return (
    <Card title="Consent">
      <ErrorBox error={error} />
      {!c && !error && <Loading />}
      {c && (
        <ul className="grid gap-2 sm:grid-cols-2">
          {c.current.map((p) => (
            <li key={p.purpose} className="flex justify-between gap-3 rounded-2xl bg-sunk/60 px-4 py-3">
              <span>{label(p.purpose)}</span>
              <span className={p.status === "GRANTED" ? "font-semibold text-peacock-deep" : "text-soft"}>
                {p.status === "NOT_RECORDED" ? "Not asked yet" : label(p.status)}
              </span>
            </li>
          ))}
        </ul>
      )}
      <p className="mt-3 text-sm text-soft">Consent comes from your parent directly. Family members can&apos;t give it on their behalf.</p>
    </Card>
  );
}

export function FamilySection({ senior }: { senior: SeniorDetail }) {
  const canManage = senior.myAccess.isPrimary || senior.myAccess.canManageFamily;
  const [members, setMembers] = useState<FamilyMember[] | null>(null);
  const [invites, setInvites] = useState<Invitation[]>([]);
  const [error, setError] = useState<unknown>(null);
  const [link, setLink] = useState<string | null>(null);
  const [form, setForm] = useState({ email: "", relationship: "DAUGHTER", canViewHealth: false, canManageMedications: false, canManageSchedule: false, canManageFamily: false });
  const [busy, setBusy] = useState(false);

  const load = useCallback(() => Promise.all([
    api.get<FamilyMember[]>(`/seniors/${senior.id}/family`),
    canManage ? api.get<Invitation[]>(`/seniors/${senior.id}/invitations`) : Promise.resolve([] as Invitation[]),
  ]).then(([m, i]) => { setMembers(m); setInvites(i); }).catch(setError), [senior.id, canManage]);
  useEffect(() => { void load(); }, [load]);

  async function invite(e: FormEvent) {
    e.preventDefault();
    setBusy(true); setError(null); setLink(null);
    try {
      const r = await api.post<{ token: string }>(`/seniors/${senior.id}/invitations`, { ...form, email: form.email.trim() });
      setLink(`${window.location.origin}/invite?token=${encodeURIComponent(r.token)}`);
      setForm({ ...form, email: "" });
      await load();
    } catch (err) { setError(err); } finally { setBusy(false); }
  }

  async function revoke(id: string) {
    setError(null);
    try { await api.del(`/seniors/${senior.id}/invitations/${id}`); await load(); } catch (e) { setError(e); }
  }

  async function remove(m: FamilyMember) {
    if (!window.confirm(`Remove ${m.fullName} from ${senior.preferredName}'s family circle?`)) return;
    setError(null);
    try { await api.del(`/seniors/${senior.id}/family/${m.relationshipId}`); await load(); } catch (e) { setError(e); }
  }

  return (
    <Card title="Family circle">
      <div className="flex flex-col gap-4">
        <ErrorBox error={error} />
        {!members && <Loading />}
        <ul className="divide-y divide-line">
          {members?.map((m) => (
            <li key={m.relationshipId} className="flex flex-wrap items-center justify-between gap-2 py-3">
              <div>
                <p className="text-lg font-semibold">{m.fullName} <span className="text-base font-normal text-soft">· {label(m.relationship)}{m.isPrimary ? " · Primary" : ""}</span></p>
                <p className="text-sm text-soft">
                  {[m.canViewHealth && "Health info", m.canManageMedications && "Medicines", m.canManageSchedule && "Schedule",
                    m.canManageFamily && "Manage family", m.receivesAlerts && "Gets alerts"].filter(Boolean).join(" · ") || "View only"}
                </p>
              </div>
              {canManage && !m.isPrimary && <Button variant="danger" onClick={() => remove(m)}>Remove</Button>}
            </li>
          ))}
        </ul>

        {canManage && (
          <form onSubmit={invite} className="flex flex-col gap-4 rounded-2xl bg-sunk/60 p-4 sm:p-5">
            <h3 className="title text-xl">Invite a family member</h3>
            <div className="grid gap-4 sm:grid-cols-2">
              <Input label="Their email" type="email" required value={form.email}
                onChange={(e) => setForm({ ...form, email: e.target.value })} error={fieldError(error, "email")} />
              <Select label={`Their relationship to ${senior.preferredName}`} value={form.relationship}
                onChange={(e) => setForm({ ...form, relationship: e.target.value })}>
                {RELATIONSHIPS.map((r) => <option key={r} value={r}>{label(r)}</option>)}
              </Select>
            </div>
            <Checkbox label="Can see health information" checked={form.canViewHealth} onChange={(v) => setForm({ ...form, canViewHealth: v })} />
            <Checkbox label="Can manage medicines" checked={form.canManageMedications} onChange={(v) => setForm({ ...form, canManageMedications: v })} />
            <Checkbox label="Can change call schedule" checked={form.canManageSchedule} onChange={(v) => setForm({ ...form, canManageSchedule: v })} />
            <Checkbox label="Can manage family members" checked={form.canManageFamily} onChange={(v) => setForm({ ...form, canManageFamily: v })} />
            <div><Button type="submit" disabled={busy}>{busy ? "Creating…" : "Create invitation link"}</Button></div>
            {link && (
              <div className="rounded-2xl bg-peacock-wash p-4" role="status">
                <p className="font-medium text-peacock-deep">Send this link to them yourself (it is shown only once and expires in 7 days):</p>
                <p className="mt-1 break-all font-mono text-sm">{link}</p>
                <Button variant="secondary" className="mt-2" type="button" onClick={() => navigator.clipboard.writeText(link)}>Copy link</Button>
                <p className="mt-2 text-sm text-body">They must sign in with the same email to accept.</p>
              </div>
            )}
          </form>
        )}

        {canManage && invites.length > 0 && (
          <div>
            <h3 className="title mb-2 text-xl">Invitations</h3>
            <ul className="divide-y divide-line">
              {invites.map((i) => (
                <li key={i.id} className="flex flex-wrap items-center justify-between gap-2 py-2">
                  <span>{i.email ?? i.phone} · {label(i.relationship)} · <span className="text-soft">{label(i.state)}</span></span>
                  {i.state === "PENDING" && <Button variant="secondary" onClick={() => revoke(i.id)}>Revoke</Button>}
                </li>
              ))}
            </ul>
          </div>
        )}
      </div>
    </Card>
  );
}

export function ContactsSection({ senior }: { senior: SeniorDetail }) {
  const canManage = senior.myAccess.isPrimary || senior.myAccess.canManageFamily;
  const [contacts, setContacts] = useState<EmergencyContact[] | null>(null);
  const [error, setError] = useState<unknown>(null);
  const empty = { name: "", phone: "+91", relationship: "", trustedLocalContact: false, hasKeyAccess: false, contactHasAgreed: false, notes: "" };
  const [form, setForm] = useState(empty);
  const [open, setOpen] = useState(false);

  const load = useCallback(() => api.get<EmergencyContact[]>(`/seniors/${senior.id}/emergency-contacts`).then(setContacts).catch(setError), [senior.id]);
  useEffect(() => { void load(); }, [load]);

  async function add(e: FormEvent) {
    e.preventDefault();
    setError(null);
    try {
      await api.post(`/seniors/${senior.id}/emergency-contacts`, { ...form, phone: form.phone.replace(/\s/g, ""), notes: form.notes || null });
      setForm(empty); setOpen(false); await load();
    } catch (err) { setError(err); }
  }

  async function del(c: EmergencyContact) {
    if (!window.confirm(`Remove ${c.name}?`)) return;
    try { await api.del(`/seniors/${senior.id}/emergency-contacts/${c.id}`); await load(); } catch (e) { setError(e); }
  }

  return (
    <Card title="Neighbours & emergency contacts"
      actions={canManage && !open ? <Button variant="secondary" onClick={() => setOpen(true)}>Add contact</Button> : null}>
      <div className="flex flex-col gap-4">
        <ErrorBox error={error} />
        {contacts?.length === 0 && <p className="text-body">A nearby neighbour who can check in person is the fastest help when a call goes unanswered.</p>}
        <ul className="divide-y divide-line">
          {contacts?.map((c) => (
            <li key={c.id} className="flex flex-wrap items-center justify-between gap-2 py-3">
              <div>
                <p className="text-lg font-semibold">{c.name} <span className="text-base font-normal text-soft">· {c.relationship} · {c.phone}</span></p>
                <p className="text-sm text-soft">
                  {[c.trustedLocalContact && "Can do welfare checks", c.hasKeyAccess && "Has a key"].filter(Boolean).join(" · ") || "Emergency contact"}
                </p>
              </div>
              {canManage && <Button variant="danger" onClick={() => del(c)}>Remove</Button>}
            </li>
          ))}
        </ul>
        {open && (
          <form onSubmit={add} className="flex flex-col gap-4 rounded-2xl bg-sunk/60 p-4 sm:p-5">
            <div className="grid gap-4 sm:grid-cols-2">
              <Input label="Name" required value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} />
              <Input label="Phone" required value={form.phone} inputMode="tel" onChange={(e) => setForm({ ...form, phone: e.target.value })} error={fieldError(error, "phone")} />
              <Input label="Relationship" hint="e.g. Neighbour, Nephew" required value={form.relationship} onChange={(e) => setForm({ ...form, relationship: e.target.value })} />
            </div>
            <Checkbox label="They can visit to check in person" checked={form.trustedLocalContact} onChange={(v) => setForm({ ...form, trustedLocalContact: v })} />
            <Checkbox label="They have a spare key" checked={form.hasKeyAccess} onChange={(v) => setForm({ ...form, hasKeyAccess: v })} />
            <Checkbox label="They have agreed to be contacted" hint="Required for anyone who will be asked to visit." checked={form.contactHasAgreed} onChange={(v) => setForm({ ...form, contactHasAgreed: v })} />
            <TextArea label="Notes (optional)" value={form.notes} onChange={(e) => setForm({ ...form, notes: e.target.value })} />
            <div className="flex gap-2"><Button type="submit">Save contact</Button><Button type="button" variant="secondary" onClick={() => setOpen(false)}>Cancel</Button></div>
          </form>
        )}
      </div>
    </Card>
  );
}

export function HealthSection({ senior }: { senior: SeniorDetail }) {
  const canEdit = senior.myAccess.staff || (senior.myAccess.canViewHealth && (senior.myAccess.isPrimary || senior.myAccess.canManageMedications));
  const [h, setH] = useState<HealthProfile | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [saved, setSaved] = useState(false);
  useEffect(() => { api.get<HealthProfile>(`/seniors/${senior.id}/health-profile`).then(setH).catch(setError); }, [senior.id]);

  async function save(e: FormEvent) {
    e.preventDefault();
    if (!h) return;
    setError(null); setSaved(false);
    try {
      setH(await api.put<HealthProfile>(`/seniors/${senior.id}/health-profile`, {
        version: h.version, conditionsSummary: h.conditionsSummary, mobilityNotes: h.mobilityNotes, allergiesNotes: h.allergiesNotes,
        primaryDoctorName: h.primaryDoctorName, primaryDoctorPhone: h.primaryDoctorPhone || null, bloodGroup: h.bloodGroup || null,
      }));
      setSaved(true);
    } catch (err) { setError(err); }
  }

  if (error && !h) return <Card title="Health notes"><ErrorBox error={error} /></Card>;
  if (!h) return <Card title="Health notes"><Loading /></Card>;
  const set = (k: keyof HealthProfile) => (e: { target: { value: string } }) => setH({ ...h, [k]: e.target.value });
  return (
    <Card title="Health notes">
      <form onSubmit={save} className="flex flex-col gap-4">
        <p className="text-sm text-soft">Only what helps us care gently. Our AI never diagnoses or gives medicine advice.</p>
        <ErrorBox error={error} />
        <TextArea label="Conditions to be aware of" disabled={!canEdit} value={h.conditionsSummary ?? ""} onChange={set("conditionsSummary")} />
        <TextArea label="Mobility" disabled={!canEdit} value={h.mobilityNotes ?? ""} onChange={set("mobilityNotes")} />
        <TextArea label="Allergies" disabled={!canEdit} value={h.allergiesNotes ?? ""} onChange={set("allergiesNotes")} />
        <div className="grid gap-4 sm:grid-cols-3">
          <Input label="Doctor's name" disabled={!canEdit} value={h.primaryDoctorName ?? ""} onChange={set("primaryDoctorName")} />
          <Input label="Doctor's phone" disabled={!canEdit} value={h.primaryDoctorPhone ?? ""} onChange={set("primaryDoctorPhone")} error={fieldError(error, "primaryDoctorPhone")} />
          <Select label="Blood group" disabled={!canEdit} value={h.bloodGroup ?? ""} onChange={set("bloodGroup")}>
            <option value="">Unknown</option>
            {["A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-"].map((b) => <option key={b}>{b}</option>)}
          </Select>
        </div>
        {canEdit && <div className="flex items-center gap-3"><Button type="submit">Save health notes</Button>{saved && <span role="status" className="text-peacock-deep">Saved</span>}</div>}
      </form>
    </Card>
  );
}
