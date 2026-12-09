import { Boxes, CalendarClock, LayoutDashboard, Store } from "lucide-react";
import type { NavGroup } from "@/components/layout/nav-types";
import { privateRoutePath } from "@/config/route-paths";

const p = privateRoutePath.platform;

export const PLATFORM_NAV: NavGroup[] = [
  { label: "Platform", items: [{ title: "Overview", href: p.overview, icon: <LayoutDashboard />, exact: true }] },
  {
    label: "Manage",
    items: [
      { title: "Marketplaces", href: p.marketplaces, icon: <Store /> },
      { title: "Plans", href: p.plans, icon: <Boxes /> },
      { title: "Background jobs", href: p.jobs, icon: <CalendarClock /> },
    ],
  },
];
