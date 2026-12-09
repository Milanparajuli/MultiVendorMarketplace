import type { LucideIcon } from "lucide-react";

export interface NavItem {
  title: string;
  href: string;
  icon: LucideIcon;
  /** Active only on exactly this path (for an area's overview), not on its sub-pages. */
  exact?: boolean;
}

export interface NavGroup {
  label: string;
  items: NavItem[];
}

export interface NavBrand {
  name: string;
  subtitle: string;
}
