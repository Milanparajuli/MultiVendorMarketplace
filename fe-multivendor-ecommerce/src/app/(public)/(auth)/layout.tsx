import { Store } from "lucide-react";
import { ThemeToggle } from "@/components/layout/theme-toggle";

/** Sign-in, registration and password reset: one centred card on a quiet background. */
export default function AuthLayout({ children }: { children: React.ReactNode }) {
  return (
    <main className="relative flex min-h-svh flex-col items-center justify-center gap-6 bg-muted/40 p-4 md:p-6">
      <div className="absolute top-4 right-4">
        <ThemeToggle />
      </div>
      <span className="flex size-11 items-center justify-center rounded-2xl bg-primary text-primary-foreground shadow-sm">
        <Store className="size-5" />
      </span>
      <div className="w-full max-w-md">{children}</div>
    </main>
  );
}
