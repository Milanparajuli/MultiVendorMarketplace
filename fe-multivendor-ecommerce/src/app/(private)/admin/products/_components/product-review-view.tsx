"use client";

import { ArrowLeft, Check, Trash2, X } from "lucide-react";
import Link from "next/link";
import { BentoCard } from "@/components/bento/bento-card";
import { BentoGrid } from "@/components/bento/bento-grid";
import { PageHeader } from "@/components/layout/page-header";
import { ErrorState } from "@/components/shared/error-state";
import { PageSkeleton } from "@/components/shared/page-skeleton";
import { PRODUCT_STATUS } from "@/components/shared/product-status";
import { ProductThumb } from "@/components/shared/product-thumb";
import { ReasonDialog } from "@/components/shared/reason-dialog";
import { StatusBadge } from "@/components/shared/status-badge";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { privateRoutePath } from "@/config/route-paths";
import { formatCurrency, formatDateTime } from "@/lib/utils";
import { useCategories, useStore } from "../../_service/admin-shared.query";
import { useModerate, useProduct } from "../_service/product.query";

export function ProductReviewView({ productId }: { productId: string }) {
  const product = useProduct(productId);
  const store = useStore(product.data?.vendorId);
  const categories = useCategories();
  const moderate = useModerate(productId);

  if (product.isLoading) return <PageSkeleton />;
  if (!product.data) return <ErrorState onRetry={() => void product.refetch()} />;
  const p = product.data;
  const category = categories.data?.find((c) => c.id === p.categoryId);
  const pending = p.status === "PENDING_APPROVAL";
  const live = p.status === "ACTIVE" || p.status === "HIDDEN";

  return (
    <>
      <Button variant="ghost" size="sm" className="-ml-2 self-start" asChild>
        <Link href={privateRoutePath.admin.products}><ArrowLeft /> Product review</Link>
      </Button>
      <PageHeader
        title={p.title}
        description={[store.data?.businessName, category?.label].filter(Boolean).join(" · ")}
        actions={
          <>
            <StatusBadge value={p.status} map={PRODUCT_STATUS} className="h-7 px-3" />
            {pending && (
              <>
                <ReasonDialog
                  trigger={<Button variant="outline" size="sm"><X /> Reject</Button>}
                  title="Reject this product?"
                  description="The store sees your reason, can fix the listing and submit it again."
                  confirmLabel="Reject"
                  destructive
                  label="What needs to change"
                  placeholder="Shown to the store"
                  isPending={moderate.isPending}
                  onSubmit={(reason) => moderate.mutateAsync({ action: "reject", reason })}
                />
                <Button size="sm" disabled={moderate.isPending} onClick={() => moderate.mutate({ action: "approve" })}><Check /> Approve</Button>
              </>
            )}
            {live && (
              <ReasonDialog
                trigger={<Button variant="destructive" size="sm"><Trash2 /> Remove</Button>}
                title="Take this product down?"
                description="It disappears from the marketplace for breaking the rules. The store sees your reason."
                confirmLabel="Remove"
                destructive
                label="Which rule it breaks"
                placeholder="Shown to the store"
                isPending={moderate.isPending}
                onSubmit={(reason) => moderate.mutateAsync({ action: "remove", reason })}
              />
            )}
          </>
        }
      />
      {p.rejectionReason && (p.status === "REJECTED" || p.status === "REMOVED") && (
        <p className="rounded-xl border border-destructive/30 bg-destructive/5 px-4 py-3 text-sm"><span className="font-medium">Reason: </span>{p.rejectionReason}</p>
      )}
      <BentoGrid>
        <BentoCard title="Pictures" colSpan={8}>
          {p.images.length === 0 ? <p className="text-sm text-muted-foreground">No pictures.</p> : (
            <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
              {p.images.map((src, i) => <ProductThumb key={src} src={src} alt={`${p.title}, picture ${i + 1}`} className="aspect-square w-full" />)}
            </div>
          )}
        </BentoCard>
        <BentoCard title="Store" colSpan={4}>
          {store.data ? (
            <dl className="space-y-2 text-sm">
              <div><dt className="text-muted-foreground">Name</dt><dd className="font-medium">{store.data.businessName}</dd></div>
              <div><dt className="text-muted-foreground">Contact</dt><dd>{store.data.contactEmail}</dd></div>
              <Button variant="link" size="sm" className="h-auto p-0" asChild><Link href={privateRoutePath.admin.store(store.data.id)}>Open store</Link></Button>
            </dl>
          ) : <p className="text-sm text-muted-foreground">Loading…</p>}
        </BentoCard>
        <BentoCard title="Description" colSpan={8}>
          {/* Plain text from the store: rendered as text, never as HTML. */}
          <p className="text-sm whitespace-pre-line">{p.description}</p>
          {p.specifications.length > 0 && (
            <dl className="mt-4 grid gap-x-6 gap-y-2 text-sm sm:grid-cols-2">
              {p.specifications.map((s) => (
                <div key={s.name} className="flex justify-between gap-2 border-b py-1"><dt className="text-muted-foreground">{s.name}</dt><dd>{s.value}</dd></div>
              ))}
            </dl>
          )}
        </BentoCard>
        <BentoCard title="Variants" colSpan={4}>
          <ul className="divide-y text-sm">
            {p.variants.map((v) => (
              <li key={v.id} className="flex items-center justify-between gap-2 py-2">
                <span className="min-w-0">
                  <span className="block truncate">{v.name}</span>
                  <span className="block text-xs text-muted-foreground">{v.sku}{v.active ? "" : " · off"}</span>
                </span>
                <span className="tabular-nums">{formatCurrency(v.price)}</span>
              </li>
            ))}
          </ul>
        </BentoCard>
        <BentoCard title="History" colSpan={12}>
          <ol className="space-y-2 text-sm">
            {[...p.history].reverse().map((h, i) => (
              <li key={`${h.at}-${i}`} className="flex flex-wrap items-center gap-2">
                <span className="text-xs text-muted-foreground">{formatDateTime(h.at)}</span>
                <Badge variant="outline" className="rounded-full font-normal">{PRODUCT_STATUS[h.to]?.label ?? h.to}</Badge>
                {h.reason && <span className="text-muted-foreground">{h.reason}</span>}
              </li>
            ))}
          </ol>
        </BentoCard>
      </BentoGrid>
    </>
  );
}
