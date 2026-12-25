"use client";

import Link from "next/link";
import { ButtonHTMLAttributes, InputHTMLAttributes, ReactNode, SelectHTMLAttributes, TextareaHTMLAttributes, useEffect, useId, useRef, useState, ViewTransition } from "react";
import { ApiError, SeniorStatus } from "@/lib/api";
import { SiteFooter } from "./footer";

export type Tone = "ok" | "warn" | "bad" | "neutral";
export const TONE_CLS: Record<Tone, string> = {
  ok: "bg-peacock-wash text-peacock-deep", warn: "bg-lamp-wash text-lamp-ink",
  bad: "bg-alarm-wash text-alarm-ink", neutral: "bg-sunk text-ink",
};

const WIDTH = { sm: "max-w-xl", md: "max-w-3xl", lg: "max-w-6xl", xl: "max-w-7xl" };

/** The frame every signed-in page sits in. "still" pages (emergency) appear at once, with no motion and no footer. */
export function Page({ size = "lg", still = false, children }: { size?: keyof typeof WIDTH; still?: boolean; children: ReactNode }) {
  const inner = <div className={`mx-auto w-full px-4 sm:px-6 ${WIDTH[size]} ${still ? "pb-10 pt-5" : "min-h-[70svh] pb-20 pt-8 sm:pt-12"}`}>{children}</div>;
  if (still) return inner;
  return <><ViewTransition enter="page" exit="page" default="none">{inner}</ViewTransition><SiteFooter /></>;
}

export function PageTitle({ title, intro, actions }: { title: string; intro?: ReactNode; actions?: ReactNode }) {
  return (
    <div className="flex flex-wrap items-end justify-between gap-x-8 gap-y-5">
      <div className="max-w-2xl">
        <h1 className="display text-4xl sm:text-5xl">{title}</h1>
        {intro && <p className="mt-3 text-lg text-body">{intro}</p>}
      </div>
      {actions && <div className="flex flex-wrap gap-3">{actions}</div>}
    </div>
  );
}

export function BackLink({ href, children }: { href: string; children: ReactNode }) {
  return <Link href={href} className="link inline-flex min-h-11 items-center self-start">{children}</Link>;
}

export function Arrow() {
  return (
    <svg aria-hidden="true" className="go size-5 flex-none text-peacock" viewBox="0 0 20 20" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round">
      <path d="M4 10h12m-5-5 5 5-5 5" />
    </svg>
  );
}

const VARIANT = { primary: "", secondary: "btn-quiet", danger: "btn-danger", alarm: "btn-alarm" };

export function Button({ variant = "primary", className = "", ...p }:
  ButtonHTMLAttributes<HTMLButtonElement> & { variant?: "primary" | "secondary" | "danger" }) {
  return <button {...p} className={`btn ${VARIANT[variant]} ${className}`} />;
}

export function LinkButton({ href, variant = "primary", children }: { href: string; variant?: "primary" | "secondary" | "alarm"; children: ReactNode }) {
  return <Link href={href} className={`btn ${VARIANT[variant]}`}>{children}</Link>;
}

type FieldProps = { label: string; hint?: string; error?: string };

function FieldNote({ id, hint, error }: { id?: string; hint?: string; error?: string }) {
  if (!hint && !error) return null;
  return <p id={id} className={`text-sm ${error ? "font-medium text-alarm-ink" : "text-soft"}`}>{error ?? hint}</p>;
}

export function Input({ label, hint, error, ...p }: FieldProps & InputHTMLAttributes<HTMLInputElement>) {
  const id = useId();
  return (
    <div className="flex min-w-0 flex-col gap-1.5">
      <label htmlFor={id} className="font-semibold text-ink">{label}</label>
      <input id={id} {...p} aria-invalid={!!error} aria-describedby={hint || error ? `${id}-d` : undefined} className="field" />
      <FieldNote id={`${id}-d`} hint={hint} error={error} />
    </div>
  );
}

export function Select({ label, hint, error, children, ...p }: FieldProps & SelectHTMLAttributes<HTMLSelectElement>) {
  const id = useId();
  return (
    <div className="flex min-w-0 flex-col gap-1.5">
      <label htmlFor={id} className="font-semibold text-ink">{label}</label>
      <select id={id} {...p} aria-invalid={!!error} className="field">{children}</select>
      <FieldNote hint={hint} error={error} />
    </div>
  );
}

export function TextArea({ label, hint, error, ...p }: FieldProps & TextareaHTMLAttributes<HTMLTextAreaElement>) {
  const id = useId();
  return (
    <div className="flex min-w-0 flex-col gap-1.5">
      <label htmlFor={id} className="font-semibold text-ink">{label}</label>
      <textarea id={id} rows={3} {...p} aria-invalid={!!error} className="field" />
      <FieldNote hint={hint} error={error} />
    </div>
  );
}

export function Checkbox({ label, checked, onChange, hint }:
  { label: string; checked: boolean; onChange: (v: boolean) => void; hint?: string }) {
  const id = useId();
  return (
    <div className="flex items-start gap-3">
      <input id={id} type="checkbox" checked={checked} onChange={(e) => onChange(e.target.checked)} className="tick mt-0.5" />
      <label htmlFor={id} className="cursor-pointer pt-0.5 text-ink">
        {label}
        {hint && <span className="block text-sm text-soft">{hint}</span>}
      </label>
    </div>
  );
}

