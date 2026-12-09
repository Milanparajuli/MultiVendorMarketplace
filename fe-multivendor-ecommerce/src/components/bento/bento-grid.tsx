import { cn } from "@/lib/utils";

export function BentoGrid({ children, className }: { children: React.ReactNode; className?: string }) {
  return (
    <div className={cn("grid auto-rows-[minmax(140px,auto)] grid-cols-1 gap-4 md:grid-cols-6 md:gap-6 lg:grid-cols-12", className)}>
      {children}
    </div>
  );
}
