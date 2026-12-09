import type { ColumnDef } from "@tanstack/react-table";
import { StatusBadge } from "@/components/shared/status-badge";
import { marketplaceHost } from "@/lib/site/site";
import { formatCurrency, formatDate } from "@/lib/utils";
import { TENANT_STATUS } from "../../_constants/platform.constants";
import type { TenantRow } from "../_schema/marketplace.schema";

export const marketplaceColumns: ColumnDef<TenantRow, unknown>[] = [
  {
    header: "Marketplace",
    cell: ({ row }) => (
      <div className="min-w-0">
        <p className="truncate font-medium">{row.original.name}</p>
        <p className="truncate text-xs text-muted-foreground">{marketplaceHost(row.original.slug)}</p>
      </div>
    ),
  },
  { header: "Status", cell: ({ row }) => <StatusBadge value={row.original.status} map={TENANT_STATUS} /> },
  {
    header: "Plan",
    cell: ({ row }) => (
      <div>
        <p>{row.original.planName}</p>
        <p className="text-xs text-muted-foreground">{formatCurrency(row.original.monthlyPrice)} a month</p>
      </div>
    ),
  },
  { header: "Contact", cell: ({ row }) => <span className="text-muted-foreground">{row.original.contactEmail}</span> },
  { header: "Created", cell: ({ row }) => <span className="whitespace-nowrap text-muted-foreground">{formatDate(row.original.createdAt)}</span> },
];