/** A checkbox drawn as a chip, for short sets such as days of the week. */
export function ChipCheckbox({ label, checked, onChange }: { label: string; checked: boolean; onChange: (v: boolean) => void }) {
  return (
    <label className={`relative inline-flex min-h-11 min-w-12 cursor-pointer items-center justify-center rounded-full border-[1.5px] px-3 font-semibold transition-colors has-[:disabled]:cursor-default has-[:focus-visible]:outline-3 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-peacock ${checked ? "border-peacock bg-peacock text-white" : "border-line-strong bg-white text-soft"}`}>
      <input type="checkbox" checked={checked} onChange={(e) => onChange(e.target.checked)} className="absolute inset-0 cursor-[inherit] opacity-0" />
      {label}
    </label>
  );
}

export function Card({ title, id, actions, children }: { title?: string; id?: string; actions?: ReactNode; children: ReactNode }) {
  return (
    <section id={id} className="min-w-0 rounded-[1.75rem] border border-line bg-surface p-5 sm:p-7">
      {(title || actions) && (
        <div className="mb-5 flex flex-wrap items-center justify-between gap-3">
          {title && <h2 className="title text-2xl">{title}</h2>}
          {actions}
        </div>
      )}
      {children}
    </section>
  );
}

/** A coloured message: something worked, needs a look, or is wrong. */
export function Note({ tone, children, ...p }: { tone: Tone; children: ReactNode; role?: string; "data-testid"?: string }) {
  return <div {...p} className={`rounded-2xl px-4 py-3 ${TONE_CLS[tone]}`}>{children}</div>;
}

export function Badge({ tone, children }: { tone: Tone; children: ReactNode }) {
  return <span className={`inline-block rounded-full px-3 py-1 text-sm font-semibold ${TONE_CLS[tone]}`}>{children}</span>;
}

export function ErrorBox({ error }: { error: unknown }) {
  if (!error) return null;
  const msg = error instanceof ApiError ? error.message : "Something went wrong. Please try again.";
  return <div role="alert" className="rounded-2xl border-[1.5px] border-alarm/40 bg-alarm-wash px-4 py-3 font-medium text-alarm-ink">{msg}</div>;
}

export function fieldError(error: unknown, field: string) {
  return error instanceof ApiError ? error.fieldErrors.find((f) => f.field === field)?.message : undefined;
}

/**
 * Account status, not a safety status. "Active" only means calls are allowed; it never means "safe".
 */
export function StatusBadge({ status }: { status: SeniorStatus }) {
  const map: Record<SeniorStatus, [string, Tone]> = {
    PENDING_CONSENT: ["Waiting for consent", "warn"],
    ACTIVE: ["Check-ins allowed", "ok"],
    PAUSED: ["Calls paused", "neutral"],
    INACTIVE: ["Inactive", "neutral"],
  };
  const [text, tone] = map[status];
  return <Badge tone={tone}>{text}</Badge>;
}

export function Loading() {
  return (
    <p className="flex items-center gap-3 py-4 text-soft" role="status">
      <span aria-hidden="true" className="size-6 animate-[turn_1.1s_linear_infinite] rounded-full border-[3px] border-line border-t-peacock" />
      Loading…
    </p>
  );
}

/**
 * For a long page: its cards in one column and, on wide screens, a list of them that follows along.
 * The list is read from the cards on the page, so a section someone may not see is never named.
 */
export function SectionIndex({ children }: { children: ReactNode }) {
  const body = useRef<HTMLDivElement>(null);
  const [names, setNames] = useState<string[]>([]);
  const [here, setHere] = useState(0);
  useEffect(() => {
    const el = body.current!;
    const cards = () => [...el.children] as HTMLElement[];
    const read = () => setNames(cards().map((c, i) => { c.id ||= `part-${i + 1}`; return c.querySelector("h2")?.textContent ?? ""; }));
    const follow = () => {
      const past = cards().filter((c) => c.getBoundingClientRect().top < 200).length;
      const end = window.innerHeight + window.scrollY >= document.documentElement.scrollHeight - 4;
      setHere(end ? cards().length - 1 : Math.max(0, past - 1));
    };
    read(); follow();
    const mo = new MutationObserver(read);
    mo.observe(el, { childList: true });
    window.addEventListener("scroll", follow, { passive: true });
    return () => { mo.disconnect(); window.removeEventListener("scroll", follow); };
  }, []);
  return (
    <div className="grid items-start gap-x-12 lg:grid-cols-[13rem_minmax(0,1fr)]">
      <nav aria-label="On this page" className="sticky top-24 hidden border-l-2 border-line lg:block">
        {names.map((n, i) => n && (
          <a key={n} href={`#part-${i + 1}`} aria-current={here === i ? "location" : undefined}
            onClick={(e) => { e.preventDefault(); body.current!.children[i].scrollIntoView({ block: "start" }); }}
            className="-ml-0.5 flex min-h-10 items-center border-l-2 border-transparent px-4 leading-tight text-soft transition-colors hover:text-ink aria-[current=location]:border-peacock aria-[current=location]:font-semibold aria-[current=location]:text-ink">
            {n}
          </a>
        ))}
      </nav>
      <div ref={body} className="flex min-w-0 flex-col gap-6 [&>*]:scroll-mt-24">{children}</div>
    </div>
  );
}
