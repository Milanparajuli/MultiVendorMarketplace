import { Activity, Ban, CreditCard, FolderTree, LayoutDashboard, MessageSquareText, Percent, ReceiptText, Settings2, ShieldCheck, ShoppingBag, Store, Ticket, Undo2, Users } from "lucide-react";
import type { NavGroup, NavItem } from "@/components/layout/nav-types";
import { privateRoutePath } from "@/config/route-paths";
import type { Role } from "@/lib/auth/session-user";

const a = privateRoutePath.admin;

interface AdminNavItem extends NavItem {
  /** Who may open it: the same roles the API allows for its main list. */
  roles: Role[];
  /** Shown only when the marketplace's plan has this feature. */
  feature?: string;
}

const ALL: Role[] = ["ADMIN", "MODERATOR", "FINANCE"];

const NAV: { label: string; items: AdminNavItem[] }[] = [
  { label: "Marketplace", items: [{ title: "Overview", href: a.overview, icon: <LayoutDashboard />, exact: true, roles: ALL }] },
  {
    label: "Selling",
    items: [
      { title: "Stores", href: a.stores, icon: <Store />, roles: ALL },
      { title: "Product review", href: a.products, icon: <ShieldCheck />, roles: ["ADMIN", "MODERATOR"] },
      { title: "Categories", href: a.categories, icon: <FolderTree />, roles: ["ADMIN", "MODERATOR"] },
      { title: "Commission", href: a.commission, icon: <Percent />, roles: ["ADMIN", "FINANCE"] },
      { title: "Reviews", href: a.reviews, icon: <MessageSquareText />, roles: ["ADMIN", "MODERATOR"] },
      { title: "Prohibited terms", href: a.prohibitedTerms, icon: <Ban />, roles: ["ADMIN", "MODERATOR"] },
    ],
  },
  {
    label: "Orders and money",
    items: [
      { title: "Orders", href: a.orders, icon: <ShoppingBag />, roles: ALL },
      { title: "Returns", href: a.returns, icon: <Undo2 />, roles: ALL },
      { title: "Payments", href: a.payments, icon: <CreditCard />, roles: ["ADMIN", "FINANCE"], exact: true },
      { title: "Transfers and cash", href: a.manualPayments, icon: <ReceiptText />, roles: ["ADMIN", "FINANCE"] },
      { title: "Coupons", href: a.coupons, icon: <Ticket />, roles: ["ADMIN"], feature: "COUPONS" },
      { title: "Payment settings", href: a.paymentSettings, icon: <Settings2 />, roles: ["ADMIN"] },
    ],
  },
  {
    label: "People",
    items: [
      { title: "Accounts and staff", href: a.staff, icon: <Users />, roles: ["ADMIN"] },
      { title: "Sign-in activity", href: a.activity, icon: <Activity />, roles: ["ADMIN"] },
    ],
  },
];

/** The admin sidebar for someone with these roles, in a marketplace with these features. */
export function adminNav(roles: readonly Role[], features: readonly string[]): NavGroup[] {
  return NAV.map((group) => ({
    label: group.label,
    items: group.items
      .filter((item) => item.roles.some((r) => roles.includes(r)) && (!item.feature || features.includes(item.feature)))
      .map(({ title, href, icon, exact }) => ({ title, href, icon, exact })),
  })).filter((group) => group.items.length > 0);
}

