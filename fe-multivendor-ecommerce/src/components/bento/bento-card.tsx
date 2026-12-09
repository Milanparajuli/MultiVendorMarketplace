import { cn } from "@/lib/utils";

const COL_SPAN = {
  3: "md:col-span-3 lg:col-span-3",
  4: "md:col-span-3 lg:col-span-4",
  6: "md:col-span-6 lg:col-span-6",
  8: "md:col-span-6 lg:col-span-8",
  12: "md:col-span-6 lg:col-span-12",
} as const;

const ROW_SPAN = { 1: "row-span-1", 2: "md:row-span-2", 3: "md:row-span-3" } as const;

interface BentoCardProps {
  title?: string;
  description?: string;
  action?: React.ReactNode;
  colSpan?: keyof typeof COL_SPAN;
  rowSpan?: keyof typeof ROW_SPAN;
  className?: string;
  children: React.ReactNode;
}

export function BentoCard({ title, description, action, colSpan = 4, rowSpan = 1, className, children }: BentoCardProps) {
  return (
    <section className={cn("flex min-w-0 flex-col gap-4 rounded-2xl border bg-card p-5 shadow-sm", COL_SPAN[colSpan], ROW_SPAN[rowSpan], className)}>
      {(title || action) && (
        <header className="flex items-start justify-between gap-2">
          <div className="space-y-0.5">
            {title && <h2 className="text-sm font-medium text-muted-foreground">{title}</h2>}
            {description && <p className="text-xs text-muted-foreground">{description}</p>}
          </div>
          {action}
        </header>
      )}
      <div className="min-h-0 flex-1">{children}</div>
    </section>
  );
}
