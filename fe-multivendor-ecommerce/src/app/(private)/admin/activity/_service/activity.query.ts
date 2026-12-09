import { useInfiniteQuery } from "@tanstack/react-query";
import { apiRequest } from "@/lib/api-request";
import { activityAPI, type LoginEvent, type LoginEventType } from "./activity.api";

export const useLoginEvents = (filters: { type?: LoginEventType; ip?: string }) =>
  useInfiniteQuery({
    queryKey: [activityAPI.getLoginEvents.actionName, filters],
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam, signal }) =>
      apiRequest<CursorPage<LoginEvent>>({ apiDetails: activityAPI.getLoginEvents, params: { ...filters, cursor: pageParam, size: 50 }, signal }).then((r) => r.data),
    getNextPageParam: (last) => (last.hasMore ? (last.nextCursor ?? undefined) : undefined),
  });
