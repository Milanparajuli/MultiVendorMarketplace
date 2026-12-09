"use client";

import { Star } from "lucide-react";
import { useState } from "react";
import { cn } from "@/lib/utils";

/** A rating shown as five stars, filled to the nearest half. */
export function Stars({ value, className }: { value: number; className?: string }) {
  return (
    <span className={cn("inline-flex items-center gap-0.5 text-amber-500", className)} role="img" aria-label={`${value.toFixed(1)} out of 5 stars`}>
      {[1, 2, 3, 4, 5].map((i) => {
        const fill = Math.max(0, Math.min(1, Math.round((value - i + 1) * 2) / 2));
        return (
          <span key={i} className="relative inline-flex size-[1em]">
            <Star className="absolute size-full text-muted-foreground/30" fill="currentColor" strokeWidth={0} />
            {fill > 0 && (
              <span className="absolute inset-0 overflow-hidden" style={{ width: `${fill * 100}%` }}>
                <Star className="size-[1em]" fill="currentColor" strokeWidth={0} />
              </span>
            )}
          </span>
        );
      })}
    </span>
  );
}

/** "4.5 ★ (12)": nothing before the first review. */
export function RatingBadge({ average, count, className }: { average: number | null; count: number; className?: string }) {
  if (!count || average == null) return null;
  return (
    <span className={cn("inline-flex items-center gap-1 text-xs text-muted-foreground", className)}>
      <Stars value={average} className="text-[0.85rem]" />
      <span className="tabular-nums">{average.toFixed(1)} ({count})</span>
    </span>
  );
}

const WORDS = ["", "Poor", "Fair", "Good", "Very good", "Excellent"];

/** Pick 1 to 5 stars with mouse, touch or arrow keys. */
export function StarInput({ value, onChange, invalid }: { value: number; onChange: (v: number) => void; invalid?: boolean }) {
  const [hover, setHover] = useState(0);
  const shown = hover || value;
  return (
    <div className="flex items-center gap-3">
      <div role="radiogroup" aria-label="Rating" aria-invalid={invalid} className="flex text-2xl text-amber-500" onMouseLeave={() => setHover(0)}>
        {[1, 2, 3, 4, 5].map((i) => (
          <button key={i} type="button" role="radio" aria-checked={value === i} aria-label={`${i} star${i > 1 ? "s" : ""}, ${WORDS[i]}`}
            tabIndex={value === i || (value === 0 && i === 1) ? 0 : -1}
            onMouseEnter={() => setHover(i)} onClick={() => onChange(i)}
            onKeyDown={(e) => {
              if (e.key === "ArrowRight" || e.key === "ArrowUp") { e.preventDefault(); onChange(Math.min(5, (value || 0) + 1)); }
              if (e.key === "ArrowLeft" || e.key === "ArrowDown") { e.preventDefault(); onChange(Math.max(1, (value || 2) - 1)); }
            }}
            className="rounded p-0.5 focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none">
            <Star className={cn("size-7", i <= shown ? "" : "text-muted-foreground/40")} fill="currentColor" strokeWidth={0} />
          </button>
        ))}
      </div>
      <span className="text-sm text-muted-foreground">{WORDS[shown]}</span>
    </div>
  );
}
