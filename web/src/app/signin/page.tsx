import type { Metadata } from "next";
import { Suspense } from "react";

import { PageIntro } from "@/components/product";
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
    <section className="mx-auto mt-8 max-w-md rounded-sheet border border-rule bg-surface p-4 sm:mt-12 sm:p-8">
      <PageIntro
        title="Sign in"
        description={codeInLog
          ? <>Request a 6-digit code, then run <code className="font-mono text-sm">./pointproof.sh code</code> on this computer to see it.</>
          : `We’ll email you a 6-digit code${process.env.GOOGLE_CLIENT_ID ? ", or you can sign in with Google" : ""}.`}
      />
      {deleted ? (
        <p role="status" className="mt-4 text-sm text-ink-2">
          Your account is deleted. Everything is removed for good within 7 days.
        </p>
      ) : null}
      <SignInForm next={next ?? "/wallet"} googleClientId={process.env.GOOGLE_CLIENT_ID || null} codeInLog={codeInLog} />
    </section>
  );
}
