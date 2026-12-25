"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { FormEvent, Suspense, useState } from "react";
import { auth, homeFor } from "@/lib/api";
import { useSession } from "@/lib/session";
import { AuthFrame } from "@/components/auth-frame";
import { Button, ErrorBox, Input } from "@/components/ui";

function safeNext(next: string | null) {
  return next && next.startsWith("/") && !next.startsWith("//") ? next : null;
}

function LoginForm() {
  const router = useRouter();
  const params = useSearchParams();
  const { reload } = useSession();
  const [identifier, setIdentifier] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      const { user } = await auth.login(identifier.trim(), password);
      await reload();
      const fallback = homeFor(user.role);
      router.replace(safeNext(params.get("next")) ?? fallback);
    } catch (err) {
      setError(err);
    } finally {
      setBusy(false);
    }
  }

  return (
      <form onSubmit={submit} className="flex flex-col gap-5">
        <ErrorBox error={error} />
        <Input label="Email or phone (+91…)" autoComplete="username" required value={identifier}
          onChange={(e) => setIdentifier(e.target.value)} />
        <Input label="Password" type="password" autoComplete="current-password" required value={password}
          onChange={(e) => setPassword(e.target.value)} />
        <p className="-mt-2 text-right"><Link className="link" href="/forgot-password">Forgot password?</Link></p>
        <Button type="submit" className="btn-lg" disabled={busy}>{busy ? "Signing in…" : "Sign in"}</Button>
        <p className="text-body">New here? <Link className="link" href={`/register${params.get("next") ? `?next=${encodeURIComponent(params.get("next")!)}` : ""}`}>Create a family account</Link></p>
      </form>
  );
}

export default function LoginPage() {
  return <AuthFrame title="Sign in" aside="The lamp stays on until someone has heard from them."><Suspense><LoginForm /></Suspense></AuthFrame>;
}
