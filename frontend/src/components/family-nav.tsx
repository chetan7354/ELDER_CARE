"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { ReactNode } from "react";
import { useSession } from "@/lib/session";

/** A place is listed only once something in it works. Connect joins when its first feature does. */
const PLACES: { href: string; text: string; icon: ReactNode }[] = [
  { href: "/home", text: "Home", icon: <path d="M4 11.2 12 4.5l8 6.7V19.5h-5.5v-5h-5v5H4z" /> },
  { href: "/family", text: "Health", icon: <path d="M12 20s-7.5-4.6-7.5-10.2A4.3 4.3 0 0 1 12 7.2a4.3 4.3 0 0 1 7.5 2.6C19.5 15.4 12 20 12 20z" /> },
  { href: "/breakfree", text: "BreakFree", icon: <><path d="M12 20.5v-9" /><path d="M12 14c-4.6 0-7-2.4-7-7 4.6 0 7 2.4 7 7z" /><path d="M12 11.5c0-3.8 2.2-6 7-6 0 4.3-2.6 6-7 6z" /></> },
  { href: "/profile", text: "Profile", icon: <><circle cx="12" cy="8.3" r="3.8" /><path d="M4.8 20c.7-3.9 3.6-5.9 7.2-5.9s6.5 2 7.2 5.9" /></> },
];
const within = (path: string, href: string) => path === href || path.startsWith(`${href}/`);

export function FamilyTopNav() {
  const path = usePathname();
  return (
    <nav aria-label="Main" className="hidden gap-1 md:flex">
      {PLACES.map((p) => (
        <Link key={p.href} href={p.href} aria-current={within(path, p.href) ? "page" : undefined}
          className="inline-flex min-h-11 items-center rounded-full px-3 font-semibold text-body lg:px-4 transition-colors hover:bg-sunk aria-[current=page]:bg-ink aria-[current=page]:text-white">
          {p.text}
        </Link>
      ))}
    </nav>
  );
}

/** Phones only. Kept off the emergency pages, where nothing may sit on top of the button, map or safety code. */
export function FamilyTabBar() {
  const path = usePathname();
  const { user } = useSession();
  if (user?.role !== "FAMILY" || !PLACES.some((p) => within(path, p.href))) return null;
  return (
    <>
      <div aria-hidden="true" className="h-[calc(4.5rem+env(safe-area-inset-bottom))] bg-night md:hidden" />
      <nav aria-label="Main" data-testid="tab-bar" style={{ viewTransitionName: "tab-bar" }}
        className="fixed inset-x-0 bottom-0 z-40 grid grid-cols-4 border-t border-line bg-surface pb-[env(safe-area-inset-bottom)] md:hidden">
        {PLACES.map((p) => (
          <Link key={p.href} href={p.href} aria-current={within(path, p.href) ? "page" : undefined}
            className="group flex min-h-[4.5rem] flex-col items-center justify-center gap-0.5 text-sm font-semibold text-soft focus-visible:-outline-offset-4 aria-[current=page]:text-peacock-deep">
            <span className="rounded-full px-5 py-1 transition-colors group-aria-[current=page]:bg-peacock-wash">
              <svg aria-hidden="true" viewBox="0 0 24 24" className="size-6" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">{p.icon}</svg>
            </span>
            {p.text}
          </Link>
        ))}
      </nav>
    </>
  );
}
