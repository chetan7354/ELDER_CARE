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
        Early preview. Phone calls are simulated, and emergency help depends on volunteers and hospitals who have joined near you. For a medical emergency call <a className="font-bold underline" href="tel:112">112</a>.
      </p>
      <section className="flex max-w-2xl flex-col gap-3 rounded-xl border-2 border-red-600 bg-white p-5">
        <h2 className="text-xl font-semibold text-red-800">Alone and need help now?</h2>
        <p className="text-slate-700">One tap asks verified people and hospitals near you. The first to accept comes to you or takes you to hospital, and you can follow them live.</p>
        <Link href="/emergency" className="inline-flex min-h-14 items-center justify-center rounded-lg bg-red-700 px-4 text-lg font-bold text-white hover:bg-red-800 focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-red-700">
          Get emergency help
        </Link>
      </section>
      <div className="flex flex-wrap gap-3">
        <LinkButton href="/register">Create a family account</LinkButton>
        <Link href="/responder/register" className="inline-flex min-h-11 items-center rounded-lg border border-slate-300 bg-white px-4 font-medium text-slate-800 hover:bg-slate-50">
          Join as a helper or hospital
        </Link>
        <Link href="/login" className="inline-flex min-h-11 items-center rounded-lg border border-slate-300 bg-white px-4 font-medium text-slate-800 hover:bg-slate-50">
          Sign in
        </Link>
      </div>
    </div>
  );
}
