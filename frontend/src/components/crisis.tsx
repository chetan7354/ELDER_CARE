import Link from "next/link";

const line = "flex min-h-16 items-center justify-between gap-4 rounded-2xl px-5 py-3 text-left";

/**
 * People to talk to now. Fixed words and phone numbers, never a chat reply, and it works without signing in.
 * Tele-MANAS is the Government of India's free, 24x7 mental health line.
 */
export function CrisisLines() {
  return (
    <ul className="flex flex-col gap-3">
      <li>
        <a href="tel:14416" className={`${line} bg-peacock text-white transition-colors hover:bg-peacock-deep`}>
          <span><span className="title block text-xl">Call Tele-MANAS</span><span className="block">Free mental health support from trained people, day and night.</span></span>
          <span className="display text-3xl">14416</span>
        </a>
      </li>
      <li>
        <a href="tel:112" className={`${line} bg-alarm text-white transition-colors hover:bg-alarm-deep focus-visible:outline-alarm`}>
          <span><span className="title block text-xl">In danger right now</span><span className="block">Police, ambulance and fire</span></span>
          <span className="display text-3xl">112</span>
        </a>
      </li>
    </ul>
  );
}

/** Shown in place of the usual thank-you when a note sounds like it needs a person, not an app. */
export function CrisisCard() {
  return (
    <div role="alert" data-testid="crisis-card" className="flex flex-col gap-4">
      <p className="title text-2xl">Thank you for writing that down. You don&apos;t have to carry it alone.</p>
      <p className="text-lg text-body">Please talk to someone now. If a person you trust is near, tell them how you feel and ask them to stay with you.</p>
      <CrisisLines />
      <p className="text-soft">CareCircle has not told anyone what you wrote. <Link href="/support" className="link">More ways to get help</Link></p>
    </div>
  );
}
