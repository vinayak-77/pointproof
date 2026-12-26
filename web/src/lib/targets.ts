import { formatDate } from "@/lib/format";
import type { Target } from "@/lib/types";

/** Within 30 days of the deadline and not reached: shown in the caution colour. */
export function deadlineNear(t: Target): boolean {
  return !t.reached && t.days_left !== null && t.days_left <= 30;
}

export function deadlineWords(t: Target): string {
  if (t.deadline === null || t.days_left === null) return "";
  if (t.reached) return `Reached. This period ends on ${formatDate(t.deadline)}`;
  if (t.days_left === 0) return `Ends today, ${formatDate(t.deadline)}`;
  if (t.days_left === 1) return `Ends tomorrow, ${formatDate(t.deadline)}`;
  return `${t.days_left} days left, until ${formatDate(t.deadline)}`;
}

/** Milestones first in the order the rules list them, then the fee waiver; blocked ones last. */
export function ordered(targets: Target[]): Target[] {
  return [...targets].sort((a, b) => Number(a.blocked !== null) - Number(b.blocked !== null));
}
