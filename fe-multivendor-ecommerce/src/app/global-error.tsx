"use client";

import "./globals.css";

/** Replaces the whole document when the root layout itself fails, so it cannot rely on providers. */
export default function GlobalError({ reset }: { error: Error & { digest?: string }; reset: () => void }) {
  return (
    <html lang="en">
      <body className="flex min-h-svh flex-col items-center justify-center gap-4 bg-background p-6 text-center font-sans text-foreground">
        <h1 className="text-xl font-semibold">Something went wrong</h1>
        <p className="max-w-sm text-sm text-muted-foreground">The page failed to load. Reloading usually fixes it.</p>
        <button type="button" onClick={() => { reset(); window.location.reload(); }} className="rounded-lg bg-primary px-4 py-2 text-sm font-medium text-primary-foreground">
          Reload
        </button>
      </body>
    </html>
  );
}
