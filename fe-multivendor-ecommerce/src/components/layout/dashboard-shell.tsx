import { cookies } from "next/headers";
import { SidebarInset, SidebarProvider } from "@/components/ui/sidebar";
import { AppHeader } from "./app-header";
import { AppSidebar } from "./app-sidebar";
import type { NavBrand, NavGroup } from "./nav-types";

interface DashboardShellProps {
  brand: NavBrand;
  groups: NavGroup[];
  homeHref: string;
  securityHref?: string;
  headerItems?: React.ReactNode;
  children: React.ReactNode;
}

/** Sidebar, header and the page area shared by the platform console, the marketplace admin and the seller area. */
export async function DashboardShell({ brand, groups, homeHref, securityHref, headerItems, children }: DashboardShellProps) {
  // The sidebar remembers whether it was collapsed in a cookie of its own.
  const open = (await cookies()).get("sidebar_state")?.value !== "false";
  return (
    <SidebarProvider defaultOpen={open}>
      <AppSidebar brand={brand} groups={groups} homeHref={homeHref} />
      <SidebarInset className="bg-muted/40">
        <AppHeader securityHref={securityHref}>{headerItems}</AppHeader>
        <main className="flex flex-1 flex-col gap-4 p-4 md:gap-6 md:p-6">{children}</main>
      </SidebarInset>
    </SidebarProvider>
  );
}
