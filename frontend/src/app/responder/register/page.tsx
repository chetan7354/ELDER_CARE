"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { FormEvent, useState } from "react";
import { auth } from "@/lib/api";
import { useSession } from "@/lib/session";
import { Button, Card, ErrorBox, Input, fieldError } from "@/components/ui";

export default function ResponderRegisterPage() {
  const router = useRouter();
  const { reload } = useSession();
  const [f, setF] = useState({ fullName: "", email: "", phone: "+91", password: "", city: "" });
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF({ ...f, [k]: e.target.value });

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true); setError(null);
    try {
      await auth.registerResponder({ ...f, fullName: f.fullName.trim(), email: f.email.trim(), phone: f.phone.replace(/\s/g, "") });
      await reload();
      router.replace("/responder");
    } catch (err) { setError(err); } finally { setBusy(false); }
  }

  return (
    <div className="mx-auto max-w-md">
      <Card title="Become a local responder">
        <form onSubmit={submit} className="flex flex-col gap-4">
          <p className="text-slate-700">
            Responders visit elderly people near them when their family can&apos;t reach them, to check they are okay.
            This is a welfare visit, not medical care. Our team verifies your identity before you receive any request.
          </p>
          <ErrorBox error={error} />
          <Input label="Full name (as on your ID)" required value={f.fullName} onChange={set("fullName")} error={fieldError(error, "fullName")} />
          <Input label="Mobile number" required inputMode="tel" value={f.phone} onChange={set("phone")} error={fieldError(error, "phone")}
            hint="With country code, e.g. +919876543210. Our care team calls you on this during a visit." />
          <Input label="City" required value={f.city} onChange={set("city")} error={fieldError(error, "city")} />
          <Input label="Email" type="email" required value={f.email} onChange={set("email")} error={fieldError(error, "email")} />
          <Input label="Password" type="password" autoComplete="new-password" required minLength={10} value={f.password} onChange={set("password")}
            hint="At least 10 characters." />
          <Button type="submit" disabled={busy}>{busy ? "Creating…" : "Sign up"}</Button>
          <p className="text-slate-700">Already registered? <Link className="text-teal-800 underline" href="/login">Sign in</Link></p>
        </form>
      </Card>
    </div>
  );
}
