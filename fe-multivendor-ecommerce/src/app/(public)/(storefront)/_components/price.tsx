import { formatCurrency } from "@/lib/utils";

export function PriceRange({ min, max, className }: { min: number; max: number; className?: string }) {
  return <span className={className}>{min === max ? formatCurrency(min) : `${formatCurrency(min)} – ${formatCurrency(max)}`}</span>;
}
