import type { Metadata } from "next";
import { Suspense } from "react";

import { SiteFrame } from "@/components/site";
import { Loading } from "@/components/ui";

import { SignInForm } from "./SignInForm";

export const metadata: Metadata = { title: "Sign in · PointProof", robots: { index: false } };

type Search = Promise<{ next?: string; deleted?: string }>;

export default function SignInPage({ searchParams }: { searchParams: Search }) {
  return (
    <SiteFrame>
      <Suspense fallback={<Loading what="sign-in" />}>
        <SignIn searchParams={searchParams} />
      </Suspense>
    </SiteFrame>
  );
}

async function SignIn({ searchParams }: { searchParams: Search }) {
  const { next, deleted } = await searchParams;
  // Set by pointproof.sh on localhost when no mailbox is configured: the code is in core-api's log.
  const codeInLog = process.env.SIGNIN_CODE_IN_LOG === "true";
  return (
    <section className="max-w-sm py-12">
      <h1 className="font-serif text-xl text-ink">Sign in</h1>
      <p className="mt-2 text-sm text-ink-2">
        {codeInLog
          ? "No password, only a 6-digit code. This computer does not send email: after asking for a code, run ./pointproof.sh code to see it."
          : `No password. We email you a 6-digit code${process.env.GOOGLE_CLIENT_ID ? ", or you can use your Google account" : ""}.`}
      </p>
      {deleted ? (
        <p role="status" className="mt-4 text-sm text-ink-2">
          Your account is deleted. Everything is removed for good within 7 days.
        </p>
      ) : null}
      <SignInForm next={next ?? "/wallet"} googleClientId={process.env.GOOGLE_CLIENT_ID || null} codeInLog={codeInLog} />
    </section>
  );
}
