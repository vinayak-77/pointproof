import { describe, expect, it } from "vitest";

import type { WalletCard } from "./types";
import { ordinal, settingsLine } from "./wallet";

const card = (over: Partial<WalletCard>): WalletCard => ({
  id: 1,
  card: { slug: "demo-bank-gold", name: "Demo Bank Gold", issuer: "Demo Bank", network: "visa", published_version: 1 },
  nickname: null,
  statement_day: null,
  anniversary_month: null,
  anniversary_year: null,
  preferred_redemption: null,
  redemption_options: ["statement_credit"],
  earns_points: true,
  added_at: "2026-12-17T00:00:00Z",
  ...over,
});

describe("ordinal", () => {
  it("uses th for 11 to 13", () => {
    expect([1, 2, 3, 4, 11, 12, 13, 21, 22, 31].map(ordinal)).toEqual(["1st", "2nd", "3rd", "4th", "11th", "12th", "13th", "21st", "22nd", "31st"]);
  });
});

describe("settingsLine", () => {
  it("says what is missing and what is set", () => {
    expect(settingsLine(card({}))).toEqual(["Statement day not set"]);
    expect(settingsLine(card({ statement_day: 12, anniversary_month: 3, anniversary_year: 2024, preferred_redemption: "statement_credit" }))).toEqual([
      "Statement on the 12th",
      "Card year from Mar 2024",
      "Redeem as statement credit",
    ]);
  });
});
