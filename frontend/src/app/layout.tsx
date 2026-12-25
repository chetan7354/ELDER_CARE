import type { Metadata } from "next";
import "./globals.css";
import { SessionProvider } from "@/lib/session";
import { AppHeader } from "@/components/header";

export const metadata: Metadata = {
  title: "CareCircle",
  description: "Care coordination for parents who live alone",
};

export default function RootLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  return (
    <html lang="en">
      <body className="min-h-screen antialiased">
        {process.env.NEXT_PUBLIC_TEST_SITE === "true" && (
          <div role="note" className="bg-amber-100 px-4 py-2 text-center text-base font-medium text-amber-950">
            Test version: phone calls are simulated and no real ambulance is connected. In a real emergency call 112.
            Please don&apos;t enter real health information.
          </div>
        )}
        <SessionProvider>
          <AppHeader />
          <main className="mx-auto w-full max-w-4xl px-4 py-6">{children}</main>
        </SessionProvider>
      </body>
    </html>
  );
}
