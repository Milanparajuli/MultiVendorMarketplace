import { formatNumber } from "@/lib/utils";
import type { Plan } from "../../_schema/platform.schema";

/** One measure per plan: a ranked bar list (labels and values in text colours; the bar carries the magnitude). */
export function PlanDistribution({ plans }: { plans: Plan[] }) {
  const rows = [...plans].sort((a, b) => b.tenantCount - a.tenantCount);
  const max = Math.max(1, ...rows.map((p) => p.tenantCount));
  return (
    <ul className="grid gap-3" aria-label="Marketplaces on each plan">
      {rows.map((plan) => (
        <li key={plan.id} className="grid gap-1.5" title={`${plan.name}: ${plan.tenantCount} marketplace(s)`}>
          <div className="flex justify-between text-sm">
            <span>{plan.name}</span>
            <span className="tabular-nums text-muted-foreground">{formatNumber(plan.tenantCount)}</span>
          </div>
          <div className="h-2 rounded-full bg-muted">
            <div className="h-2 rounded-full bg-primary transition-[width]" style={{ width: `${(plan.tenantCount / max) * 100}%` }} />
          </div>
        </li>
      ))}
    </ul>
  );
}
