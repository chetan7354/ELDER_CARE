import type { Metadata } from "next";
import { CrisisLines } from "@/components/crisis";
import { Page as Frame } from "@/components/ui";

export const metadata: Metadata = { title: "Talk to someone now · CareCircle" };

/** Open to everyone, signed in or not, and it appears at once. */
export default function Support() {
  return (
    <Frame size="sm" still>
      <div className="flex flex-col gap-6">
        <div>
          <h1 className="display text-4xl sm:text-5xl">You are not alone.</h1>
          <p className="mt-3 text-lg text-body">If you are thinking about ending your life or hurting yourself, please talk to a person now.</p>
          <p className="mt-2 text-lg text-body" lang="hi">आप अकेले नहीं हैं। कृपया अभी किसी से बात करें।</p>
        </div>
        <CrisisLines />
        <section>
          <h2 className="title text-2xl">While you wait or decide</h2>
          <ul className="mt-3 flex list-disc flex-col gap-2 pl-5 text-lg text-body marker:text-peacock">
            <li>Call or go to someone you trust. You can say: &quot;I am not okay. Please stay with me.&quot;</li>
            <li>Move away from anything you could use to hurt yourself.</li>
            <li>If 14416 does not connect, try <a className="link" href="tel:18008914416">1800-89-14416</a>.</li>
          </ul>
        </section>
        <p className="text-soft">CareCircle is not a crisis service and does not diagnose. Opening this page does not alert anyone.</p>
      </div>
    </Frame>
  );
}
