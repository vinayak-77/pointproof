import { formatDate } from "./format";
import type { PointsLot, PointsValue } from "./types";

// Words for points lots on the wallet (F10). Values and days are printed as core sent them.

/** "Expire in 45 days, on 31 Jan 2027", "Expire tomorrow", "Expire today" or "Expired on 31 Jan 2027". */
export function expiryWords(lot: PointsLot): string {
  const on = formatDate(lot.expires_on);
  if (lot.expired) return `Expired on ${on}`;
  if (lot.days_left === 0) return "Expire today";
  if (lot.days_left === 1) return "Expire tomorrow";
  return `Expire in ${lot.days_left} days, on ${on}`;
}

/** Within the 30-day reminder: shown in the caution colour. */
export function expiresSoon(lot: PointsLot): boolean {
  return !lot.expired && lot.days_left <= 30;
}

/** The value to show: the user's preferred redemption when the card has it, otherwise the best one. */
export function shownValue(lot: PointsLot): PointsValue | null {
  return lot.values.find((v) => v.preferred) ?? lot.values[0] ?? null;
}
