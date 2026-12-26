import type { Metadata } from "next";
import { Suspense } from "react";

import { SiteFrame } from "@/components/site";
import { Loading } from "@/components/ui";

import { FeedbackForm } from "./FeedbackForm";

export const metadata: Metadata = { title: "Send feedback · PointProof", robots: { index: false } };

type Search = Promise<{ from?: string }>;

export default function FeedbackPage({ searchParams }: { searchParams: Search }) {
  return (
    <SiteFrame>
      <header className="py-10">
        <h1 className="font-serif text-xl text-ink sm:text-2xl">Send feedback</h1>
        <p className="mt-3 max-w-prose text-sm text-ink-2">
          A wrong figure, something hard to find, a card you want added. Every message is read.
        </p>
      </header>
      <Suspense fallback={<Loading what="the form" />}>
        <Form searchParams={searchParams} />
      </Suspense>
    </SiteFrame>
  );
}

async function Form({ searchParams }: { searchParams: Search }) {
  const { from } = await searchParams;
  const page = typeof from === "string" && /^\/[A-Za-z0-9/_\-.[\]]{0,199}$/.test(from) ? from : "/";
  return (
    <>
      {page !== "/" ? <p className="pb-4 text-sm text-ink-3">About the page {page}</p> : null}
      <FeedbackForm from={page} />
    </>
  );
}
