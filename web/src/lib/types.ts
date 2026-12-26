// Shapes of the core-api admin responses (snake_case JSON).

export type Card = {
  id: number;
  slug: string;
  issuer: string;
  name: string;
  network: string;
  variant: string | null;
  status: string;
};

export type Refresh = {
  id: number;
  card_id: number;
  status: "fetching" | "extracting" | "unchanged" | "done" | "failed";
  requested_by: string | null;
  requested_at: string;
  extract_job_id: number | null;
};

export type CardSummary = {
  card: Card;
  latest_refresh: Refresh | null;
  published_version: number | null;
  open_draft_id: number | null;
};

export type CardSource = { id: number; url: string; kind_hint: string | null };

export type CardDetail = {
  card: Card;
  sources: CardSource[];
  refreshes: Refresh[];
  published_version: number | null;
  open_draft_id: number | null;
};

export type DraftSummary = {
  id: number;
  card_id: number;
  card_slug: string;
  card_name: string;
  version: number;
  status: "in_review" | "rejected_by_validation";
  open_items: number;
  created_at: string;
};

export type ReviewItem = {
  id: number;
  rule_key: string;
  issue: "new_rule" | "quote_mismatch" | "missing_quote" | "low_confidence" | "changed";
  detail: string | null;
  status: "open" | "approved" | "rejected";
  reviewer: string | null;
};

export type RuleSource = {
  id: number;
  rule_key: string;
  source_document_id: number | null;
  quote: string;
  char_start: number | null;
  char_end: number | null;
};

export type DocumentView = {
  id: number;
  url: string;
  kind: string;
  fetched_at: string;
  normalised_text: string | null;
};

export type Json = null | boolean | number | string | Json[] | { [key: string]: Json };

export type DraftDetail = {
  card: Card;
  id: number;
  version: number;
  status: string;
  rules: { [key: string]: Json };
  validation_errors: string[] | null;
  not_stated: { topic: string; note: string }[] | null;
  model: string | null;
  prompt_version: string | null;
  items: ReviewItem[];
  sources: RuleSource[];
  documents: DocumentView[];
};

export type GoldenExample = {
  id: number;
  name: string;
  purchase: {
    category: string;
    merchant: string | null;
    amount: number;
    date: string;
    channel: string;
    international: boolean;
  };
  state: Json;
  expected_units: number;
  source_note: string;
  created_by: string;
};

export type JobRow = {
  id: number;
  type: string;
  status: string;
  attempts: number;
  error: string | null;
  card_name: string | null;
  url: string | null;
  updated_at: string | null;
};

export type GoldenFailure = { name: string; expected: number; actual: number; explanation: string[] };

export type ApiError = { error: string; details: string[]; data?: { [key: string]: Json } };

// Public card pages (F4).

export type CatalogCard = {
  slug: string;
  name: string;
  issuer: string;
  network: string;
  variant: string | null;
  published_version: number | null;
  published_at: string | null;
  last_checked_at: string | null;
};

export type PublicSource = { rule_key: string; quote: string; url: string; fetched_at: string };

export type PublishedRules = {
  version: number;
  published_at: string;
  rules: { [key: string]: Json };
  sources: PublicSource[];
};

export type CardPage = { card: CatalogCard; published: PublishedRules | null };

export type UserReport = {
  id: number;
  card_slug: string;
  card_name: string;
  version: number;
  rule_set_status: string;
  rule_key: string;
  note: string;
  status: "open" | "approved" | "rejected";
  reviewer: string | null;
  created_at: string;
  decided_at: string | null;
};

// Signed-in app (F3).

export type WalletCard = {
  id: number;
  card: { slug: string; name: string; issuer: string; network: string; published_version: number | null };
  nickname: string | null;
  statement_day: number | null;
  anniversary_month: number | null;
  anniversary_year: number | null;
  preferred_redemption: string | null;
  redemption_options: string[];
  /** False for a cashback card: it has no points to track. */
  earns_points: boolean;
  added_at: string;
};

export type Me = { id: number; email: string; created_at: string };

// F5: best card for a purchase. Every number comes from core's engine; `less_than_best` too.
export type RecommendStep = { rule_key: string; description: string; delta: number };

