import { ReactNode } from "react";
import { Page } from "./ui";

/** Sign-in and sign-up pages: the form on the left; on wide screens, the house at evening with its lamp on. */
export function AuthFrame({ title, intro, aside, children }: { title: string; intro?: ReactNode; aside: string; children: ReactNode }) {
  return (
    <Page size="xl">
      <div className="grid items-stretch gap-12 lg:grid-cols-[minmax(0,1fr)_minmax(0,1.15fr)] lg:gap-20">
        <div className="mx-auto w-full max-w-md lg:py-10">
          <h1 className="display text-4xl sm:text-5xl">{title}</h1>
          {intro && <div className="mt-4 text-lg text-body">{intro}</div>}
          <div className="mt-8">{children}</div>
        </div>
        <aside className="relative hidden max-h-[46rem] min-h-[38rem] overflow-hidden rounded-[2.5rem] bg-night text-white lg:block">
          {/* eslint-disable-next-line @next/next/no-img-element -- already sized and compressed */}
          <img src="/scene/evening.webp" alt="" width={900} height={900} className="absolute inset-x-0 -top-[13%] w-full max-w-none [mask-image:linear-gradient(#000_72%,transparent_92%)]" />
          <p className="title absolute inset-x-10 bottom-10 max-w-md text-3xl">{aside}</p>
        </aside>
      </div>
    </Page>
  );
}
