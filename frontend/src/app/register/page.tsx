"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { FormEvent, Suspense, useState } from "react";
import { auth, homeFor } from "@/lib/api";
import { useSession } from "@/lib/session";
import { AuthFrame } from "@/components/auth-frame";
import { Button, ErrorBox, Input, fieldError } from "@/components/ui";

function RegisterForm() {
  const router = useRouter();
  const params = useSearchParams();
  const { reload } = useSession();
  const [fullName, setFullName] = useState("");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      const { user } = await auth.register(fullName.trim(), email.trim(), password);
      await reload();
      const next = params.get("next");
      router.replace(next && next.startsWith("/") && !next.startsWith("//") ? next : homeFor(user.role));
    } catch (err) {
      setError(err);
    } finally {
      setBusy(false);
    }
  }

  return (
      <form onSubmit={submit} className="flex flex-col gap-5">
        <ErrorBox error={error} />
        <Input label="Your full name" autoComplete="name" required value={fullName}
          onChange={(e) => setFullName(e.target.value)} error={fieldError(error, "fullName")} />
        <Input label="Email" type="email" autoComplete="email" required value={email}
          onChange={(e) => setEmail(e.target.value)} error={fieldError(error, "email")} />
        <Input label="Password" type="password" autoComplete="new-password" required minLength={10} value={password}
          onChange={(e) => setPassword(e.target.value)} hint="At least 10 characters. Avoid your name or common passwords." />
        <Button type="submit" className="btn-lg" disabled={busy}>{busy ? "Creating…" : "Create account"}</Button>
        <p className="text-body">Already registered? <Link className="link" href="/login">Sign in</Link></p>
      </form>
  );
}

export default function RegisterPage() {
  return <AuthFrame title="Create a family account" aside="No call is made until your parent has said yes."><Suspense><RegisterForm /></Suspense></AuthFrame>;
}
