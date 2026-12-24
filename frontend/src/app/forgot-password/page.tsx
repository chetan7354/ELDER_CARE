"use client";

import Link from "next/link";
import { FormEvent, useEffect, useState } from "react";
import { auth } from "@/lib/api";
import { Button, Card, ErrorBox, Input } from "@/components/ui";

export default function ForgotPasswordPage() {
  const [email, setEmail] = useState("");
  const [sent, setSent] = useState<string | null>(null);
  const [emailAvailable, setEmailAvailable] = useState<boolean | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    let alive = true;
    auth.passwordResetAvailability()
      .then((r) => { if (alive) setEmailAvailable(r.emailAvailable); })
      .catch(() => undefined);
    return () => { alive = false; };
  }, []);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true); setError(null);
    try {
      const r = await auth.requestPasswordReset(email.trim());
      setSent(r.message);
    } catch (err) { setError(err); } finally { setBusy(false); }
  }

  return (
    <div className="mx-auto max-w-md">
      <Card title="Forgot your password?">
        {emailAvailable === false && (
          <p role="note" data-testid="email-not-set-up" className="mb-4 rounded-lg bg-amber-50 p-3 text-amber-900">
            Email sending is not set up on this site yet, so a reset link can&apos;t be sent. Ask the person who runs
            this site to set up email, or to help you sign in.
          </p>
        )}
        {sent ? (
          <div className="flex flex-col gap-4">
            <p role="status" className="rounded-lg bg-teal-50 p-3 text-teal-900">{sent}</p>
            <p className="text-slate-700">Check your inbox and spam folder. You can ask again if nothing arrives in a few minutes.</p>
            <Link className="text-teal-800 underline" href="/login">Back to sign in</Link>
          </div>
        ) : (
          <form onSubmit={submit} className="flex flex-col gap-4">
            <p className="text-slate-700">Type the email you signed up with. We&apos;ll send a link to choose a new password.</p>
            <ErrorBox error={error} />
            <Input label="Email" type="email" autoComplete="email" required value={email}
              onChange={(e) => setEmail(e.target.value)} />
            <Button type="submit" disabled={busy}>{busy ? "Sending…" : "Send reset link"}</Button>
            <Link className="text-teal-800 underline" href="/login">Back to sign in</Link>
          </form>
        )}
      </Card>
    </div>
  );
}
