"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { FormEvent, useState } from "react";
import { auth } from "@/lib/api";
import { useSession } from "@/lib/session";
import { AuthFrame } from "@/components/auth-frame";
import { Button, Checkbox, ErrorBox, Input, Select, fieldError } from "@/components/ui";

export default function ResponderRegisterPage() {
  const router = useRouter();
  const { reload } = useSession();
  const [f, setF] = useState({ fullName: "", email: "", phone: "+91", password: "", city: "", kind: "PERSON", organisationName: "" });
  const [hasVehicle, setHasVehicle] = useState(false);
  const hospital = f.kind === "HOSPITAL";
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF({ ...f, [k]: e.target.value });

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true); setError(null);
    try {
      await auth.registerResponder({ ...f, fullName: f.fullName.trim(), email: f.email.trim(), phone: f.phone.replace(/\s/g, ""),
        organisationName: hospital ? f.organisationName.trim() : null, hasVehicle: hospital || hasVehicle });
      await reload();
      router.replace("/responder");
    } catch (err) { setError(err); } finally { setBusy(false); }
  }

  return (
    <AuthFrame title="Join as a helper or hospital" aside="Someone near you may only need a knock on the door." intro={
          <p>
            Helpers go to people near them who press the emergency button, or who can&apos;t be reached by their family.
            You are not expected to give medical care. Our team verifies you before you receive any request.
            When you accept, the person sees your name, phone number and live position until you reach them.
          </p>}>
        <form onSubmit={submit} className="flex flex-col gap-5">
          <ErrorBox error={error} />
          <Select label="I am joining as" value={f.kind} onChange={set("kind")}>
            <option value="PERSON">A person who can help</option>
            <option value="HOSPITAL">A hospital or ambulance service</option>
          </Select>
          {hospital && <Input label="Hospital or ambulance service name" required maxLength={200} value={f.organisationName} onChange={set("organisationName")} error={fieldError(error, "organisationName")} />}
          <Input label={hospital ? "Contact person's full name" : "Full name (as on your ID)"} required value={f.fullName} onChange={set("fullName")} error={fieldError(error, "fullName")} />
          <Input label={hospital ? "Emergency desk number" : "Mobile number"} required inputMode="tel" value={f.phone} onChange={set("phone")} error={fieldError(error, "phone")}
            hint="With country code, e.g. +919876543210. The person you are helping and our care team call you on this." />
          <Input label="City" required value={f.city} onChange={set("city")} error={fieldError(error, "city")} />
          <Input label="Email" type="email" required value={f.email} onChange={set("email")} error={fieldError(error, "email")} />
          <Input label="Password" type="password" autoComplete="new-password" required minLength={10} value={f.password} onChange={set("password")}
            hint="At least 10 characters." />
          {!hospital && <Checkbox label="I can take someone to hospital in my vehicle" checked={hasVehicle} onChange={setHasVehicle} />}
          <Button type="submit" className="btn-lg" disabled={busy}>{busy ? "Creating…" : "Sign up"}</Button>
          <p className="text-body">Already registered? <Link className="link" href="/login">Sign in</Link></p>
        </form>
    </AuthFrame>
  );
}
