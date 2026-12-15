// Mirrors the engine's Category enum and schema $defs/category (lower snake case on the wire).
export const CATEGORIES = [
  "dining",
  "food_delivery",
  "groceries",
  "online_shopping",
  "shopping",
  "travel",
  "flights",
  "hotels",
  "fuel",
  "rent",
  "property_management",
  "wallet_load",
  "money_transfer",
  "utilities",
  "government",
  "tolls",
  "insurance",
  "education",
  "healthcare",
  "charity",
  "jewellery",
  "gambling",
  "business_services",
  "emi",
  "entertainment",
  "other",
] as const;

export const CHANNELS = ["online", "offline", "upi"] as const;

export function words(value: string): string {
  const s = value.replaceAll("_", " ");
  return s === "upi" ? "UPI" : s[0].toUpperCase() + s.slice(1);
}
