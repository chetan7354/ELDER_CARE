"use client";

import { FormEvent, useEffect, useState } from "react";
import { api, DOSE_STATUS, DoseRecord, Medication, SeniorDetail, label } from "@/lib/api";
import { Button, Card, Checkbox, ErrorBox, Input, Loading, Select, TextArea, fieldError } from "@/components/ui";

const SLOTS = ["MORNING", "AFTERNOON", "EVENING"];
const TONE = { ok: "bg-teal-100 text-teal-900", warn: "bg-amber-100 text-amber-900", bad: "bg-red-100 text-red-900", neutral: "bg-slate-100 text-slate-800" };

function todayIST() {
  return new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Kolkata" }).format(new Date());
}

type Form = {
  name: string; spokenName: string; dosageText: string; instructions: string; prescriberName: string; prescriberPhone: string;
  slots: string[]; startDate: string; endDate: string;
};
const empty = (): Form => ({ name: "", spokenName: "", dosageText: "", instructions: "", prescriberName: "", prescriberPhone: "",
  slots: ["MORNING"], startDate: todayIST(), endDate: "" });
const toForm = (m: Medication): Form => ({ name: m.name, spokenName: m.spokenName ?? "", dosageText: m.dosageText ?? "",
  instructions: m.instructions ?? "", prescriberName: m.prescriberName ?? "", prescriberPhone: m.prescriberPhone ?? "",
  slots: m.slots, startDate: m.startDate, endDate: m.endDate ?? "" });

function MedicationForm({ initial, submitLabel, onSubmit, onCancel }:
  { initial: Form; submitLabel: string; onSubmit: (f: Form) => Promise<void>; onCancel?: () => void }) {
  const [f, setF] = useState(initial);
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  const set = (k: keyof Form) => (e: { target: { value: string } }) => setF({ ...f, [k]: e.target.value });
  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true); setError(null);
    try { await onSubmit(f); } catch (err) { setError(err); } finally { setBusy(false); }
  }
  return (
    <form onSubmit={submit} className="flex flex-col gap-3">
      <ErrorBox error={error} />
      <div className="grid gap-3 sm:grid-cols-2">
        <Input label="Medicine name (as on the prescription)" required maxLength={120} value={f.name} onChange={set("name")} error={fieldError(error, "name")} />
        <Input label="How should we say it on the call?" maxLength={120} value={f.spokenName} onChange={set("spokenName")}
          hint="Optional, e.g. “BP ki goli”. Leave empty to use the name." />
        <Input label="Dose (copy from the prescription)" maxLength={200} value={f.dosageText} onChange={set("dosageText")}
          hint="Shown to family as written. We never change or suggest doses." />
        <Input label="Prescribing doctor" maxLength={120} value={f.prescriberName} onChange={set("prescriberName")} />
        <Input label="Doctor's phone" maxLength={20} value={f.prescriberPhone} onChange={set("prescriberPhone")} error={fieldError(error, "prescriberPhone")} />
      </div>
      <TextArea label="Instructions (optional, as the doctor wrote)" maxLength={500} value={f.instructions} onChange={set("instructions")} />
      <fieldset className="flex flex-col gap-2">
        <legend className="font-medium text-slate-800">Asked about on which check-in calls?</legend>
        <div className="flex flex-wrap gap-6">
          {SLOTS.map((s) => (
            <Checkbox key={s} label={label(s)} checked={f.slots.includes(s)}
              onChange={(v) => setF({ ...f, slots: v ? [...f.slots, s] : f.slots.filter((x) => x !== s) })} />
          ))}
        </div>
        {fieldError(error, "slots") && <p className="text-sm text-red-700">Pick at least one.</p>}
      </fieldset>
      <div className="grid gap-3 sm:grid-cols-2">
        <Input label="Start date" type="date" required value={f.startDate} onChange={set("startDate")} />
        <Input label="End date (optional)" type="date" value={f.endDate} onChange={set("endDate")} />
      </div>
      <div className="flex flex-wrap gap-2">
        <Button type="submit" disabled={busy || f.slots.length === 0}>{submitLabel}</Button>
        {onCancel && <Button type="button" variant="secondary" onClick={onCancel}>Cancel</Button>}
      </div>
    </form>
  );
}

function payload(f: Form, version?: number) {
  const n = (s: string) => (s.trim() ? s.trim() : null);
  return { name: f.name.trim(), spokenName: n(f.spokenName), dosageText: n(f.dosageText), instructions: n(f.instructions),
    prescriberName: n(f.prescriberName), prescriberPhone: n(f.prescriberPhone), slots: f.slots, startDate: f.startDate,
    endDate: n(f.endDate), version };
}

