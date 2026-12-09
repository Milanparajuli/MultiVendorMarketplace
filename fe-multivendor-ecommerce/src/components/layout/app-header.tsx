import { Separator } from "@/components/ui/separator";
import { SidebarTrigger } from "@/components/ui/sidebar";
import { ThemeToggle } from "./theme-toggle";
import { UserMenu } from "./user-menu";

/** Top bar of every dashboard: sidebar toggle, the area's own items (e.g. notifications), theme and account. */
export function AppHeader({ children, securityHref }: { children?: React.ReactNode; securityHref?: string }) {
  return (
    <header className="sticky top-0 z-20 flex h-14 shrink-0 items-center gap-2 border-b bg-background/80 px-4 backdrop-blur md:px-6">
      <SidebarTrigger className="-ml-1" />
      <Separator orientation="vertical" className="mr-1 data-[orientation=vertical]:h-4" />
      <div className="flex flex-1 items-center gap-2">{children}</div>
      <ThemeToggle />
      <UserMenu securityHref={securityHref} />
    </header>
  );
}
