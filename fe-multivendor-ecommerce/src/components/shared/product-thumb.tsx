import { ImageOff } from "lucide-react";
import { cn } from "@/lib/utils";

/**
 * A product picture from a store's own image address. A plain <img>: the addresses are arbitrary hosts, which
 * next/image would need listed in advance. referrerPolicy keeps this site's URLs out of those hosts' logs.
 */
export function ProductThumb({ src, alt, className }: { src: string | null | undefined; alt: string; className?: string }) {
  if (!src) {
    return (
      <span className={cn("flex items-center justify-center rounded-lg bg-muted text-muted-foreground", className)}>
        <ImageOff className="size-4" />
      </span>
    );
  }
  // eslint-disable-next-line @next/next/no-img-element
  return <img src={src} alt={alt} loading="lazy" referrerPolicy="no-referrer" className={cn("rounded-lg bg-muted object-cover", className)} />;
}
