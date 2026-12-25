import type { Metadata } from "next";
import { LinkButton, Page } from "@/components/ui";

export const metadata: Metadata = { title: "Page not found | CareCircle" };

export default function NotFound() {
  return (
    <Page size="xl">
      <div className="grid items-center gap-8 lg:grid-cols-2">
        <div>
          <h1 className="display text-5xl sm:text-6xl">Nobody lives at this address.</h1>
          <p className="mt-5 max-w-md text-lg text-body">The page may have moved, or the link may be incomplete. If you need help right now, open the emergency page.</p>
          <div className="mt-7 flex flex-wrap gap-3">
            <LinkButton href="/">Go to the home page</LinkButton>
            <LinkButton href="/emergency" variant="alarm">Get emergency help</LinkButton>
          </div>
        </div>
        {/* eslint-disable-next-line @next/next/no-img-element -- already sized and compressed */}
        <img src="/scene/morning.webp" alt="" width={900} height={900} className="mx-auto w-full max-w-lg [mask-image:linear-gradient(to_right,transparent,#000_14%,#000_86%,transparent)]" />
      </div>
    </Page>
  );
}
