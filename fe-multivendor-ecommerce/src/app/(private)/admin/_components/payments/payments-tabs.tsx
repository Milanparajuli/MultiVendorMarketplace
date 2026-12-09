"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { privateRoutePath } from "@/config/route-paths";
import { hasAnyRole } from "@/lib/auth/session-user";
import { cn } from "@/lib/utils";
import { useAuth } from "@/providers/auth-context";

const r = privateRoutePath.admin;

/** Switches between the three payment pages; settings are ADMIN only. */
export function PaymentsTabs() {
  const pathname = usePathname();
  const { user } = useAuth();
  const tabs = [
    { href: r.payments, label: "Online" },
    { href: r.manualPayments, label: "Transfers and cash" },
    ...(hasAnyRole(user, "ADMIN") ? [{ href: r.paymentSettings, label: "Settings" }] : []),
  ];
  return (
    <nav className="inline-flex w-fit rounded-lg bg-muted p-1 text-sm" aria-label="Payments">
      {tabs.map((t) => (
        <Link key={t.href} href={t.href} aria-current={pathname === t.href ? "page" : undefined}
          className={cn("rounded-md px-3 py-1.5 text-muted-foreground transition-colors", pathname === t.href && "bg-background font-medium text-foreground shadow-sm")}>
          {t.label}
        </Link>
      ))}
    </nav>
  );
}
