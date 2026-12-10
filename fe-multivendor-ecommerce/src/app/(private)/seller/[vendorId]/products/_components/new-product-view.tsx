"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { ArrowLeft } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useForm } from "react-hook-form";
import { useMutation } from "@tanstack/react-query";
import { PageHeader } from "@/components/layout/page-header";
import { Button } from "@/components/ui/button";
import { FieldGroup } from "@/components/ui/field";
import { privateRoutePath } from "@/config/route-paths";
import { apiRequest } from "@/lib/api-request";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import { contentDefaults, type NewProductForm, newProductSchema, toContent } from "../_schema/product.schema";
import { sellerProductAPI } from "../_service/product.api";
import { useCreateProduct } from "../_service/product.query";
import { ContentFields } from "./content-fields";
import { SimpleItemFields } from "./simple-item-fields";
import { VariantsFields } from "./variants-fields";

export function NewProductView({ vendorId }: { vendorId: string }) {
  const router = useRouter();
  const create = useCreateProduct(vendorId);
  const submitNew = useMutation({ mutationFn: (productId: string) => apiRequest({ apiDetails: sellerProductAPI.submit, pathParams: { vendorId, productId } }) });
  const form = useForm<NewProductForm>({ resolver: zodResolver(newProductSchema), defaultValues: { ...contentDefaults(), kind: "variants", variants: [{ sku: "", name: "", price: "" }], simple: { sku: "", price: "" } } });
  const kind = form.watch("kind");
  const pick = (next: NewProductForm["kind"]) => {
    form.setValue("kind", next);
    // Hidden rows would otherwise still be validated.
    form.setValue("variants", next === "variants" ? [{ sku: "", name: "", price: "" }] : []);
    form.clearErrors();
  };
  const save = (andSubmit: boolean) =>
    form.handleSubmit((v) =>
      create.mutate(
        v.kind === "simple"
          ? { content: toContent(v), simple: { sku: v.simple.sku, price: Number(v.simple.price) } }
          : { content: toContent(v), variants: v.variants.map((x) => ({ ...x, price: Number(x.price) })) },
        {
          onSuccess: (res) => {
            const productId = res.data.id;
            const open = () => router.replace(privateRoutePath.seller.product(vendorId, productId));
            // If it is not ready for review (e.g. too few photos) the error says what is missing; it stays a draft.
            if (andSubmit) submitNew.mutate(productId, { onSettled: open });
            else open();
          },
          onError: (e) => applyFieldErrors(e, form.setError, ["categoryId", "title", "description", "simple.sku", "simple.price"], "content."),
        },
      ),
    );
  return (
    <>
      <Button variant="ghost" size="sm" className="-ml-2 self-start" asChild>
        <Link href={privateRoutePath.seller.products(vendorId)}><ArrowLeft /> Products</Link>
      </Button>
      <PageHeader title="New product" description="Save it as a draft, or send it straight for review. It goes on sale once approved." />
      <form onSubmit={save(true)} noValidate className="grid gap-6 rounded-2xl border bg-card p-5 shadow-sm md:p-6">
        <FieldGroup>
          <ContentFields control={form.control} />
          <div className="flex flex-col gap-2">
            <p className="text-sm font-medium">How is it sold?</p>
            <div className="inline-flex w-fit rounded-lg border p-1" role="group" aria-label="How is it sold?">
              <Button type="button" size="sm" variant={kind === "variants" ? "secondary" : "ghost"} aria-pressed={kind === "variants"} onClick={() => pick("variants")}>In variants (colours, sizes…)</Button>
              <Button type="button" size="sm" variant={kind === "simple" ? "secondary" : "ghost"} aria-pressed={kind === "simple"} onClick={() => pick("simple")}>As a single item</Button>
            </div>
            <p className="text-xs text-muted-foreground">This cannot be changed later.</p>
          </div>
          {kind === "variants" ? <VariantsFields control={form.control} /> : <SimpleItemFields control={form.control} />}
        </FieldGroup>
        <div className="flex flex-wrap justify-end gap-2">
          <Button type="button" variant="outline" disabled={create.isPending} onClick={() => void save(false)()}>Save draft</Button>
          <Button type="submit" disabled={create.isPending || submitNew.isPending}>{create.isPending || submitNew.isPending ? "Saving…" : "Save and send for review"}</Button>
        </div>
      </form>
    </>
  );
}
