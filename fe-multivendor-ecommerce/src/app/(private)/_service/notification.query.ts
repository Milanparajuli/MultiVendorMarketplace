import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { apiRequest } from "@/lib/api-request";
import { notificationAPI, type NotificationRow } from "./notification.api";

const refreshAll = (queryClient: ReturnType<typeof useQueryClient>) =>
  Promise.all([
    queryClient.invalidateQueries({ queryKey: [notificationAPI.getUnreadCount.actionName] }),
    queryClient.invalidateQueries({ queryKey: [notificationAPI.getNotifications.actionName] }),
  ]);

/** The bell's badge: checked every minute while the page is open. */
export const useUnreadCount = () =>
  useQuery({
    queryKey: [notificationAPI.getUnreadCount.actionName],
    queryFn: () => apiRequest<{ unread: number }>({ apiDetails: notificationAPI.getUnreadCount }),
    select: (res) => res.data.unread,
    refetchInterval: 60_000,
    meta: { disableFailureToast: true },
  });

export const useLatestNotifications = (enabled: boolean) =>
  useQuery({
    queryKey: [notificationAPI.getNotifications.actionName, "latest"],
    queryFn: () => apiRequest<CursorPage<NotificationRow>>({ apiDetails: notificationAPI.getNotifications, params: { size: 10 } }),
    select: (res) => res.data.content,
    enabled,
  });

export const useMarkRead = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (id: string) => apiRequest<null>({ apiDetails: notificationAPI.markRead, pathParams: { id } }),
    onSuccess: () => refreshAll(queryClient),
    meta: { disableSuccessToast: true },
  });
};

export const useMarkAllRead = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: () => apiRequest<{ marked: number }>({ apiDetails: notificationAPI.markAllRead }),
    onSuccess: () => refreshAll(queryClient),
    meta: { disableSuccessToast: true },
  });
};
