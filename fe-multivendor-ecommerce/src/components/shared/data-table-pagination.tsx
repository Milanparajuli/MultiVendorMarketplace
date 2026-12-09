import { ChevronLeft, ChevronRight } from "lucide-react";
import { Button } from "@/components/ui/button";
import { formatNumber } from "@/lib/utils";

interface DataTablePaginationProps {
  page: { page: number; totalPages: number; totalElements: number };
  onPageChange: (page: number) => void;
}

export function DataTablePagination({ page, onPageChange }: DataTablePaginationProps) {
  return (
    <div className="flex items-center justify-between gap-2 border-t px-4 py-3 text-sm text-muted-foreground">
      <span>
        Page {page.page + 1} of {page.totalPages} · {formatNumber(page.totalElements)} in all
      </span>
      <div className="flex gap-1">
        <Button variant="outline" size="icon-sm" aria-label="Previous page" disabled={page.page === 0} onClick={() => onPageChange(page.page - 1)}>
          <ChevronLeft />
        </Button>
        <Button variant="outline" size="icon-sm" aria-label="Next page" disabled={page.page + 1 >= page.totalPages} onClick={() => onPageChange(page.page + 1)}>
          <ChevronRight />
        </Button>
      </div>
    </div>
  );
}
