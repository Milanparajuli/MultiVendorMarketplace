"use client";

import { useQuery } from "@tanstack/react-query";
import type { ColumnDef } from "@tanstack/react-table";
import { PageHeader } from "@/components/layout/page-header";
import { DataTable } from "@/components/shared/data-table";
import { RequestMethod, apiRequest } from "@/lib/api-request";
import { usePublicCategories } from "@/lib/catalog/categories.query";
import { formatBps, formatDate } from "@/lib/utils";

interface Rate {
  categoryId: string;
  categoryPath: string;
  rateBps: number;
  source: string;
  ruleId: string | null;
  until: string | null;
}

const SOURCE: Record<string, string> = {
  STORE_CATEGORY: "Agreed for your store in this category",
  STORE: "Agreed for your store",
  CATEGORY: "Offer for this category",
  MARKETPLACE: "Marketplace-wide offer",
  CATEGORY_RATE: "Category's standard rate",
};

const ratesAPI = { controllerName: "/catalog/vendors/{vendorId}/commission-rates", actionName: "SELLER_COMMISSION_RATES", requestMethod: RequestMethod.GET };

export function CommissionView({ vendorId }: { vendorId: string }) {
  const rates = useQuery({
    queryKey: [ratesAPI.actionName, vendorId],
    queryFn: () => apiRequest<Rate[]>({ apiDetails: ratesAPI, pathParams: { vendorId } }),
    select: (res) => res.data,
  });
  const categories = usePublicCategories();
  const label = (r: Rate) => categories.data?.find((c) => c.id === r.categoryId)?.label ?? r.categoryPath;
  const columns: ColumnDef<Rate, unknown>[] = [
    { header: "Category", cell: ({ row }) => <span className="font-medium">{label(row.original)}</span> },
    { header: "Commission", cell: ({ row }) => <span className="tabular-nums">{formatBps(row.original.rateBps)}</span> },
    { header: "Why", cell: ({ row }) => <span className="text-muted-foreground">{SOURCE[row.original.source] ?? row.original.source}</span> },
    { header: "Until", cell: ({ row }) => <span className="text-muted-foreground">{row.original.until ? formatDate(row.original.until) : "Until changed"}</span> },
  ];
  return (
    <>
      <PageHeader title="Commission" description="What the marketplace keeps from each sale, by category, right now. The rate is fixed on each order when it is placed." />
      <DataTable columns={columns} data={rates.data ?? []} isLoading={rates.isLoading} emptyTitle="No open categories" />
    </>
  );
}
