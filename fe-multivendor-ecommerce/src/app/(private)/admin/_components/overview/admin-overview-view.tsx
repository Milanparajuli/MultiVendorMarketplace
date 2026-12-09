"use client";

import { ReceiptText, ShieldCheck, ShoppingBag, Store } from "lucide-react";
import Link from "next/link";
import { BentoCard } from "@/components/bento/bento-card";
import { BentoGrid } from "@/components/bento/bento-grid";
import { PageHeader } from "@/components/layout/page-header";
import { EmptyState } from "@/components/shared/empty-state";
import { ORDER_STATUS, PAYMENT_STATUS } from "@/components/shared/order-status";
import { StatCard } from "@/components/shared/stat-card";
import { StatusBadge } from "@/components/shared/status-badge";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { privateRoutePath } from "@/config/route-paths";
import { hasAnyRole } from "@/lib/auth/session-user";
import { useCurrentTenant } from "@/lib/site/use-current-tenant";
import { formatCurrency, formatDateTime, formatNumber } from "@/lib/utils";
import { useAuth } from "@/providers/auth-context";
import { useOrdersToday, useProductsWaiting, useRecentOrders, useStoresWaiting, useTransfersWaiting } from "../../_service/admin-overview.query";

const a = privateRoutePath.admin;
const LIMIT_LABEL: Record<string, string> = { MAX_VENDORS: "Stores", MAX_PRODUCTS: "Products", ORDERS_PER_MONTH: "Orders a month" };

function Tile({ href, children }: { href: string; children: React.ReactNode }) {
  return <Link href={href} className="rounded-2xl transition-shadow hover:shadow-md focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none md:col-span-3 lg:col-span-3">{children}</Link>;
}

export function AdminOverviewView() {
  const { user } = useAuth();
  const tenant = useCurrentTenant();
  const moderates = hasAnyRole(user, "ADMIN", "MODERATOR");
  const finance = hasAnyRole(user, "ADMIN", "FINANCE");
  const staff = Boolean(user);
  const stores = useStoresWaiting(staff);
  const products = useProductsWaiting(moderates);
  const transfers = useTransfersWaiting(finance);
  const today = useOrdersToday(staff);
  const recent = useRecentOrders(staff);

  return (
    <>
      <PageHeader title={tenant.data?.name ?? "Overview"} description="What needs you today, and how the marketplace is doing." />
      <BentoGrid>
        <Tile href={a.orders}><StatCard title="Orders today" value={formatNumber(today.data ?? 0)} icon={ShoppingBag} isLoading={today.isLoading} /></Tile>
        <Tile href={a.stores}><StatCard title="Stores to review" value={formatNumber(stores.data ?? 0)} hint="Applications waiting" icon={Store} isLoading={stores.isLoading} /></Tile>
        {moderates && <Tile href={a.products}><StatCard title="Products to review" value={formatNumber(products.data ?? 0)} icon={ShieldCheck} isLoading={products.isLoading} /></Tile>}
        {finance && (
          <Tile href={a.manualPayments}>
            <StatCard title="Payments to check" value={transfers.data ? `${transfers.data.count}${transfers.data.more ? "+" : ""}` : "0"} hint="Transfers, QR and cash" icon={ReceiptText} isLoading={transfers.isLoading} />
          </Tile>
        )}

        <BentoCard title="Latest orders" colSpan={8} rowSpan={2} action={<Button variant="link" size="sm" asChild><Link href={a.orders}>All orders</Link></Button>}>
          {recent.isLoading ? <Skeleton className="h-48" /> : !recent.data?.length ? (
            <EmptyState icon={ShoppingBag} title="No orders yet" description="Orders appear here as soon as customers check out." className="py-6" />
          ) : (
            <ul className="divide-y">
              {recent.data.map((o) => (
                <li key={o.id}>
                  <Link href={a.order(o.id)} className="flex flex-wrap items-center justify-between gap-2 py-2.5 text-sm hover:text-primary">
                    <span className="font-medium">{o.orderNumber}</span>
                    <span className="flex items-center gap-2">
                      <StatusBadge value={o.status} map={ORDER_STATUS} />
                      <StatusBadge value={o.paymentStatus} map={PAYMENT_STATUS} />
                    </span>
                    <span className="tabular-nums">{formatCurrency(o.totalPayable)}</span>
                    <span className="text-xs text-muted-foreground">{formatDateTime(o.placedAt)}</span>
                  </Link>
                </li>
              ))}
            </ul>
          )}
        </BentoCard>

        <BentoCard title="Your plan" description="Limits set by the platform" colSpan={4} rowSpan={2}>
          {tenant.isLoading ? <Skeleton className="h-32" /> : (
            <dl className="divide-y">
              {Object.entries(LIMIT_LABEL).map(([key, label]) => (
                <div key={key} className="flex justify-between py-2 text-sm">
                  <dt className="text-muted-foreground">{label}</dt>
                  <dd className="font-medium">{tenant.data?.limits[key] === undefined ? "Unlimited" : formatNumber(tenant.data.limits[key])}</dd>
                </div>
              ))}
            </dl>
          )}
        </BentoCard>
      </BentoGrid>
    </>
  );
}
