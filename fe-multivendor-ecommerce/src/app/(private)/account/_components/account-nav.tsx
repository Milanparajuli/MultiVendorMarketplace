"use client";

import { Bell, Heart, LayoutDashboard, MapPin, Package, ShieldCheck, Undo2 } from "lucide-react";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { privateRoutePath } from "@/config/route-paths";
import { cn } from "@/lib/utils";

const a = privateRoutePath.account;
const ITEMS = [
  { href: a.overview, label: "Overview", icon: LayoutDashboard, exact: true },
  { href: a.orders, label: "Orders", icon: Package },
  { href: a.returns, label: "Returns", icon: Undo2 },
  { href: a.wishlist, label: "Wishlist", icon: Heart },
  { href: a.addresses, label: "Addresses", icon: MapPin },
  { href: a.notifications, label: "Notifications", icon: Bell },
  { href: a.security, label: "Account and security", icon: ShieldCheck },
];

export function AccountNav() {
  const pathname = usePathname();
  return (
    <nav aria-label="Your account" className="flex gap-1 overflow-x-auto md:flex-col">
      {ITEMS.map(({ href, label, icon: Icon, exact }) => {
        const active = exact ? pathname === href : pathname === href || pathname.startsWith(`${href}/`);
        return (
          <Link key={href} href={href} aria-current={active ? "page" : undefined}
            className={cn("flex shrink-0 items-center gap-2 rounded-lg px-3 py-2 text-sm text-muted-foreground transition-colors hover:bg-muted hover:text-foreground", active && "bg-background font-medium text-foreground shadow-sm")}>
            <Icon className="size-4" /> {label}
          </Link>
        );
      })}
    </nav>
  );
}
