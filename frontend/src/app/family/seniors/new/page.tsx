"use client";

import { useRouter } from "next/navigation";
import { FormEvent, useState } from "react";
import { api, RELATIONSHIPS, SeniorDetail, label } from "@/lib/api";
import { RequireAuth } from "@/components/require-auth";
import { BackLink, Button, Card, ErrorBox, Input, Page as Frame, PageTitle, Select, TextArea, fieldError } from "@/components/ui";

function NewSenior() {
  const router = useRouter();
  const [f, setF] = useState({
    fullName: "", preferredName: "", honorific: "ji", phone: "+91", altPhone: "", preferredLanguage: "hinglish",
    dateOfBirth: "", gender: "", line1: "", line2: "", locality: "", city: "", state: "", postalCode: "",
    accessNotes: "", yourRelationship: "SON",
  });
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF({ ...f, [k]: e.target.value });

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      const s = await api.post<SeniorDetail>("/seniors", {
        fullName: f.fullName, preferredName: f.preferredName, honorific: f.honorific || null,
        phone: f.phone.replace(/\s/g, ""), altPhone: f.altPhone ? f.altPhone.replace(/\s/g, "") : null,
        preferredLanguage: f.preferredLanguage, dateOfBirth: f.dateOfBirth || null, gender: f.gender || null,
        address: { line1: f.line1, line2: f.line2 || null, locality: f.locality || null, city: f.city, state: f.state, postalCode: f.postalCode },
        accessNotes: f.accessNotes || null, yourRelationship: f.yourRelationship,
      });
      router.replace(`/family/seniors/${s.id}`);
    } catch (err) {
      setError(err);
      window.scrollTo({ top: 0 });
    } finally {
      setBusy(false);
    }
  }

  return (
    <form onSubmit={submit} className="flex flex-col gap-6">
      <div><BackLink href="/family">← Your family</BackLink><PageTitle title="Add a parent" /></div>
      <ErrorBox error={error} />
      <Card title="About them">
        <div className="grid gap-5 sm:grid-cols-2">
          <Input label="Full name" required value={f.fullName} onChange={set("fullName")} error={fieldError(error, "fullName")} />
          <Input label="What should we call them?" hint="e.g. Sharma, Amma, Babuji" required value={f.preferredName}
            onChange={set("preferredName")} error={fieldError(error, "preferredName")} />
          <Input label="Respectful suffix" hint="e.g. ji (optional)" value={f.honorific} onChange={set("honorific")} />
          <Select label="Language for calls" value={f.preferredLanguage} onChange={set("preferredLanguage")}>
            <option value="hinglish">Hinglish</option>
            <option value="hi">Hindi</option>
            <option value="en">English</option>
          </Select>
          <Input label="Their mobile number" hint="International format, e.g. +919876543210" required value={f.phone}
            onChange={set("phone")} error={fieldError(error, "phone")} inputMode="tel" />
          <Input label="Second number (optional)" value={f.altPhone} onChange={set("altPhone")}
            error={fieldError(error, "altPhone")} inputMode="tel" />
          <Input label="Date of birth (optional)" type="date" value={f.dateOfBirth} onChange={set("dateOfBirth")} />
          <Select label="Gender (optional)" value={f.gender} onChange={set("gender")}>
            <option value="">Prefer not to say</option>
            <option value="FEMALE">Female</option>
            <option value="MALE">Male</option>
            <option value="OTHER">Other</option>
          </Select>
          <Select label="You are their" value={f.yourRelationship} onChange={set("yourRelationship")}>
            {RELATIONSHIPS.map((r) => <option key={r} value={r}>{label(r)}</option>)}
          </Select>
        </div>
      </Card>
      <Card title="Home address">
        <div className="grid gap-5 sm:grid-cols-2">
          <Input label="House / street" required value={f.line1} onChange={set("line1")} error={fieldError(error, "address.line1")} />
          <Input label="Landmark (optional)" value={f.line2} onChange={set("line2")} />
          <Input label="Area / locality" value={f.locality} onChange={set("locality")} />
          <Input label="City" required value={f.city} onChange={set("city")} error={fieldError(error, "address.city")} />
          <Input label="State" required value={f.state} onChange={set("state")} error={fieldError(error, "address.state")} />
          <Input label="PIN code" required inputMode="numeric" value={f.postalCode} onChange={set("postalCode")}
            error={fieldError(error, "address.postalCode")} />
        </div>
        <div className="mt-4">
          <TextArea label="Access notes (optional)" hint="Who has a spare key, gate instructions. Only you, family managers and our care team see this."
            value={f.accessNotes} onChange={set("accessNotes")} />
        </div>
      </Card>
      <div className="rounded-[1.75rem] bg-peacock-wash p-5 sm:p-7">
        <p className="text-lg text-peacock-deep">
          After you save, no calls are made yet. Our care team will call {f.preferredName || "your parent"} to explain
          the service in their language and ask for their consent.
        </p>
        <div className="mt-5"><Button type="submit" className="btn-lg" disabled={busy}>{busy ? "Saving…" : "Save"}</Button></div>
      </div>
    </form>
  );
}

export default function Page() {
  return <Frame size="md"><RequireAuth roles={["FAMILY"]}><NewSenior /></RequireAuth></Frame>;
}
