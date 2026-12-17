import Link from "next/link";

export default function Home() {
  return (
    <main className="mx-auto max-w-3xl px-4 py-16 sm:px-8">
      <h1 className="font-serif text-xl">PointProof</h1>
      <p className="mt-2 text-base text-ink-2">
        Credit card rewards for India, with the bank&rsquo;s own words behind every number.
      </p>
      <p className="mt-8 text-sm">
        <Link href="/admin" className="text-accent underline underline-offset-4">
          Card knowledge admin
        </Link>
      </p>
    </main>
  );
}
