"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { Suspense } from "react";

// R1-S3: "Send feedback" on every page, carrying the page it was sent from (the path only, never the query string).
export function FeedbackLink({ className }: { className?: string }) {
  return (
    <Suspense fallback={<Plain className={className} from="" />}>
      <WithPath className={className} />
    </Suspense>
  );
}

function WithPath({ className }: { className?: string }) {
  return <Plain className={className} from={usePathname()} />;
}

function Plain({ className, from }: { className?: string; from: string }) {
  const href = from && from !== "/feedback" ? `/feedback?from=${encodeURIComponent(from)}` : "/feedback";
  return (
    <Link href={href} className={className ?? "inline-flex min-h-11 items-center text-ink-2 underline underline-offset-4 hover:text-ink"}>
      Send feedback
    </Link>
  );
}
