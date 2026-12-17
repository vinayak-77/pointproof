import type { Metadata } from "next";

import { AppShell } from "@/components/app-shell";

export const metadata: Metadata = { robots: { index: false } };

export default function AppLayout({ children }: LayoutProps<"/">) {
  return <AppShell>{children}</AppShell>;
}
