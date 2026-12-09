import Link from "next/link";
import { Button } from "@/components/ui/button";
import { publicRoutePath } from "@/config/route-paths";

export default function NotFound() {
  return (
    <main className="flex min-h-svh flex-col items-center justify-center gap-4 bg-muted/40 p-6 text-center">
      <p className="text-sm font-medium text-primary">404</p>
      <h1 className="text-2xl font-semibold tracking-tight">We could not find that page</h1>
      <p className="max-w-sm text-sm text-muted-foreground">It may have been moved or removed, or the address has a typo.</p>
      <Button asChild>
        <Link href={publicRoutePath.home}>Go to the home page</Link>
      </Button>
    </main>
  );
}
