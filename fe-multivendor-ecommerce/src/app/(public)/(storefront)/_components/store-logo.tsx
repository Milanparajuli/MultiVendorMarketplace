import { cn } from "@/lib/utils";

/** A store's logo from its own https address, or its initial. */
export function StoreLogo({ name, src, className }: { name: string; src: string | null; className?: string }) {
  if (src) {
    // eslint-disable-next-line @next/next/no-img-element -- stores host their own logos on arbitrary hosts
    return <img src={src} alt="" referrerPolicy="no-referrer" className={cn("rounded-2xl border bg-background object-cover", className)} />;
  }
  return (
    <span className={cn("flex items-center justify-center rounded-2xl bg-primary/10 text-lg font-semibold text-primary", className)}>
      {name.trim()[0]?.toUpperCase() ?? "?"}
    </span>
  );
}
