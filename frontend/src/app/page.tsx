"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect } from "react";
import { useSession } from "@/lib/session";
import { homeFor } from "@/lib/api";
import { SiteFooter } from "@/components/footer";
import { HomeStory, StoryActions } from "@/components/scene/home-story";

export default function Home() {
  const { user } = useSession();
  const router = useRouter();
  useEffect(() => {
    if (user) router.replace(homeFor(user.role));
  }, [user, router]);

  return (
    <>
      <HomeStory>
        <h1 className="display text-[2.6rem] max-[359px]:text-[2.1rem] sm:text-6xl lg:text-7xl">Daily <span className="whitespace-nowrap">check-ins</span> for parents who live alone</h1>
        {/* On phones the two buttons come before the words, so emergency help shows without scrolling. */}
        <p className="mt-5 max-w-lg text-lg text-body max-sm:order-1 lg:text-xl">
          Every scheduled check-in is either completed, or escalated to you and our care team until someone
          confirms your parent is okay.
        </p>
        <StoryActions />
        <p className="mt-6 max-w-lg text-sm text-body max-sm:order-1">
          Early preview. Phone calls are simulated, and emergency help depends on volunteers and hospitals who have joined near you. For a medical emergency call <a className="font-bold underline" href="tel:112">112</a>.
        </p>
      </HomeStory>

      <section className="relative z-10 -mt-10 rounded-t-[2.5rem] bg-paper">
        <div className="mx-auto grid max-w-7xl gap-10 px-4 py-24 sm:px-6 lg:grid-cols-[1.25fr_1fr] lg:gap-20 lg:py-36">
          <h2 className="display reveal text-5xl sm:text-6xl lg:text-7xl">Nothing starts without their yes.</h2>
          <div className="reveal flex flex-col gap-5 text-lg text-body lg:pt-3">
            <p>
              After you add your parent, our care team calls them to explain the service in their language and asks for their
              consent. Until they agree, no check-in call is made.
            </p>
            <p>
              Consent comes from them, not from you. Home visits are a separate question, and so is sharing health information.
              They can ask us to stop, and we do.
            </p>
          </div>
        </div>
      </section>

      <section className="bg-surface">
        <div className="mx-auto grid max-w-7xl items-center gap-14 px-4 py-24 sm:px-6 lg:grid-cols-[1fr_1.1fr] lg:py-32">
          <div className="reveal order-last mx-auto w-full max-w-72 lg:order-first lg:max-w-88">
            <div className="dome-well">
              <Link href="/emergency" aria-label="Open the emergency button" className="dome flex aspect-square w-full flex-col items-center justify-center focus-visible:outline-alarm">
                <span className="display text-6xl">HELP</span>
                <span className="mt-1 text-2xl font-semibold" lang="hi">मदद चाहिए</span>
              </Link>
            </div>
          </div>
          <div className="reveal">
            <h2 className="display text-5xl text-alarm-ink sm:text-6xl">Alone and need help now?</h2>
            <p className="mt-5 max-w-lg text-xl text-body">One tap asks verified people and hospitals near you. The first to accept comes to you or takes you to hospital, and you can follow them live.</p>
            <p className="mt-5 max-w-lg text-lg text-body">Your parent can have the same button on their own phone. It opens straight to one big key, with no password.</p>
            <p className="mt-7 text-lg">If life is in danger, call <a href="tel:112" className="font-bold text-alarm-ink underline underline-offset-4">112</a> or <a href="tel:108" className="font-bold text-alarm-ink underline underline-offset-4">108</a> first.</p>
          </div>
        </div>
      </section>

      <section className="bg-peacock-deep text-white">
        <div className="mx-auto max-w-7xl px-4 py-24 sm:px-6 lg:py-32">
          <h2 className="display reveal max-w-4xl text-5xl sm:text-6xl lg:text-7xl">Be the person ten minutes away.</h2>
          <div className="mt-12 grid gap-x-16 gap-y-8 lg:grid-cols-[1.4fr_1fr] lg:items-end">
            <dl className="divide-y divide-white/20 border-y border-white/20">
              {[
                ["Before you go on duty", "Our team checks who you are. You are not expected to give medical care."],
                ["When someone needs help", "Your phone rings. You see how far away they are, and choose to go or not."],
                ["After you accept", "You get the address and their number. They see your name and where you are."],
              ].map(([t, d]) => (
                <div key={t} className="reveal grid gap-1 py-6 sm:grid-cols-[15rem_1fr] sm:gap-6">
                  <dt className="text-lg font-semibold text-lamp">{t}</dt><dd className="text-lg text-white/90">{d}</dd>
                </div>
              ))}
            </dl>
            <div className="reveal flex flex-col items-start gap-4 lg:pl-6">
              <Link href="/responder/register" className="btn btn-lg btn-lamp focus-visible:outline-lamp">Join as a helper or hospital</Link>
              <p className="text-white/85">Already with us? <Link href="/login" className="font-semibold text-white underline underline-offset-4 focus-visible:outline-lamp">Sign in</Link></p>
            </div>
          </div>
        </div>
      </section>
      <SiteFooter />
    </>
  );
}
