"use client";

import Link from "next/link";
import { FormEvent, useEffect, useState } from "react";
import { auth } from "@/lib/api";
import { AuthFrame } from "@/components/auth-frame";
import { Button, ErrorBox, Input } from "@/components/ui";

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
    <AuthFrame title="Forgot your password?" aside="A new key, and the same door.">
        {emailAvailable === false && (
          <p role="note" data-testid="email-not-set-up" className="mb-4 rounded-2xl bg-lamp-wash p-3 text-lamp-ink">
            Email sending is not set up on this site yet, so a reset link can&apos;t be sent. Ask the person who runs
            this site to set up email, or to help you sign in.
          </p>
        )}
        {sent ? (
          <div className="flex flex-col gap-5">
            <p role="status" className="rounded-2xl bg-peacock-wash p-3 text-peacock-deep">{sent}</p>
            <p className="text-body">Check your inbox and spam folder. You can ask again if nothing arrives in a few minutes.</p>
            <Link className="link self-start" href="/login">Back to sign in</Link>
          </div>
        ) : (
          <form onSubmit={submit} className="flex flex-col gap-5">
            <p className="text-body">Type the email you signed up with. We&apos;ll send a link to choose a new password.</p>
            <ErrorBox error={error} />
            <Input label="Email" type="email" autoComplete="email" required value={email}
              onChange={(e) => setEmail(e.target.value)} />
            <Button type="submit" className="btn-lg" disabled={busy}>{busy ? "Sending…" : "Send reset link"}</Button>
            <Link className="link self-start" href="/login">Back to sign in</Link>
          </form>
        )}
    </AuthFrame>
  );
}
