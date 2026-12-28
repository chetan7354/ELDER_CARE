import type { Metadata, Viewport } from "next";
import { Suspense } from "react";
import { Anek_Devanagari } from "next/font/google";
import "./globals.css";
import { SessionProvider } from "@/lib/session";
import { AppHeader } from "@/components/header";
import { FamilyTabBar } from "@/components/family-nav";

// One variable family for English and Hindi, so both scripts share the same drawing.
const anek = Anek_Devanagari({ subsets: ["latin", "devanagari"], axes: ["wdth"], variable: "--font-anek", display: "swap" });

export const metadata: Metadata = {
  title: "CareCircle",
  description: "Care coordination for parents who live alone",
};

export const viewport: Viewport = { themeColor: "#edf2ef" };

export default function RootLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  return (
    <html lang="en" className={anek.variable} data-scroll-behavior="smooth">
      <body className="min-h-screen antialiased">
        {process.env.NEXT_PUBLIC_TEST_SITE === "true" && (
          <div role="note" className="bg-lamp-wash px-4 py-2 text-center text-sm font-medium text-lamp-ink">
            Test version: phone calls are simulated and no real ambulance is connected. In a real emergency call 112.
            Please don&apos;t enter real health information.
          </div>
        )}
        <SessionProvider>
          <AppHeader />
          <main>{children}</main>
          <Suspense><FamilyTabBar /></Suspense>
        </SessionProvider>
      </body>
    </html>
  );
}