export type CardOption = {
  rank: number;
  wallet_card_id: number;
  card: { slug: string; name: string; issuer: string };
  nickname: string | null;
  rule_version: number;
  earned: number;
  unit: "points" | "cashback";
  value: number;
  redemption_key: string;
  redemption_type: string;
  preferred_redemption: boolean;
  less_than_best: number;
  applied_rule_keys: string[];
  caps_hit: string[];
  milestones_reached: string[];
  explanation: RecommendStep[];
  sources: PublicSource[];
  assumptions: string[];
};

export type Recommendation = {
  merchant_name: string | null;
  merchant_norm: string | null;
  category: string | null;
  category_source: "you" | "dictionary" | "admin" | "llm" | "unknown";
  needs_category: boolean;
  amount: number;
  channel: string;
  international: boolean;
  date: string;
  reason: string;
  cards: CardOption[];
  unverified: { wallet_card_id: number; card: { slug: string; name: string; issuer: string }; nickname: string | null; why: string }[];
};

// F8: the notification inbox.
export type NotificationItem = {
  id: number;
  type: "DEVALUATION" | "EXPIRY" | "MILESTONE" | "RENEWAL_VERDICT" | "STATEMENT_READY";
  title: string;
  body: string;
  link: string | null;
  created_at: string;
  read_at: string | null;
};

export type NotificationPage = { items: NotificationItem[]; page: number; has_more: boolean; unread: number };

// F10: points a user holds and when they expire. `rupees` comes from core's engine; the browser only prints it.
export type PointsValue = {
  redemption_key: string;
  type: string;
  rupees: number;
  max_points_per_month: number | null;
  preferred: boolean;
};

export type PointsLot = {
  id: number;
  wallet_card_id: number;
  card: { slug: string; name: string };
  points: number;
  expires_on: string;
  days_left: number;
  expired: boolean;
  values: PointsValue[];
  unvalued: string | null;
};

/** F11: the rupee comparison for what is left of a target. Figures are null when there is nothing to compare. */
export type TargetWorth = {
  amount: number;
  here: number | null;
  fee_saved: number | null;
  other_card: string | null;
  other: number | null;
  difference: number | null;
  text: string;
};

/** F11: one milestone or the fee waiver of a wallet card. */
export type Target = {
  key: string;
  kind: "milestone" | "fee_waiver";
  label: string;
  rule_key: string;
  threshold: number;
  spent: number | null;
  remaining: number | null;
  percent: number;
  reached: boolean;
  period_start: string | null;
  deadline: string | null;
  days_left: number | null;
  reward: string;
  reward_value: number | null;
  worth: TargetWorth | null;
  blocked: string | null;
};

export type CardTargets = {
  wallet_card_id: number;
  card: { slug: string; name: string; issuer: string };
  nickname: string | null;
  targets: Target[];
  message: string | null;
};

/** F12: monthly rupees per questionnaire category. */
export type Questionnaire = {
  dining: number;
  groceries: number;
  online_shopping: number;
  travel: number;
  fuel: number;
  other: number;
};

export type ProfileLine = { category: string; channel: string; monthly: number; yearly: number };

/** F12: yearly spending by category, from the questionnaire or from recorded spends scaled to a year. */
export type SpendProfile = {
  source: "questionnaire" | "spends" | "none";
  months_covered: number;
  lines: ProfileLine[];
  yearly_total: number;
  questionnaire: Questionnaire | null;
};

export type CardRef = { slug: string; name: string; issuer: string };

/** F12: one card's net yearly value for the profile. gain_over_best_held is null when no wallet card is valued. */
export type AdvisorOption = {
  rank: number;
  card: CardRef;
  held: boolean;
  rewards: number;
  annual_fee: number;
  fee_waived: boolean;
  net: number;
  gain_over_best_held: number | null;
};

export type Advice = {
  profile: SpendProfile;
  cards: AdvisorOption[];
  best_held: string | null;
  best_held_net: number | null;
  summary: string | null;
  notes: string[];
  message: string | null;
};

export type VerdictChoice = {
  kind: "keep" | "downgrade" | "cancel";
  card: CardRef | null;
  rewards: number;
  fee: number;
  fee_waived: boolean;
  net: number;
  detail: string;
};