function sourceText(d: DoseRecord) {
  switch (d.source) {
    case "AI_CALL": return "said on the check-in call";
    case "FAMILY": return `recorded by ${d.recordedByName ?? "family"}`;
    case "STAFF": return "recorded by the care team";
    default: return "check-in couldn't reach them";
  }
}

export function MedicationsSection({ senior }: { senior: SeniorDetail }) {
  const a = senior.myAccess;
  const canEdit = a.staff || (a.canViewHealth && (a.isPrimary || a.canManageMedications));
  const base = `/seniors/${senior.id}/medications`;
  const [meds, setMeds] = useState<Medication[] | null>(null);
  const [doses, setDoses] = useState<DoseRecord[]>([]);
  const [error, setError] = useState<unknown>(null);
  const [adding, setAdding] = useState(false);
  const [editing, setEditing] = useState<string | null>(null);
  const [stopping, setStopping] = useState<string | null>(null);
  const [reason, setReason] = useState("");
  const [tick, setTick] = useState(0);
  const reload = () => setTick((n) => n + 1);

  useEffect(() => {
    let alive = true;
    Promise.all([api.get<Medication[]>(base), api.get<DoseRecord[]>(`${base}/history?days=7`)])
      .then(([m, d]) => { if (alive) { setMeds(m); setDoses(d); } })
      .catch((e) => { if (alive) setError(e); });
    return () => { alive = false; };
  }, [base, tick]);

  if (error && !meds) return <Card title="Medicines"><ErrorBox error={error} /></Card>;
  if (!meds) return <Card title="Medicines"><Loading /></Card>;
  const active = meds.filter((m) => m.status === "ACTIVE");
  const stopped = meds.filter((m) => m.status === "STOPPED");

  return (
    <Card title="Medicines" actions={canEdit && !adding ? <Button variant="secondary" onClick={() => setAdding(true)}>Add a medicine</Button> : undefined}>
      <div className="flex flex-col gap-5">
        <p className="text-sm text-slate-600">
          On each check-in call we ask about the medicines due then, by name, and record the answer. We never assume a medicine was taken,
          and we never advise on doses or stopping a medicine.
        </p>
        <ErrorBox error={error} />
        {adding && (
          <div className="rounded-lg border border-slate-200 p-4">
            <h3 className="mb-3 font-semibold">Add a medicine</h3>
            <MedicationForm initial={empty()} submitLabel="Save medicine" onCancel={() => setAdding(false)}
              onSubmit={async (f) => { await api.post(base, payload(f)); setAdding(false); reload(); }} />
          </div>
        )}
        {active.length === 0 && !adding && <p className="text-slate-700">No medicines added yet{canEdit ? "." : ". Ask the primary family member to add them."}</p>}
        <ul className="flex flex-col divide-y divide-slate-100">
          {active.map((m) => (
            <li key={m.id} className="py-3" data-testid="medication">
              {editing === m.id ? (
                <MedicationForm initial={toForm(m)} submitLabel="Save changes" onCancel={() => setEditing(null)}
                  onSubmit={async (f) => { await api.put(`${base}/${m.id}`, payload(f, m.version)); setEditing(null); reload(); }} />
              ) : (
                <div className="flex flex-col gap-1">
                  <div className="flex flex-wrap items-baseline justify-between gap-2">
                    <p className="font-semibold">{m.name}{m.spokenName && <span className="font-normal text-slate-600"> · said as “{m.spokenName}”</span>}</p>
                    <p className="text-sm text-slate-700">{m.slots.map(label).join(", ")}</p>
                  </div>
                  {m.dosageText && <p className="text-sm">Dose as entered: {m.dosageText}</p>}
                  {m.instructions && <p className="text-sm text-slate-700">{m.instructions}</p>}
                  <p className="text-sm text-slate-600">
                    From {m.startDate}{m.endDate ? ` to ${m.endDate}` : ""}{m.prescriberName ? ` · prescribed by ${m.prescriberName}` : ""}
                  </p>
                  {canEdit && stopping !== m.id && (
                    <div className="mt-1 flex gap-2">
                      <Button variant="secondary" onClick={() => setEditing(m.id)}>Edit</Button>
                      <Button variant="danger" onClick={() => { setStopping(m.id); setReason(""); }}>Stop</Button>
                    </div>
                  )}
                  {stopping === m.id && (
                    <form className="mt-2 flex flex-wrap items-end gap-2" onSubmit={async (e) => {
                      e.preventDefault();
                      try { await api.post(`${base}/${m.id}/stop`, { reason }); setStopping(null); reload(); } catch (err) { setError(err); }
                    }}>
                      <Input label="Why is it stopped? (e.g. doctor changed the prescription)" required maxLength={300} value={reason} onChange={(e) => setReason(e.target.value)} />
                      <Button type="submit" variant="danger" disabled={!reason.trim()}>Stop asking about it</Button>
                      <Button type="button" variant="secondary" onClick={() => setStopping(null)}>Cancel</Button>
                    </form>
                  )}
                </div>
              )}
            </li>
          ))}
        </ul>

        <section>
          <h3 className="mb-2 font-semibold">Last 7 days</h3>
          {doses.length === 0 ? <p className="text-slate-700">No answers recorded yet. They appear after each check-in call.</p> : (
            <ul className="flex flex-col divide-y divide-slate-100" aria-label="Medicine answers">
              {doses.map((d) => {
                const st = DOSE_STATUS[d.status] ?? { text: label(d.status), tone: "neutral" as const };
                return (
                  <li key={d.id} className="flex flex-wrap items-center justify-between gap-2 py-2">
                    <span><span className="font-medium">{d.medicationName}</span> <span className="text-slate-600">· {d.doseDate} {label(d.slot)} · {sourceText(d)}{d.note ? ` · “${d.note}”` : ""}</span></span>
                    <span className={`rounded-full px-3 py-1 text-sm font-medium ${TONE[st.tone]}`}>{st.text}</span>
                  </li>
                );
              })}
            </ul>
          )}
        </section>

        {canEdit && active.length > 0 && <RecordDose base={base} meds={active} onDone={reload} />}
        {stopped.length > 0 && (
          <details>
            <summary className="cursor-pointer text-slate-700">Stopped medicines ({stopped.length})</summary>
            <ul className="mt-2 flex flex-col gap-1 text-sm text-slate-700">
              {stopped.map((m) => <li key={m.id}>{m.name}{m.stoppedReason ? `: ${m.stoppedReason}` : ""}</li>)}
            </ul>
          </details>
        )}
      </div>
    </Card>
  );
}

