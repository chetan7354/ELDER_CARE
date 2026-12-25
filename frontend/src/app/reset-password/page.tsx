"use client";

import Link from "next/link";
import { FormEvent, useState } from "react";
import { ApiError, auth } from "@/lib/api";
import { AuthFrame } from "@/components/auth-frame";
import { Button, ErrorBox, Input } from "@/components/ui";

/**
 * The token arrives after "#" in the emailed link, so browsers never send it to any server,
 * and it doesn't land in server logs or Referer headers. It is read only when the form is sent.
 */
function tokenFromLink(): string | null {
  if (typeof window === "undefined") return null;
  const m = window.location.hash.match(/token=([A-Za-z0-9_-]+)/);
  return m ? m[1] : null;
}

export default function ResetPasswordPage() {
  const [password, setPassword] = useState("");
  const [confirm, setConfirm] = useState("");
  const [error, setError] = useState<unknown>(null);
  const [done, setDone] = useState(false);
  const [busy, setBusy] = useState(false);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setError(null);
    const token = tokenFromLink();
    if (!token) {
      setError(new ApiError(400, "RESET_LINK_INVALID", "This page needs the link from the reset email. Please open the link again."));
      return;
    }
    if (password !== confirm) {
      setError(new ApiError(400, "MISMATCH", "The two passwords don't match."));
      return;
    }
    setBusy(true);
    try {
      await auth.confirmPasswordReset(token, password);
      window.history.replaceState(null, "", window.location.pathname);
      setDone(true);
    } catch (err) { setError(err); } finally { setBusy(false); }
  }

  return (
    <AuthFrame title="Choose a new password" aside="A new key, and the same door.">
        {done ? (
          <div className="flex flex-col gap-5">
            <p role="status" className="rounded-2xl bg-peacock-wash p-3 text-peacock-deep">
              Your password is changed. For safety, you&apos;ve been signed out everywhere.
            </p>
            <Link className="link self-start" href="/login">Sign in with the new password</Link>
          </div>
        ) : (
          <form onSubmit={submit} className="flex flex-col gap-5">
            <ErrorBox error={error} />
            <Input label="New password" type="password" autoComplete="new-password" required minLength={10}
              hint="At least 10 characters, not your name or email" value={password} onChange={(e) => setPassword(e.target.value)} />
            <Input label="Type it again" type="password" autoComplete="new-password" required value={confirm}
              onChange={(e) => setConfirm(e.target.value)} />
            <Button type="submit" className="btn-lg" disabled={busy}>{busy ? "Saving…" : "Save new password"}</Button>
            <Link className="link self-start" href="/forgot-password">Need a new link?</Link>
          </form>
        )}
    </AuthFrame>
  );
}
