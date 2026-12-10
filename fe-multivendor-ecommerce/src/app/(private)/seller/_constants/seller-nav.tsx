import { Boxes, ClipboardList, CreditCard, LayoutDashboard, Package, Percent, Star, Store, Undo2, Users, Warehouse } from "lucide-react";
import type { NavGroup, NavItem } from "@/components/layout/nav-types";
import { privateRoutePath } from "@/config/route-paths";
import type { Membership, VendorPermission } from "../_schema/seller.schema";

interface SellerNavItem extends NavItem {
  permission?: VendorPermission;
  /** Needs an approved store (the API refuses selling before approval). */
  active?: boolean;
}

/** The owner holds every permission; staff hold what they were given. */
export const can = (m: Pick<Membership, "role" | "permissions">, permission: VendorPermission) => m.role === "OWNER" || m.permissions.includes(permission);

export function sellerNav(m: Membership): NavGroup[] {
  const s = privateRoutePath.seller;
  const v = m.vendorId;
  const groups: { label: string; items: SellerNavItem[] }[] = [
    {
      label: "Store",
      items: [
        { title: "Overview", href: s.overview(v), icon: <LayoutDashboard />, exact: true },
        { title: "Orders", href: s.orders(v), icon: <ClipboardList />, permission: "MANAGE_ORDERS", active: true },
        { title: "Returns", href: s.returns(v), icon: <Undo2 />, permission: "MANAGE_ORDERS", active: true },
        { title: "Products", href: s.products(v), icon: <Package />, permission: "MANAGE_PRODUCTS", active: true },
        { title: "Stock", href: s.inventory(v), icon: <Boxes />, permission: "MANAGE_INVENTORY", active: true },
        { title: "Warehouses", href: s.warehouses(v), icon: <Warehouse />, permission: "MANAGE_INVENTORY", active: true },
        { title: "Reviews", href: s.reviews(v), icon: <Star />, permission: "MANAGE_PRODUCTS", active: true },
        { title: "Commission", href: s.commission(v), icon: <Percent />, permission: "MANAGE_PRODUCTS", active: true },
      ],
    },
    {
      label: "Settings",
      items: [
        { title: "Store profile", href: s.profile(v), icon: <Store />, permission: "MANAGE_STORE" },
        { title: "Payout accounts", href: s.payouts(v), icon: <CreditCard />, permission: "MANAGE_PAYOUTS" },
        { title: "Team", href: s.team(v), icon: <Users />, permission: "MANAGE_STAFF" },
      ],
    },
  ];
  const selling = m.status === "ACTIVE" || m.status === "SUSPENDED";
  return groups
    .map((g) => ({
      label: g.label,
      items: g.items.filter((i) => (!i.permission || can(m, i.permission)) && (!i.active || selling)).map((i): NavItem => ({ title: i.title, href: i.href, icon: i.icon, exact: i.exact })),
    }))
    .filter((g) => g.items.length > 0);
}
