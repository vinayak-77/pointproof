// The only number and date formatting in the app (pointproof-ui skill): Indian grouping, no inline formatting.

const rupees = new Intl.NumberFormat("en-IN", { style: "currency", currency: "INR", maximumFractionDigits: 2 });
const rupeesWhole = new Intl.NumberFormat("en-IN", { style: "currency", currency: "INR", maximumFractionDigits: 0 });
const plain = new Intl.NumberFormat("en-IN", { maximumFractionDigits: 2 });
const date = new Intl.DateTimeFormat("en-IN", { day: "numeric", month: "short", year: "numeric", timeZone: "Asia/Kolkata" });
const dateTime = new Intl.DateTimeFormat("en-IN", {
  day: "numeric",
  month: "short",
  hour: "2-digit",
  minute: "2-digit",
  timeZone: "Asia/Kolkata",
});

/** Engine amounts arrive in paise. */
export function formatRupees(paise: number): string {
  return paise % 100 === 0 ? rupeesWhole.format(paise / 100) : rupees.format(paise / 100);
}

/** Rule values (fees, thresholds) are written in rupees in the rule set. */
export function formatRupeeAmount(value: number): string {
  return Number.isInteger(value) ? rupeesWhole.format(value) : rupees.format(value);
}

export function formatPoints(n: number): string {
  return `${plain.format(n)} pts`;
}

export function formatNumber(n: number): string {
  return plain.format(n);
}

export function formatDate(iso: string): string {
  return date.format(new Date(iso));
}

export function formatDateTime(iso: string): string {
  return dateTime.format(new Date(iso));
}

const rupeesExact = new Intl.NumberFormat("en-IN", { style: "currency", currency: "INR", minimumFractionDigits: 2, maximumFractionDigits: 2 });

/** Rupees with paise always shown: for figures compared side by side (pointproof-ui skill). */
export function formatRupeesExact(value: number): string {
  return rupeesExact.format(value);
}
