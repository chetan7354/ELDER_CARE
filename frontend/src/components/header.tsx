"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useSession } from "@/lib/session";
import { homeFor } from "@/lib/api";

export function AppHeader() {
  const { user, signOut } = useSession();
  const router = useRouter();
  const home = homeFor(user?.role);
  return (
    <header className="border-b border-slate-200 bg-white">
      <div className="mx-auto flex max-w-4xl items-center justify-between gap-4 px-4 py-3">
        <Link href={user ? home : "/"} className="text-xl font-semibold text-teal-800">CareCircle</Link>
        {user && (
          <div className="flex items-center gap-3 text-slate-700">
            {(user.role === "FAMILY" || user.role === "RESPONDER") && (
              <Link href="/emergency" className="inline-flex min-h-11 items-center rounded-lg bg-red-700 px-4 font-semibold text-white hover:bg-red-800 focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-red-700">
                Emergency
              </Link>
            )}
            <span className="hidden sm:inline">{user.fullName}</span>
            <button
              onClick={async () => { await signOut(); router.push("/login"); }}
              className="min-h-11 whitespace-nowrap rounded-lg px-3 hover:bg-slate-100 focus-visible:outline-3 focus-visible:outline-teal-600">
              Sign out
            </button>
          </div>
        )}
      </div>
    </header>
  );
}
