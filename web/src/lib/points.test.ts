import { describe, expect, it } from "vitest";

import { expiresSoon, expiryWords, shownValue } from "./points";
import type { PointsLot } from "./types";

const lot = (over: Partial<PointsLot>): PointsLot => ({
  id: 1,
  wallet_card_id: 1,
  card: { slug: "demo-bank-gold", name: "Demo Bank Gold" },
  points: 12000,
  expires_on: "2027-01-31",
  days_left: 45,
  expired: false,
  values: [
    { redemption_key: "flights", type: "partner_portal", rupees: 6000, max_points_per_month: null, preferred: false },
    { redemption_key: "cash", type: "statement_credit", rupees: 2400, max_points_per_month: null, preferred: false },
  ],
  unvalued: null,
  ...over,
});

describe("points lots", () => {
  it("says when points expire", () => {
    expect(expiryWords(lot({}))).toBe("Expire in 45 days, on 31 Jan 2027");
    expect(expiryWords(lot({ days_left: 1 }))).toBe("Expire tomorrow");
    expect(expiryWords(lot({ days_left: 0 }))).toBe("Expire today");
    expect(expiryWords(lot({ days_left: -3, expired: true }))).toBe("Expired on 31 Jan 2027");
  });

  it("marks lots inside 30 days, not expired ones", () => {
    expect(expiresSoon(lot({ days_left: 30 }))).toBe(true);
    expect(expiresSoon(lot({ days_left: 31 }))).toBe(false);
    expect(expiresSoon(lot({ days_left: -1, expired: true }))).toBe(false);
  });

  it("shows the preferred redemption, else the best", () => {
    expect(shownValue(lot({}))?.redemption_key).toBe("flights");
    const preferred = lot({});
    preferred.values[1].preferred = true;
    expect(shownValue(preferred)?.redemption_key).toBe("cash");
    expect(shownValue(lot({ values: [] }))).toBeNull();
  });
});
