"use client";

import Link from "next/link";
import { ButtonHTMLAttributes, InputHTMLAttributes, ReactNode, SelectHTMLAttributes, TextareaHTMLAttributes, useId } from "react";
import { ApiError, SeniorStatus } from "@/lib/api";

export function Button({ variant = "primary", className = "", ...p }:
  ButtonHTMLAttributes<HTMLButtonElement> & { variant?: "primary" | "secondary" | "danger" }) {
  const styles = {
    primary: "bg-teal-700 text-white hover:bg-teal-800 disabled:bg-teal-700/50",
    secondary: "bg-white text-slate-800 border border-slate-300 hover:bg-slate-50 disabled:opacity-50",
    danger: "bg-white text-red-700 border border-red-300 hover:bg-red-50 disabled:opacity-50",
  }[variant];
  return (
    <button
      {...p}
      className={`inline-flex min-h-11 items-center justify-center rounded-lg px-4 py-2 font-medium focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-teal-600 ${styles} ${className}`}
    />
  );
}

export function LinkButton({ href, children }: { href: string; children: ReactNode }) {
  return (
    <Link href={href}
      className="inline-flex min-h-11 items-center justify-center rounded-lg bg-teal-700 px-4 py-2 font-medium text-white hover:bg-teal-800 focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-teal-600">
      {children}
    </Link>
  );
}

type FieldProps = { label: string; hint?: string; error?: string };

export function Input({ label, hint, error, ...p }: FieldProps & InputHTMLAttributes<HTMLInputElement>) {
  const id = useId();
  return (
    <div className="flex flex-col gap-1">
      <label htmlFor={id} className="font-medium text-slate-800">{label}</label>
      <input id={id} {...p} aria-invalid={!!error} aria-describedby={hint || error ? `${id}-d` : undefined}
        className="min-h-11 rounded-lg border border-slate-300 bg-white px-3 py-2 text-slate-900 focus:border-teal-600 focus:outline-2 focus:outline-teal-600 aria-invalid:border-red-500" />
      {(hint || error) && <p id={`${id}-d`} className={`text-sm ${error ? "text-red-700" : "text-slate-600"}`}>{error ?? hint}</p>}
    </div>
  );
}

export function Select({ label, hint, error, children, ...p }: FieldProps & SelectHTMLAttributes<HTMLSelectElement>) {
  const id = useId();
  return (
    <div className="flex flex-col gap-1">
      <label htmlFor={id} className="font-medium text-slate-800">{label}</label>
      <select id={id} {...p} aria-invalid={!!error}
        className="min-h-11 rounded-lg border border-slate-300 bg-white px-3 py-2 text-slate-900 focus:border-teal-600 focus:outline-2 focus:outline-teal-600">
        {children}
      </select>
      {(hint || error) && <p className={`text-sm ${error ? "text-red-700" : "text-slate-600"}`}>{error ?? hint}</p>}
    </div>
  );
}

export function TextArea({ label, hint, error, ...p }: FieldProps & TextareaHTMLAttributes<HTMLTextAreaElement>) {
  const id = useId();
  return (
    <div className="flex flex-col gap-1">
      <label htmlFor={id} className="font-medium text-slate-800">{label}</label>
      <textarea id={id} rows={3} {...p} aria-invalid={!!error}
        className="rounded-lg border border-slate-300 bg-white px-3 py-2 text-slate-900 focus:border-teal-600 focus:outline-2 focus:outline-teal-600" />
      {(hint || error) && <p className={`text-sm ${error ? "text-red-700" : "text-slate-600"}`}>{error ?? hint}</p>}
    </div>
  );
}

export function Checkbox({ label, checked, onChange, hint }:
  { label: string; checked: boolean; onChange: (v: boolean) => void; hint?: string }) {
  const id = useId();
  return (
    <div className="flex items-start gap-3">
      <input id={id} type="checkbox" checked={checked} onChange={(e) => onChange(e.target.checked)}
        className="mt-1 h-5 w-5 accent-teal-700" />
      <label htmlFor={id} className="text-slate-800">
        {label}
        {hint && <span className="block text-sm text-slate-600">{hint}</span>}
      </label>
    </div>
  );
}

export function Card({ title, actions, children }: { title?: string; actions?: ReactNode; children: ReactNode }) {
  return (
    <section className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
      {(title || actions) && (
        <div className="mb-4 flex flex-wrap items-center justify-between gap-2">
          {title && <h2 className="text-lg font-semibold text-slate-900">{title}</h2>}
          {actions}
        </div>
      )}
      {children}
    </section>
  );
}

export function ErrorBox({ error }: { error: unknown }) {
  if (!error) return null;
  const msg = error instanceof ApiError ? error.message : "Something went wrong. Please try again.";
  return <div role="alert" className="rounded-lg border border-red-200 bg-red-50 p-3 text-red-800">{msg}</div>;
}

export function fieldError(error: unknown, field: string) {
  return error instanceof ApiError ? error.fieldErrors.find((f) => f.field === field)?.message : undefined;
}

/**
 * Account status, not a safety status. "Active" only means calls are allowed; it never means "safe".
 */
export function StatusBadge({ status }: { status: SeniorStatus }) {
  const map: Record<SeniorStatus, [string, string]> = {
    PENDING_CONSENT: ["Waiting for consent", "bg-amber-100 text-amber-900 border-amber-300"],
    ACTIVE: ["Check-ins allowed", "bg-teal-100 text-teal-900 border-teal-300"],
    PAUSED: ["Calls paused", "bg-slate-200 text-slate-800 border-slate-300"],
    INACTIVE: ["Inactive", "bg-slate-100 text-slate-700 border-slate-300"],
  };
  const [text, cls] = map[status];
  return <span className={`inline-block rounded-full border px-3 py-1 text-sm font-medium ${cls}`}>{text}</span>;
}

export function Loading() {
  return <p className="text-slate-600" role="status">Loading…</p>;
}