function RecordDose({ base, meds, onDone }: { base: string; meds: Medication[]; onDone: () => void }) {
  const [medId, setMedId] = useState(meds[0].id);
  const [date, setDate] = useState(todayIST());
  const [slot, setSlot] = useState("MORNING");
  const [status, setStatus] = useState("TAKEN_CONFIRMED");
  const [note, setNote] = useState("");
  const [error, setError] = useState<unknown>(null);
  const [saved, setSaved] = useState(false);
  return (
    <details className="rounded-lg border border-slate-200 p-4">
      <summary className="cursor-pointer font-medium">Record something you checked yourself</summary>
      <form className="mt-3 flex flex-col gap-3" onSubmit={async (e) => {
        e.preventDefault(); setError(null); setSaved(false);
        try { await api.post(`${base}/${medId}/doses`, { doseDate: date, slot, status, note: note.trim() || null }); setSaved(true); setNote(""); onDone(); }
        catch (err) { setError(err); }
      }}>
        <p className="text-sm text-slate-600">For example, you phoned and they told you. This replaces the call&apos;s answer for that dose.</p>
        <ErrorBox error={error} />
        <div className="grid gap-3 sm:grid-cols-2">
          <Select label="Medicine" value={medId} onChange={(e) => setMedId(e.target.value)}>
            {meds.map((m) => <option key={m.id} value={m.id}>{m.name}</option>)}
          </Select>
          <Input label="Date" type="date" max={todayIST()} value={date} onChange={(e) => setDate(e.target.value)} />
          <Select label="Which dose" value={slot} onChange={(e) => setSlot(e.target.value)}>
            {SLOTS.map((s) => <option key={s} value={s}>{label(s)}</option>)}
          </Select>
          <Select label="What you found out" value={status} onChange={(e) => setStatus(e.target.value)}>
            {Object.entries(DOSE_STATUS).map(([k, v]) => <option key={k} value={k}>{v.text}</option>)}
          </Select>
        </div>
        <Input label="Note (optional)" maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} />
        <div className="flex items-center gap-3"><Button type="submit">Save</Button>{saved && <span role="status" className="text-teal-800">Saved</span>}</div>
      </form>
    </details>
  );
}
