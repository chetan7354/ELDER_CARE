"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { Suspense } from "react";
import { useSession } from "@/lib/session";
import { homeFor } from "@/lib/api";
import { FamilyTopNav } from "./family-nav";

/** One home, with someone on the circle around it. */
export function Mark({ className = "size-9" }: { className?: string }) {
  return (
    <svg aria-hidden="true" viewBox="0 0 36 36" className={className} fill="none">
      <circle cx="18" cy="18" r="14.5" stroke="currentColor" strokeWidth="2.5" />
      <path d="M11.5 17.6 18 12l6.500 5.600V24.500h-13z" fill="currentColor" />
      <circle className="origin-center transition-transform duration-700 ease-settle group-hover:rotate-180" cx="28.300" cy="7.700" r="4.700" fill="#f2a11d" stroke="#edf2ef" strokeWidth="2" />
    </svg>
  );
}

const STAFF_NAV = [["/ops", "Operations"], ["/ops/responders", "Responders"], ["/ops/simulator", "Simulator"]] as const;

function StaffLinks({ path, owner }: { path: string | null; owner: boolean }) {
  return [...(owner ? [["/owner", "Owner"] as const] : []), ...STAFF_NAV].map(([href, text]) => (
    <Link key={href} href={href} aria-current={path === href ? "page" : undefined}
      className="inline-flex min-h-11 items-center rounded-full px-4 font-semibold text-body transition-colors hover:bg-sunk aria-[current=page]:bg-ink aria-[current=page]:text-white">
      {text}
    </Link>
  ));
}
function StaffLinksHere({ owner }: { owner: boolean }) { return <StaffLinks path={usePathname()} owner={owner} />; }

export function AppHeader() {
  const { user, loading, signOut } = useSession();
  const router = useRouter();
  const home = homeFor(user?.role);
  const staff = user?.role === "OPS_AGENT" || user?.role === "ADMIN";
  return (
    <header style={{ viewTransitionName: "site-header" }} className="site-header sticky top-0 z-50 border-b border-line bg-paper/90 backdrop-blur-lg transition-colors duration-500">
      <div className="mx-auto flex min-h-17 max-w-7xl flex-wrap items-center justify-between gap-x-2 sm:gap-x-4 px-4 sm:px-6">
        <Link href={user ? home : "/"} className="group inline-flex min-h-11 items-center gap-2.5 text-peacock">
          <Mark />
          <span className="wordmark title text-xl text-ink max-[379px]:sr-only sm:text-2xl transition-colors duration-500">CareCircle</span>
        </Link>
        {staff && (
          <nav aria-label="Care team" className="order-last -mx-4 flex w-screen gap-1 overflow-x-auto px-4 pb-2 md:order-none md:mx-0 md:w-auto md:p-0">
            <Suspense fallback={<StaffLinks path={null} owner={user.role === "ADMIN"} />}><StaffLinksHere owner={user.role === "ADMIN"} /></Suspense>
          </nav>
        )}
        {user?.role === "FAMILY" && <Suspense><FamilyTopNav /></Suspense>}
        {user && (
          <div className="flex items-center gap-1 text-body sm:gap-2">
            {(user.role === "FAMILY" || user.role === "RESPONDER") && <Link href="/emergency" className="btn btn-alarm max-sm:px-4">Emergency</Link>}
            <span className="hidden max-w-44 truncate pl-3 font-medium lg:inline">{user.fullName}</span>
            <button
              onClick={async () => { await signOut(); router.push("/login"); }}
              className={`min-h-11 whitespace-nowrap rounded-full px-2 sm:px-3 font-semibold transition-colors hover:bg-sunk ${user.role === "FAMILY" ? "max-lg:hidden" : ""}`}>
              Sign out
            </button>
          </div>
        )}
        {!user && !loading && (
          <div className="flex animate-[fade_200ms_ease-out] items-center gap-2">
            <Link href="/responder/register" className="hidden min-h-11 items-center rounded-full px-4 font-semibold text-body transition-colors hover:bg-sunk sm:inline-flex">Become a helper</Link>
            <Link href="/login" className="btn btn-quiet">Sign in</Link>
          </div>
        )}
      </div>
    </header>
  );
}
