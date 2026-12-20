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
        <SessionProvider>
          <AppHeader />
          <main className="mx-auto w-full max-w-4xl px-4 py-6">{children}</main>
        </SessionProvider>
      </body>
    </html>
  );
}
