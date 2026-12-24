"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { FormEvent, Suspense, useState } from "react";
import { auth, homeFor } from "@/lib/api";
import { useSession } from "@/lib/session";
import { Button, Card, ErrorBox, Input } from "@/components/ui";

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
    <Card title="Sign in">
      <form onSubmit={submit} className="flex flex-col gap-4">
        <ErrorBox error={error} />
        <Input label="Email or phone (+91…)" autoComplete="username" required value={identifier}
          onChange={(e) => setIdentifier(e.target.value)} />
        <Input label="Password" type="password" autoComplete="current-password" required value={password}
          onChange={(e) => setPassword(e.target.value)} />
        <p className="-mt-1 text-right"><Link className="text-teal-800 underline" href="/forgot-password">Forgot password?</Link></p>
        <Button type="submit" disabled={busy}>{busy ? "Signing in…" : "Sign in"}</Button>
        <p className="text-slate-700">New here? <Link className="text-teal-800 underline" href={`/register${params.get("next") ? `?next=${encodeURIComponent(params.get("next")!)}` : ""}`}>Create a family account</Link></p>
      </form>
    </Card>
  );
}

export default function LoginPage() {
  return <div className="mx-auto max-w-md"><Suspense><LoginForm /></Suspense></div>;
}
