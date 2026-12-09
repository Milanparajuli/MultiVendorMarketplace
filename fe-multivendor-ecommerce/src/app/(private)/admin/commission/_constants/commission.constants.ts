import type { StatusStyle } from "@/components/shared/status-badge";
import type { RuleScope, RuleState } from "../_schema/commission.schema";

export const RULE_STATE: Record<RuleState, StatusStyle> = {
  ACTIVE: { label: "In force", tone: "success" },
  UPCOMING: { label: "Upcoming", tone: "info" },
  ENDED: { label: "Ended", tone: "neutral" },
};

/**
 * Most specific first. At checkout the rule in force that names the store wins, then one that names the category,
 * then a marketplace-wide one; any rule beats the category's own rate (catalog-service ProductQueryMapper).
 */
export const SCOPE_OPTIONS: { value: RuleScope; label: string; help: string }[] = [
  { value: "STORE_CATEGORY", label: "One store in one category", help: "The most specific: beats every other rule." },
  { value: "STORE", label: "One store", help: "Everything that store sells." },
  { value: "CATEGORY", label: "One category", help: "Every store's sales in exactly this category (not its sub-categories)." },
  { value: "MARKETPLACE", label: "Whole marketplace", help: "Every sale no more specific rule covers. It takes the place of the category rates." },
];
