"use client";

import Link from "next/link";
import { ReactNode, useEffect, useRef } from "react";
import { HomeCanvas } from "./home-canvas";
import type { HomeState } from "./home-scene";

/** What the scene shows at each step of the story, top to bottom. Scrolling moves smoothly between them. */
const STEPS: HomeState[] = [
  { time: 0, reach: 0, arrive: 0, ring: 0, wide: 0 },
  { time: 0.06, reach: 0, arrive: 0, ring: 1, wide: 0.12 },
  { time: 0.5, reach: 0, arrive: 0, ring: 0, wide: 0.2 },
  { time: 1, reach: 0, arrive: 0, ring: 1, wide: 0.3 },
  { time: 1, reach: 1, arrive: 0, ring: 0, wide: 0.5 },
  { time: 1, reach: 2, arrive: 0, ring: 0, wide: 0.8 },
  { time: 1, reach: 3, arrive: 1, ring: 0, wide: 0.7 },
];
const SKY: [number, [number, number, number]][] = [[0, [226, 238, 233]], [0.5, [237, 242, 239]], [0.75, [243, 214, 184]], [0.92, [38, 66, 72]], [1, [10, 43, 46]]];

function sky(t: number) {
  let i = 0;
  while (i < SKY.length - 2 && t > SKY[i + 1][0]) i++;
  const [a, x] = SKY[i], [b, y] = SKY[i + 1], u = Math.min(1, Math.max(0, (t - a) / (b - a)));
  return `rgb(${x.map((v, k) => Math.round(v + (y[k] - v) * u)).join(" ")})`;
}

function Step({ mark, title, children }: { mark: string; title: string; children: ReactNode }) {
  return (
    <li className="flex min-h-svh items-end pb-14 lg:items-center lg:pb-0">
      <div className="pointer-events-auto max-w-md">
        <p className="text-xl font-semibold text-peacock transition-colors duration-500 group-data-[night]:text-lamp">{mark}</p>
        <h2 className="display mt-2 text-4xl sm:text-5xl lg:text-6xl">{title}</h2>
        <p className="mt-4 text-lg opacity-90 lg:text-xl">{children}</p>
      </div>
    </li>
  );
}

export function HomeStory({ children }: { children: ReactNode }) {
  const root = useRef<HTMLElement>(null), list = useRef<HTMLOListElement>(null);
  const state = useRef<HomeState>({ ...STEPS[0] });

  useEffect(() => {
    const el = root.current!, panels = [...list.current!.children] as HTMLElement[];
    let raf = 0;
    const read = () => {
      raf = 0;
      const mid = window.innerHeight / 2, at = panels.map((p) => { const r = p.getBoundingClientRect(); return r.top + r.height / 2; });
      let i = 0;
      while (i < at.length - 2 && at[i + 1] < mid) i++;
      const u = Math.min(1, Math.max(0, (mid - at[i]) / (at[i + 1] - at[i])));
      // Hold each scene while its words are being read, and move in between.
      const e = Math.min(1, Math.max(0, (u - 0.18) / 0.64)), a = STEPS[i], b = STEPS[i + 1];
      (Object.keys(a) as (keyof HomeState)[]).forEach((k) => { state.current[k] = a[k] + (b[k] - a[k]) * e; });
      el.style.backgroundColor = sky(state.current.time);
      const night = state.current.time > 0.87;
      el.toggleAttribute("data-night", night);
      // The header follows the sky while the night part of the story is behind it.
      document.documentElement.toggleAttribute("data-night", night && el.getBoundingClientRect().bottom > 100);
      panels.forEach((p, k) => { p.style.opacity = String(Math.max(0, 1 - Math.max(0, (k ? Math.abs(at[k] - mid) : mid - at[k]) / (p.offsetHeight / 2) - 0.45) * 1.9)); });
    };
    const queue = () => { if (!raf) raf = requestAnimationFrame(read); };
    read();
    window.addEventListener("scroll", queue, { passive: true }); window.addEventListener("resize", queue);
    return () => { document.documentElement.removeAttribute("data-night"); cancelAnimationFrame(raf); window.removeEventListener("scroll", queue); window.removeEventListener("resize", queue); };
  }, []);

  return (
    <section ref={root} className="group relative -mt-17 bg-[#e2eee9] transition-colors duration-500 data-[night]:text-white">
      <div className="sticky top-0 h-svh overflow-hidden">
        <HomeCanvas state={state} frameClass="left-1/2 top-16 size-[min(100vw,33svh)] sm:size-[min(100vw,42svh)] -translate-x-1/2 lg:left-auto lg:right-[2vw] lg:top-1/2 lg:size-[min(58vw,96svh)] lg:translate-x-0 lg:-translate-y-[46%]" />
      </div>
      <ol ref={list} className="pointer-events-none relative mx-auto -mt-[100svh] max-w-7xl px-4 sm:px-6">
        <li className="flex min-h-svh items-end pb-10 pt-[calc(33svh+3.5rem)] sm:pt-[calc(42svh+3.5rem)] lg:items-center lg:pb-0 lg:pt-17">
          <div className="pointer-events-auto flex max-w-xl flex-col">{children}</div>
        </li>
        <Step mark="9 in the morning" title="The phone rings.">
          A gentle voice asks how they slept, and whether this morning&apos;s medicine was taken, by its name. In Hindi, Hinglish or English.
        </Step>
        <Step mark="2 in the afternoon" title="You see what was said.">
          Never a guess. If we haven&apos;t spoken with them, we say so. &quot;Confirmed okay&quot; appears only when a person confirmed it.
        </Step>
        <Step mark="8 in the evening" title="Tonight, nobody picks up.">
          We try again. If there is still no answer, the call doesn&apos;t just end. The circle starts to widen.
        </Step>
        <Step mark="The first circle" title="You are told.">
          Call them yourself, ask us to ring once more, or ask for someone to go and check.
        </Step>
        <Step mark="The second circle" title="Our care team steps in.">
          If nobody in the family responds in time, they take over. They can close it only by writing down what was confirmed, and how.
        </Step>
        <Step mark="The third circle" title="Someone knocks on the door.">
          With your parent&apos;s consent, the nearest verified helper on duty is asked to visit. If they can&apos;t go, we ask the next nearest.
        </Step>
      </ol>
    </section>
  );
}

export function StoryActions() {
  return (
    <div className="mt-5 grid grid-cols-2 gap-3 sm:mt-7 sm:flex sm:flex-wrap">
      <Link href="/register" className="btn btn-lg max-sm:px-3 max-sm:text-base">Create a family account</Link>
      <Link href="/emergency" className="btn btn-lg btn-alarm max-sm:px-3 max-sm:text-base">Get emergency help</Link>
    </div>
  );
}
