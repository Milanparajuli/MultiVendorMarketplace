import { ProductThumb } from "@/components/shared/product-thumb";
import { StatusBadge } from "@/components/shared/status-badge";
import { RETURN_REASON, RETURN_STATUS, type ReturnRow } from "@/lib/returns/returns";
import { formatCurrency, formatDateTime } from "@/lib/utils";

/** One return request: the item, why, where it stands and the refund at stake. `meta` adds a line (order, store); `actions` the viewer's buttons. */
export function ReturnCard({ row, meta, actions }: { row: ReturnRow; meta?: React.ReactNode; actions?: React.ReactNode }) {
  return (
    <li className="flex flex-col gap-3 p-4 sm:flex-row sm:items-start">
      <ProductThumb src={row.imageUrl} alt="" className="size-14 shrink-0" />
      <div className="min-w-0 flex-1 space-y-1">
        <div className="flex flex-wrap items-center gap-2">
          <p className="truncate font-medium">{row.productTitle}</p>
          <StatusBadge value={row.status} map={RETURN_STATUS} />
        </div>
        <p className="text-xs text-muted-foreground">
          {row.variantName ? `${row.variantName} · ` : ""}{row.quantity} unit{row.quantity === 1 ? "" : "s"} · {formatCurrency(row.refundAmount)} · asked {formatDateTime(row.requestedAt)}
        </p>
        {meta && <p className="text-xs text-muted-foreground">{meta}</p>}
        <p className="text-sm"><span className="text-muted-foreground">Reason: </span>{RETURN_REASON[row.reason]}{row.details ? ` — ${row.details}` : ""}</p>
        {row.decisionNote && <p className="rounded-lg bg-muted px-3 py-2 text-sm"><span className="font-medium">Store: </span>{row.decisionNote}</p>}
        {row.status === "RECEIVED" && <p className="text-xs text-muted-foreground">Received {row.receivedAt ? formatDateTime(row.receivedAt) : ""} · {row.resaleable ? "back on sale" : "recorded as damaged"}</p>}
      </div>
      {actions && <div className="flex shrink-0 flex-wrap gap-2">{actions}</div>}
    </li>
  );
}
