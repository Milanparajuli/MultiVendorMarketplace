"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { ArrowLeft, Eye, EyeOff, Pencil, Plus, Send, Trash2 } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { PageHeader } from "@/components/layout/page-header";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { ErrorState } from "@/components/shared/error-state";
import { PageSkeleton } from "@/components/shared/page-skeleton";
import { PRODUCT_STATUS } from "@/components/shared/product-status";
import { StatusBadge } from "@/components/shared/status-badge";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { FieldGroup } from "@/components/ui/field";
import { privateRoutePath, publicRoutePath } from "@/config/route-paths";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import { formatCurrency, formatDateTime } from "@/lib/utils";
import { type ContentForm, contentDefaults, contentSchema, type Product, toContent, type Variant } from "../_schema/product.schema";
import { sellerProductAPI } from "../_service/product.api";
import { useProductAction, useSellerProduct } from "../_service/product.query";
import { ContentFields } from "./content-fields";
import { PriceDialog } from "./price-dialog";
import { VariantDialog } from "./variant-dialog";

const APPROVED = ["ACTIVE", "HIDDEN"];

function ContentCard({ vendorId, product }: { vendorId: string; product: Product }) {
  const approved = APPROVED.includes(product.status);
  const update = useProductAction(vendorId, product.id, sellerProductAPI.update, (v: ContentForm) => ({ body: { content: toContent(v), version: product.version } }));
  const form = useForm<ContentForm>({ resolver: zodResolver(contentSchema), values: contentDefaults(product) });
  const submit = form.handleSubmit((v) =>
    update.mutate(v, {
      onError: (e) => applyFieldErrors(e, form.setError, ["categoryId", "title", "description"], "content."),
    }),
  );
  return (
    <form onSubmit={submit} noValidate className="grid gap-6 rounded-2xl border bg-card p-5 shadow-sm md:p-6">
      <FieldGroup><ContentFields control={form.control} /></FieldGroup>
      <div className="flex flex-wrap items-center justify-end gap-3">
        {approved && form.formState.isDirty && <p className="text-sm text-muted-foreground">Saving sends it back to review: it is off sale until approved again.</p>}
        <Button type="submit" disabled={update.isPending || !form.formState.isDirty}>{update.isPending ? "Saving…" : "Save changes"}</Button>
      </div>
    </form>
  );
}

function SimpleItemCard({ vendorId, product }: { vendorId: string; product: Product }) {
  const [editing, setEditing] = useState(false);
  return (
    <section className="space-y-3 rounded-2xl border bg-card p-5 shadow-sm">
      <header className="flex items-center justify-between">
        <h2 className="font-medium">Single item</h2>
        {product.status !== "REMOVED" && <Button size="sm" variant="outline" onClick={() => setEditing(true)}><Pencil /> Price</Button>}
      </header>
      <div className="flex items-center gap-3">
        <p className="min-w-0 flex-1 font-mono text-xs text-muted-foreground">{product.sku}</p>
        <span className="text-sm tabular-nums">{product.price == null ? "—" : formatCurrency(product.price)}</span>
      </div>
      <p className="text-xs text-muted-foreground">Sold without variants. Add stock for it on the Stock page.</p>
      {editing && <PriceDialog vendorId={vendorId} product={product} onClose={() => setEditing(false)} />}
    </section>
  );
}

function VariantsCard({ vendorId, product }: { vendorId: string; product: Product }) {
  const [editing, setEditing] = useState<Variant | "new" | null>(null);
  return (
    <section className="space-y-3 rounded-2xl border bg-card p-5 shadow-sm">
      <header className="flex items-center justify-between">
        <h2 className="font-medium">Variants</h2>
        {product.status !== "REMOVED" && <Button size="sm" variant="outline" onClick={() => setEditing("new")}><Plus /> Add</Button>}
      </header>
      <ul className="divide-y">
        {product.variants.map((v) => (
          <li key={v.id} className="flex items-center gap-3 py-2.5">
            <div className="min-w-0 flex-1">
              <p className="truncate text-sm font-medium">{v.name}</p>
              <p className="font-mono text-xs text-muted-foreground">{v.sku}</p>
            </div>
            {!v.active && <Badge variant="secondary">Not sold</Badge>}
            {v.active && !v.inStock && <Badge variant="outline">Out of stock</Badge>}
            <span className="text-sm tabular-nums">{formatCurrency(v.price)}</span>
            {product.status !== "REMOVED" && <Button variant="ghost" size="icon-sm" aria-label={`Change ${v.sku}`} onClick={() => setEditing(v)}><Pencil /></Button>}
          </li>
        ))}
      </ul>
      {editing && (
        <VariantDialog vendorId={vendorId} productId={product.id} variant={editing === "new" ? undefined : editing}
          approved={APPROVED.includes(product.status)} onClose={() => setEditing(null)} />
      )}
    </section>
  );
}