/** F12: keep, downgrade or cancel a wallet card. Choices are null when there is no spending profile yet. */
export type Verdict = {
  wallet_card_id: number;
  card: CardRef;
  verdict: "keep" | "downgrade" | "cancel" | null;
  keep: VerdictChoice | null;
  downgrade: VerdictChoice | null;
  cancel: VerdictChoice | null;
  share: Record<string, number>;
  reason: string | null;
  sources: { rule_key: string; quote: string; url: string; fetched_at: string }[];
  anniversary: string | null;
  disclaimer: string;
  message: string | null;
};

// F7: statements. Every figure in a report comes from core's engine, the gaps too.
export type StatementCard = { wallet_card_id: number; slug: string; name: string; issuer: string };

export type StatementSummary = {
  id: number;
  card: StatementCard;
  status: "parsing" | "ready" | "failed";
  layout: string | null;
  needs_check: boolean;
  period_start: string | null;
  period_end: string | null;
  transactions: number;
  error: string | null;
  file_deleted: boolean;
  created_at: string;
};

export type StatementTxn = {
  id: number;
  line: number;
  date: string;
  description: string;
  merchant: string | null;
  amount: number;
  kind: "debit" | "credit";
  category: string | null;
  category_source: "dictionary" | "admin" | "llm" | "unknown" | "user";
  international: boolean;
};

export type StatementDetail = { statement: StatementSummary; transactions: StatementTxn[] };

export type StatementReport = {
  statement_id: number;
  card: StatementCard;
  spent: number | null;
  earned: number | null;
  best_possible: number | null;
  gap: number | null;
  summary: string | null;
  categories: { category: string; spent: number; earned: number; best: number; gap: number; best_card: string }[];
  cards: { wallet_card_id: number; name: string; total: number }[];
  lines: { txn_id: number; earned: number; best: number; best_card: string }[];
  notes: string[];
  message: string | null;
};

// Devaluation radar (F9).
export type ChangeType =
  | "earn_rate"
  | "cap"
  | "exclusion"
  | "fee"
  | "milestone"
  | "redemption"
  | "cosmetic"
  | "unclassified";

export type TermChange = {
  id: number;
  card_id: number;
  card_slug: string;
  card_name: string;
  section: string | null;
  old_text: string | null;
  new_text: string | null;
  change_type: ChangeType;
  summary: string | null;
  model: string | null;
  status: "open" | "closed" | "published";
  closed_by: string | null;
  rule_set_id: number | null;
  created_at: string;
};

export type RuleChange = {
  rule_key: string;
  change: "added" | "removed" | "changed";
  old_quote: string | null;
  new_quote: string | null;
};

export type TermsVersion = {
  version: number;
  published_at: string;
  current: boolean;
  change_types: ChangeType[];
  summaries: string[];
  rules: RuleChange[];
};

export type TermsHistory = {
  slug: string;
  name: string;
  issuer: string;
  versions: TermsVersion[];
};

// Beta guard rails (R1).
export type FeedbackItem = {
  id: number;
  user_id: number | null;
  user_email: string | null;
  page: string;
  message: string;
  status: "open" | "closed";
  closed_by: string | null;
  created_at: string;
};

export type Invite = { email: string; invited_by: string; note: string | null; created_at: string };

export type InviteList = { invite_only: boolean; invites: Invite[] };

// F6 chat
export type ChatCitation = {
  n: number;
  key: string;
  card: string | null;
  quote: string;
  url: string;
  fetched_at: string | null;
};

export type ChatOutcome = "grounded" | "regenerated" | "template" | "declined" | "limited" | "error";

export type ChatMessage = {
  id: number;
  role: "user" | "assistant";
  text: string;
  citations: ChatCitation[];
  outcome: ChatOutcome | null;
  created_at: string;
};

export type ChatThread = { id: number; title: string; messages: ChatMessage[] };

export type ChatConversation = { id: number; title: string; created_at: string; updated_at: string };

export type ChatStatus = { mode: "chat" | "form"; reason: string | null; daily_quota: number; remaining_today: number };
