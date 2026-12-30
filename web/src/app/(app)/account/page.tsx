import { connection } from "next/server";
import { Suspense } from "react";

import { CoreErrorNotice } from "@/components/CoreErrorNotice";
import { PageIntro } from "@/components/product";
import { Loading, SectionTitle, button } from "@/components/ui";
import { formatDate } from "@/lib/format";
import { userCore } from "@/lib/session";
import type { Me } from "@/lib/types";

import { signOut } from "./actions";
import { DeleteAccount } from "./DeleteAccount";

export const metadata = { title: "Account · PointProof" };

export default function AccountPage() {
  return (
    <Suspense fallback={<Loading what="your account" />}>
      <Account />
    </Suspense>
  );
}

async function Account() {
  await connection();
  let me: Me;
  try {
    me = await userCore<Me>("/api/v1/me", {}, "/account");
  } catch (e) {
    return (
      <div className="pt-8">
        <CoreErrorNotice error={e} />
      </div>
    );
  }
  return (
    <>
      <PageIntro title="Account" description="Manage your sign-in and saved data." />
      <section aria-labelledby="account-details" className="my-6 rounded-sheet border border-rule bg-surface p-4 sm:p-6">
        <h2 id="account-details" className="font-serif text-lg font-medium">Sign-in details</h2>
        <p className="mt-2 text-base text-ink [overflow-wrap:anywhere]">{me.email}</p>
        <p className="text-sm text-ink-3">Member since {formatDate(me.created_at)}</p>
        <form action={signOut} className="mt-6">
          <button type="submit" className={button.secondary}>
            Sign out
          </button>
        </form>
      </section>
      <section aria-label="Delete account" className="pt-4">
        <SectionTitle>Delete my account</SectionTitle>
        <p className="mt-3 max-w-prose text-sm text-ink-2">
          This signs you out everywhere at once. Your wallet and everything else you saved is removed for good within 7
          days. It cannot be undone.
        </p>
        <DeleteAccount />
      </section>
    </>
  );
}