export function ProductDetailView({ vendorId, productId }: { vendorId: string; productId: string }) {
  const router = useRouter();
  const product = useSellerProduct(vendorId, productId);
  const submit = useProductAction(vendorId, productId, sellerProductAPI.submit);
  const hide = useProductAction(vendorId, productId, sellerProductAPI.hide);
  const show = useProductAction(vendorId, productId, sellerProductAPI.show);
  const remove = useProductAction(vendorId, productId, sellerProductAPI.remove);

  if (product.isLoading) return <PageSkeleton />;
  if (!product.data) return <ErrorState onRetry={() => void product.refetch()} />;
  const p = product.data;
  const canSubmit = p.status === "DRAFT" || p.status === "REJECTED";

  return (
    <>
      <Button variant="ghost" size="sm" className="-ml-2 self-start" asChild>
        <Link href={privateRoutePath.seller.products(vendorId)}><ArrowLeft /> Products</Link>
      </Button>
      <PageHeader
        title={p.title}
        description={p.publishedAt ? `On sale since ${formatDateTime(p.publishedAt)}` : p.submittedAt ? `Sent for review ${formatDateTime(p.submittedAt)}` : "Not sent for review yet"}
        actions={
          <>
            <StatusBadge value={p.status} map={PRODUCT_STATUS} className="h-7 px-3" />
            {p.status === "ACTIVE" && <Button variant="ghost" size="sm" asChild><Link href={publicRoutePath.product(p.slug)}>View in shop</Link></Button>}
            {canSubmit && <Button size="sm" disabled={submit.isPending} onClick={() => submit.mutate(undefined)}><Send /> Send for review</Button>}
            {p.status === "ACTIVE" && (
              <ConfirmDialog trigger={<Button size="sm" variant="outline"><EyeOff /> Take off sale</Button>} title="Take it off sale?"
                description="Shoppers stop seeing it. You can put it back without review." confirmLabel="Take off sale" onConfirm={() => hide.mutate(undefined)} />
            )}
            {p.status === "HIDDEN" && <Button size="sm" disabled={show.isPending} onClick={() => show.mutate(undefined)}><Eye /> Put back on sale</Button>}
            {p.status === "DRAFT" && !p.submittedAt && (
              <ConfirmDialog trigger={<Button size="sm" variant="ghost"><Trash2 /> Delete</Button>} title="Delete this draft?" description="It cannot be undone."
                confirmLabel="Delete" destructive onConfirm={() => remove.mutate(undefined, { onSuccess: () => router.replace(privateRoutePath.seller.products(vendorId)) })} />
            )}
          </>
        }
      />
      {p.rejectionReason && (p.status === "REJECTED" || p.status === "REMOVED") && (
        <p className="rounded-xl border border-destructive/40 bg-destructive/5 px-4 py-3 text-sm">
          <span className="font-medium">{p.status === "REMOVED" ? "Removed by the marketplace: " : "Not approved: "}</span>{p.rejectionReason}
        </p>
      )}
      <div className="grid gap-4 lg:grid-cols-[minmax(0,2fr)_minmax(0,1fr)] lg:gap-6">
        {p.status === "REMOVED" ? <p className="text-sm text-muted-foreground">A removed product cannot be changed.</p> : <ContentCard vendorId={vendorId} product={p} />}
        <div className="grid content-start gap-4">
          {p.hasVariants ? <VariantsCard vendorId={vendorId} product={p} /> : <SimpleItemCard vendorId={vendorId} product={p} />}
          <section className="rounded-2xl border bg-card p-5 shadow-sm">
            <h2 className="mb-2 text-sm font-medium text-muted-foreground">History</h2>
            <ol className="space-y-2 text-sm">
              {[...p.history].reverse().map((h, i) => (
                <li key={`${h.at}-${i}`}>
                  <p>{PRODUCT_STATUS[h.to]?.label ?? h.to}</p>
                  <p className="text-xs text-muted-foreground">{formatDateTime(h.at)}{h.reason ? ` · ${h.reason}` : ""}</p>
                </li>
              ))}
            </ol>
          </section>
        </div>
      </div>
    </>
  );
}
