"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useSession } from "@/lib/session";

export function AppHeader() {
  const { user, signOut } = useSession();
  const router = useRouter();
  const home = user?.role === "OPS_AGENT" || user?.role === "ADMIN" ? "/ops" : "/family";
  return (
    <header className="border-b border-slate-200 bg-white">
      <div className="mx-auto flex max-w-4xl items-center justify-between gap-4 px-4 py-3">
        <Link href={user ? home : "/"} className="text-xl font-semibold text-teal-800">CareCircle</Link>
        {user && (
          <div className="flex items-center gap-3 text-slate-700">
            <span className="hidden sm:inline">{user.fullName}</span>
            <button
              onClick={async () => { await signOut(); router.push("/login"); }}
              className="min-h-11 rounded-lg px-3 hover:bg-slate-100 focus-visible:outline-3 focus-visible:outline-teal-600">
              Sign out
            </button>
          </div>
        )}
      </div>
    </header>
  );
}
