import Link from "next/link";

import { ProductIcon, type ProductIconName } from "@/components/product";
import { SiteFrame } from "@/components/site";
import { button } from "@/components/ui";

const tools: { href: string; icon: ProductIconName; title: string; description: string }[] = [
  { href: "/wallet", icon: "wallet", title: "Set up your wallet", description: "Add the cards you already hold. All you need is the card name." },
  { href: "/ask", icon: "compare", title: "Compare before paying", description: "Enter a purchase to see which card earns the most in rupees." },
  { href: "/statements", icon: "statement", title: "Review past rewards", description: "Upload a statement to see where a different card could have earned more." },
];

export default function Home() {
  return (
    <SiteFrame wide>
      <section className="grid items-center gap-8 border-b border-rule py-12 md:grid-cols-[1.15fr_1fr] md:gap-12 md:py-16">
        <div>
          <p className="mb-4 text-sm font-medium text-ink-2">Credit card rewards for India</p>
          <h1 className="max-w-[16ch] font-serif text-2xl font-medium tracking-tight text-ink lg:text-3xl">
            Know which card to use before you pay.
          </h1>
          <p className="mt-4 max-w-[43ch] text-lg leading-normal text-ink-2">
            Compare the cards you already hold and see the bank&rsquo;s terms behind each estimate.
          </p>
          <div className="mt-6 flex flex-wrap gap-3">
            <Link href="/ask" className={`${button.primary} gap-2`}>
              Find my best card <ProductIcon name="arrow" className="size-4" />
            </Link>
            <Link href="/cards" className={button.secondary}>Browse cards</Link>
          </div>
        </div>

        <div className="rounded-sheet border border-rule bg-surface">
          <div className="flex items-center gap-2 border-b border-rule px-4 py-3 text-sm font-medium text-ink sm:px-6">
            <ProductIcon name="compare" />
            What a comparison shows
          </div>
          <dl className="divide-y divide-rule px-4 sm:px-6">
            <div className="flex items-center justify-between gap-4 py-4">
              <dt className="text-sm text-ink-2">Your purchase</dt>
              <dd className="text-right text-sm font-medium text-ink">Shop, amount and payment method</dd>
            </div>
            <div className="flex items-center justify-between gap-4 py-4">
              <dt className="text-sm text-ink-2">Your best card</dt>
              <dd className="text-right text-sm font-medium text-ink">Estimated reward in rupees</dd>
            </div>
          </dl>
          <div className="flex items-start gap-3 rounded-b-sheet border-t border-rule bg-accent-soft px-4 py-4 sm:px-6">
            <ProductIcon name="quote" className="mt-0.5 size-5 text-ink-2" />
            <p className="text-sm text-ink-2"><strong className="font-medium text-ink">Check the source.</strong> Tap a reward estimate to read the bank&rsquo;s clause and any limits that apply.</p>
          </div>
        </div>
      </section>
      <section aria-labelledby="tools-title" className="pt-8 sm:pt-12">
        <h2 id="tools-title" className="font-serif text-xl font-medium tracking-tight">Put your cards to work</h2>
        <ul className="mt-4 grid gap-x-6 md:grid-cols-3">
          {tools.map((tool) => (
            <li key={tool.href} className="border-t border-rule">
              <Link href={tool.href} className="group flex h-full items-start gap-3 rounded-control py-4 hover:bg-surface sm:py-6">
                <ProductIcon name={tool.icon} className="mt-0.5 size-5 text-ink-2" />
                <span className="flex-1">
                  <span className="block font-medium text-ink group-hover:underline group-hover:underline-offset-4">{tool.title}</span>
                  <span className="mt-1 block text-sm text-ink-2">{tool.description}</span>
                </span>
                <ProductIcon name="arrow" className="mt-1 size-4 text-ink-3" />
              </Link>
            </li>
          ))}
        </ul>
      </section>
    </SiteFrame>
  );
}
