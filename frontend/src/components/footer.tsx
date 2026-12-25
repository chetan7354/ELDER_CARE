import Link from "next/link";

const link = "inline-flex min-h-11 items-center text-white/85 underline-offset-4 hover:text-white hover:underline focus-visible:outline-lamp";

export function SiteFooter() {
  return (
    <footer className="bg-night text-white">
      <div className="mx-auto grid max-w-7xl gap-x-12 gap-y-8 px-4 py-12 sm:px-6 grid-cols-2 md:grid-cols-[1.4fr_1fr_1fr]">
        <div className="col-span-2 md:col-span-1">
          <p className="title text-3xl">CareCircle</p>
          <p className="mt-3 max-w-sm text-white/80">
            Care coordination for parents who live alone. We are not an ambulance service. In a medical emergency, dial{" "}
            <a className="font-bold text-lamp underline underline-offset-4 focus-visible:outline-lamp" href="tel:112">112</a>.
          </p>
        </div>
        <nav aria-label="For families">
          <p className="font-semibold text-lamp">Families</p>
          <ul>
            <li><Link className={link} href="/register">Family sign-up</Link></li>
            <li><Link className={link} href="/forgot-password">Reset a password</Link></li>
          </ul>
        </nav>
        <nav aria-label="For helpers and hospitals">
          <p className="font-semibold text-lamp">Helpers and hospitals</p>
          <ul>
            <li><Link className={link} href="/responder/register">Helper sign-up</Link></li>
            <li><Link className={link} href="/responder">Helper home</Link></li>
          </ul>
        </nav>
      </div>
    </footer>
  );
}
