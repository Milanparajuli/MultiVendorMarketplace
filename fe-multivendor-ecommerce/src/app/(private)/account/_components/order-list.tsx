"use client";

import { ChevronRight, Package } from "lucide-react";
import Link from "next/link";
import { EmptyState } from "@/components/shared/empty-state";
import { ORDER_STATUS, PAYMENT_STATUS } from "@/components/shared/order-status";
import { ProductThumb } from "@/components/shared/product-thumb";
import { StatusBadge } from "@/components/shared/status-badge";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { privateRoutePath, publicRoutePath } from "@/config/route-paths";
import { formatCurrency, formatDate } from "@/lib/utils";
import { useMyOrders } from "../_service/customer-order.query";

export function OrderList({ size = 20, more = true }: { size?: number; more?: boolean }) {
  const orders = useMyOrders(size);
  const rows = orders.data?.pages.flatMap((p) => p.content) ?? [];
  if (orders.isLoading) return <Skeleton className="h-40 rounded-2xl" />;
  if (rows.length === 0) return <EmptyState icon={Package} title="No orders yet" action={<Button asChild><Link href={publicRoutePath.products}>Start shopping</Link></Button>} />;
  return (
    <div className="flex flex-col gap-4">
      <ul className="divide-y overflow-hidden rounded-2xl border bg-card shadow-sm">
        {rows.map((o) => (
          <li key={o.id}>
            <Link href={privateRoutePath.account.order(o.id)} className="flex items-center gap-3 p-4 transition-colors hover:bg-muted/50">
              <ProductThumb src={o.imageUrl} alt="" className="size-14 shrink-0" />
              <div className="min-w-0 flex-1">
                <p className="font-medium">{o.orderNumber}</p>
                <p className="text-xs text-muted-foreground">{formatDate(o.placedAt)} · {o.itemCount} item{o.itemCount === 1 ? "" : "s"}{o.storeCount > 1 ? ` from ${o.storeCount} stores` : ""}</p>
                <div className="mt-1.5 flex flex-wrap gap-1">
                  <StatusBadge value={o.status} map={ORDER_STATUS} />
                  <StatusBadge value={o.paymentStatus} map={PAYMENT_STATUS} />
                </div>
              </div>
              <p className="text-sm font-medium tabular-nums">{formatCurrency(o.totalPayable)}</p>
              <ChevronRight className="size-4 text-muted-foreground" />
            </Link>
          </li>
        ))}
      </ul>
      {more && orders.hasNextPage && <Button variant="outline" className="self-center" disabled={orders.isFetchingNextPage} onClick={() => void orders.fetchNextPage()}>Older orders</Button>}
    </div>
  );
}
