import { AdminFrame } from "@/components/ui";

import { NewCardForm } from "./NewCardForm";

export default function NewCardPage() {
  return (
    <AdminFrame>
      <div className="max-w-2xl py-10">
        <h1 className="font-serif text-xl text-ink">Add a card</h1>
        <p className="mt-2 text-sm text-ink-2">
          Give the bank pages that hold the card&rsquo;s features and terms. Only allow-listed bank domains are fetched.
          Adding the card starts the first read.
        </p>
        <NewCardForm />
      </div>
    </AdminFrame>
  );
}
