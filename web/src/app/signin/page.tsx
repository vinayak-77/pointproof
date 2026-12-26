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
  // Set only by the localhost demo (infra/demo), where no email is sent.
  const email = process.env.DEMO_LOGIN_EMAIL;
  const code = process.env.DEMO_LOGIN_CODE;
  const demo = email && code ? { email, code } : null;
  return (
    <section className="max-w-sm py-12">
      <h1 className="font-serif text-xl text-ink">Sign in</h1>
      <p className="mt-2 text-sm text-ink-2">
        {demo
          ? "No password, only a 6-digit code."
          : `No password. We email you a 6-digit code${process.env.GOOGLE_CLIENT_ID ? ", or you can use your Google account" : ""}.`}
      </p>
      {demo ? (
        <p className="mt-4 border-y border-rule py-3 text-sm text-ink-2">
          This is a demo with fictional cards and spending. Sign in as{" "}
          <span className="text-ink">{demo.email}</span> with code{" "}
          <span className="text-ink tabular-nums">{demo.code}</span>.
        </p>
      ) : null}
      {deleted ? (
        <p role="status" className="mt-4 text-sm text-ink-2">
          Your account is deleted. Everything is removed for good within 7 days.
        </p>
      ) : null}
      <SignInForm next={next ?? "/wallet"} googleClientId={process.env.GOOGLE_CLIENT_ID || null} demoEmail={demo?.email} />
    </section>
  );
}
