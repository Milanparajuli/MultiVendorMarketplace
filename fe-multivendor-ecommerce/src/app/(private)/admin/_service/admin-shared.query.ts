import { labelCategories } from "@/lib/catalog/categories";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { apiRequest } from "@/lib/api-request";
import type { Category, CommissionRange, LabelledCategory, StoreDetail, StoreStatus, StoreSummary } from "../_schema/admin-shared.schema";
import { adminSharedAPI } from "./admin-shared.api";


/** Parents before their children, each with its full name. */
export const useCategories = () =>
  useQuery({
    queryKey: [adminSharedAPI.getCategories.actionName],
    queryFn: () => apiRequest<Category[]>({ apiDetails: adminSharedAPI.getCategories }),
    select: (res): LabelledCategory[] => labelCategories(res.data),
  });

export interface StoreListParams {
  q?: string;
  status?: StoreStatus;
  page: number;
  size: number;
}

export const useStores = (params: StoreListParams, enabled = true) =>
  useQuery({
    queryKey: [adminSharedAPI.getStores.actionName, params],
    queryFn: ({ signal }) => apiRequest<PaginatedResponse<StoreSummary>>({ apiDetails: adminSharedAPI.getStores, params: { ...params }, signal }),
    select: (res) => res.data,
    placeholderData: keepPreviousData,
    enabled,
  });

/** The platform's commission range for this marketplace (ADMIN and FINANCE only). */
export const useCommissionRange = (enabled: boolean) =>
  useQuery({
    queryKey: [adminSharedAPI.getCommissionRange.actionName],
    queryFn: () => apiRequest<CommissionRange>({ apiDetails: adminSharedAPI.getCommissionRange }),
    select: (res) => res.data,
    enabled,
  });

export const storeKey = (vendorId: string) => [adminSharedAPI.getStore.actionName, vendorId] as const;

export const useStore = (vendorId: string | undefined) =>
  useQuery({
    queryKey: storeKey(vendorId ?? ""),
    queryFn: () => apiRequest<StoreDetail>({ apiDetails: adminSharedAPI.getStore, pathParams: { vendorId: vendorId ?? "" } }),
    select: (res) => res.data,
    enabled: Boolean(vendorId),
  });
