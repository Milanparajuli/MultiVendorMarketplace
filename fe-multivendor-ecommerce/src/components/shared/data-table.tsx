"use client";

import { type ColumnDef, flexRender, getCoreRowModel, useReactTable } from "@tanstack/react-table";
import { Skeleton } from "@/components/ui/skeleton";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { DataTablePagination } from "./data-table-pagination";
import { EmptyState } from "./empty-state";

interface DataTableProps<T> {
  columns: ColumnDef<T, unknown>[];
  data: T[];
  isLoading?: boolean;
  emptyTitle?: string;
  emptyDescription?: string;
  emptyAction?: React.ReactNode;
  /** Server paging: the page from the API and a setter for the 0-based page number. */
  page?: Pick<PaginatedResponse<T>, "page" | "totalPages" | "totalElements">;
  onPageChange?: (page: number) => void;
  onRowClick?: (row: T) => void;
}

export function DataTable<T>({ columns, data, isLoading, emptyTitle = "Nothing here yet", emptyDescription, emptyAction, page, onPageChange, onRowClick }: DataTableProps<T>) {
  const table = useReactTable({ data, columns, getCoreRowModel: getCoreRowModel(), manualPagination: true });
  const showEmpty = !isLoading && data.length === 0;
  return (
    <div className="overflow-hidden rounded-2xl border bg-card shadow-sm">
      <Table>
        <TableHeader className="bg-muted/50">
          {table.getHeaderGroups().map((group) => (
            <TableRow key={group.id} className="hover:bg-transparent">
              {group.headers.map((header) => (
                <TableHead key={header.id} className="h-10 px-4 text-xs font-medium uppercase tracking-wide text-muted-foreground">
                  {header.isPlaceholder ? null : flexRender(header.column.columnDef.header, header.getContext())}
                </TableHead>
              ))}
            </TableRow>
          ))}
        </TableHeader>
        <TableBody>
          {isLoading &&
            Array.from({ length: 5 }, (_, i) => (
              <TableRow key={`loading-${i}`}>
                {columns.map((_, c) => <TableCell key={c} className="px-4 py-3"><Skeleton className="h-4 w-full max-w-40" /></TableCell>)}
              </TableRow>
            ))}
          {!isLoading &&
            table.getRowModel().rows.map((row) => (
              <TableRow key={row.id} onClick={onRowClick ? () => onRowClick(row.original) : undefined} className={onRowClick ? "cursor-pointer" : undefined}>
                {row.getVisibleCells().map((cell) => (
                  <TableCell key={cell.id} className="px-4 py-3">{flexRender(cell.column.columnDef.cell, cell.getContext())}</TableCell>
                ))}
              </TableRow>
            ))}
        </TableBody>
      </Table>
      {showEmpty && <EmptyState title={emptyTitle} description={emptyDescription} action={emptyAction} />}
      {page && onPageChange && page.totalPages > 1 && <DataTablePagination page={page} onPageChange={onPageChange} />}
    </div>
  );
}
