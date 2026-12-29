"use client";

import Link from "next/link";
import { useSession } from "@/lib/session";
import { BreakFreeStart, HabitsCard, ScreenCard, TasksCard, useBreakFree, WeeksCard } from "@/components/breakfree";
import { FocusTimer } from "@/components/focus-timer";
import { RequireAuth } from "@/components/require-auth";
import { Button, ErrorBox, Loading, Page as Frame, PageTitle } from "@/components/ui";

function BreakFree() {
  const { user } = useSession();
  const { view, error, load, run } = useBreakFree();
  return (
    <div className="flex flex-col gap-6">
      <PageTitle title="BreakFree" intro="Build better habits, one small step at a time." />
      {!!error && <div className="sticky top-24 z-30"><ErrorBox error={error} /></div>}
      {!view && !error && <Loading />}
      {!view && !!error && <div><Button variant="secondary" onClick={load}>Try again</Button></div>}
      {view && !view.consented && <BreakFreeStart onAgreed={load} />}
      {view?.consented && (
        <>
          <TasksCard tasks={view.tasks} run={run} />
          <FocusTimer userId={user!.id} minutesToday={view.focusMinutesToday} onSaved={load} />
          <HabitsCard view={view} run={run} />
          <ScreenCard view={view} run={run} />
          {view.weeks.some((w) => w.tasksDone || w.focusMinutes || w.habitTicks || w.screenDays) && <WeeksCard weeks={view.weeks} />}
        </>
      )}
      <p className="text-soft">Trying to stop something that feels out of your control? A doctor or counsellor can help. <Link href="/support" className="link">Talk to someone now</Link></p>
    </div>
  );
}

export default function Page() {
  return <Frame size="md"><RequireAuth roles={["FAMILY"]}><BreakFree /></RequireAuth></Frame>;
}
