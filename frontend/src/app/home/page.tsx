"use client";

import Link from "next/link";
import { SAFETY_LABEL, SAFETY_TONE, SeniorToday } from "@/lib/api";
import { useSession } from "@/lib/session";
import { AlertsForYou, useFamilyToday } from "@/components/family-today";
import { SmallGoals } from "@/components/breakfree";
import { MoodCard } from "@/components/mood";
import { RequireAuth } from "@/components/require-auth";
import { ActiveSosBanner } from "@/components/sos";
import { Arrow, Badge, ErrorBox, LinkButton, Loading, Page as Frame, PageTitle } from "@/components/ui";

function greeting() {
  const h = new Date().getHours();
  return h >= 4 && h < 12 ? "Good morning" : h >= 12 && h < 17 ? "Good afternoon" : "Good evening";
}

function ParentRow({ s }: { s: SeniorToday }) {
  return (
    <li>
      <Link href={`/family/seniors/${s.seniorId}`} className="row-link flex items-center justify-between gap-4 rounded-3xl border border-line bg-surface p-5" data-testid="parent-row">
        <span className="min-w-0">
          <span className="title block text-xl">{s.name}</span>
          <span className="mt-2 block"><Badge tone={SAFETY_TONE[s.safety.code] ?? "neutral"}>{SAFETY_LABEL[s.safety.code] ?? s.safety.code}</Badge></span>
        </span>
        <Arrow />
      </Link>
    </li>
  );
}

function Home() {
  const { user } = useSession();
  const { today, inbox, error } = useFamilyToday();
  return (
    <div className="flex flex-col gap-8">
      <PageTitle title={`${greeting()}, ${user!.fullName.split(" ")[0]}`} />
      <ActiveSosBanner />
      <AlertsForYou inbox={inbox} />
      <MoodCard />
      <SmallGoals />
      <section aria-labelledby="family-title">
        <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
          <h2 id="family-title" className="title text-2xl sm:text-3xl">Your family</h2>
          {today && today.length > 0 && <Link href="/family" className="link inline-flex min-h-11 items-center">See all details</Link>}
        </div>
        <ErrorBox error={error} />
        {!today && !error && <Loading />}
        {today?.length === 0 && (
          <div className="flex flex-col items-start gap-5 rounded-[2rem] bg-peacock-wash p-6 sm:p-8">
            <p className="max-w-2xl text-lg text-peacock-deep">Do you look after a parent? Add them, and our care team will ask for their consent before any check-in call starts.</p>
            <LinkButton href="/family/seniors/new">Add a parent</LinkButton>
          </div>
        )}
        <ul className="grid gap-3 md:grid-cols-2">{today?.map((s) => <ParentRow key={s.seniorId} s={s} />)}</ul>
      </section>
    </div>
  );
}

export default function Page() {
  return <Frame size="md"><RequireAuth roles={["FAMILY"]}><Home /></RequireAuth></Frame>;
}
