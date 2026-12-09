import type { LucideIcon } from "lucide-react";
import { Skeleton } from "@/components/ui/skeleton";

interface StatCardProps {
  title: string;
  value: React.ReactNode;
  hint?: string;
  icon: LucideIcon;
  isLoading?: boolean;
}

export function StatCard({ title, value, hint, icon: Icon, isLoading }: StatCardProps) {
  return (
    <div className="flex h-full flex-col justify-between gap-4 rounded-2xl border bg-card p-5 shadow-sm">
      <div className="flex items-center justify-between">
        <p className="text-sm font-medium text-muted-foreground">{title}</p>
        <span className="flex size-9 items-center justify-center rounded-xl bg-primary/10 text-primary">
          <Icon className="size-4" />
        </span>
      </div>
      <div className="space-y-1">
        {isLoading ? <Skeleton className="h-9 w-24" /> : <p className="text-3xl font-semibold tracking-tight">{value}</p>}
        {hint && <p className="text-xs text-muted-foreground">{hint}</p>}
      </div>
    </div>
  );
}
