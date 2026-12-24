"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect } from "react";
import { useSession } from "@/lib/session";
import { homeFor } from "@/lib/api";
import { LinkButton } from "@/components/ui";

export default function Home() {
  const { user } = useSession();
  const router = useRouter();
  useEffect(() => {
    if (user) router.replace(homeFor(user.role));
  }, [user, router]);

  return (
    <div className="flex flex-col gap-6 py-8">
      <h1 className="text-3xl font-semibold text-slate-900">Daily check-ins for parents who live alone</h1>
      <p className="max-w-2xl text-lg text-slate-700">
        Every scheduled check-in is either completed, or escalated to you and our care team until someone
        confirms your parent is okay.
      </p>
      <p className="max-w-2xl rounded-lg border border-amber-300 bg-amber-50 p-3 text-amber-900">
        Early preview. Phone calls, alerts and local visits are not live yet. For a medical emergency call <strong>112</strong>.
      </p>
      <div className="flex flex-wrap gap-3">
        <LinkButton href="/register">Create a family account</LinkButton>
        <Link href="/responder/register" className="inline-flex min-h-11 items-center rounded-lg border border-slate-300 bg-white px-4 font-medium text-slate-800 hover:bg-slate-50">
          Become a local responder
        </Link>
        <Link href="/login" className="inline-flex min-h-11 items-center rounded-lg border border-slate-300 bg-white px-4 font-medium text-slate-800 hover:bg-slate-50">
          Sign in
        </Link>
      </div>
    </div>
  );
}
