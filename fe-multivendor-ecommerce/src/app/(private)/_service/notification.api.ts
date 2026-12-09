import { type ApiDetail, RequestMethod } from "@/lib/api-request";

export const notificationAPI = {
  getNotifications: { controllerName: "/notifications", actionName: "NOTIFICATIONS", requestMethod: RequestMethod.GET },
  getUnreadCount: { controllerName: "/notifications/unread-count", actionName: "NOTIFICATIONS_UNREAD", requestMethod: RequestMethod.GET },
  markRead: { controllerName: "/notifications/{id}/read", actionName: "NOTIFICATION_READ", requestMethod: RequestMethod.POST },
  markAllRead: { controllerName: "/notifications/read-all", actionName: "NOTIFICATIONS_READ_ALL", requestMethod: RequestMethod.POST },
} satisfies Record<string, ApiDetail>;

export interface NotificationRow {
  id: string;
  kind: string;
  title: string;
  /** Plain text: render as text, never as HTML. */
  body: string;
  /** A path in this app, e.g. /account/orders/{id}. */
  link: string | null;
  createdAt: string;
  readAt: string | null;
}
