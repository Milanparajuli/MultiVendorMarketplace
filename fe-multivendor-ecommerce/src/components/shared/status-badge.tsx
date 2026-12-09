import { Badge } from "@/components/ui/badge";
import { cn } from "@/lib/utils";

export type StatusTone = "neutral" | "success" | "warning" | "danger" | "info";

const TONE_CLASSES: Record<StatusTone, string> = {
  neutral: "bg-muted text-muted-foreground",
  success: "bg-emerald-500/10 text-emerald-700 dark:text-emerald-400",
  warning: "bg-amber-500/10 text-amber-700 dark:text-amber-400",
  danger: "bg-destructive/10 text-destructive",
  info: "bg-primary/10 text-primary",
};

export interface StatusStyle {
  label: string;
  tone: StatusTone;
}

/** Pass a feature's status map (in its _constants) and a value; unknown values show as-is in neutral. */
export function StatusBadge({ value, map, className }: { value: string; map: Record<string, StatusStyle>; className?: string }) {
  const style = map[value] ?? { label: value, tone: "neutral" as const };
  return (
    <Badge variant="secondary" className={cn("rounded-full border-0 font-medium", TONE_CLASSES[style.tone], className)}>
      {style.label}
    </Badge>
  );
}
