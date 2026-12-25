"use client";

import { useRouter } from "next/navigation";
import { useEffect } from "react";
import { Role } from "@/lib/api";
import { useSession } from "@/lib/session";
import { Loading } from "./ui";

export function RequireAuth({ roles, children }: { roles: Role[]; children: React.ReactNode }) {
  const { user, loading } = useSession();
  const router = useRouter();
  useEffect(() => {
    if (!loading && !user) {
      router.replace(`/login?next=${encodeURIComponent(window.location.pathname + window.location.search)}`);
    }
  }, [loading, user, router]);
  if (loading || !user) return <Loading />;
  if (!roles.includes(user.role)) {
    return <p className="text-lg text-body">This area isn&apos;t available for your account.</p>;
  }
  return <>{children}</>;
}
