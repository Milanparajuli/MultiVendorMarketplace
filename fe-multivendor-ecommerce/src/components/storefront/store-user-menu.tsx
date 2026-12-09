"use client";

import { Bell, LayoutDashboard, LogOut, MapPin, Package, ShieldCheck, Store } from "lucide-react";
import Link from "next/link";
import { Avatar, AvatarFallback } from "@/components/ui/avatar";
import { Button } from "@/components/ui/button";
import {
  DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuLabel, DropdownMenuSeparator, DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { Skeleton } from "@/components/ui/skeleton";
import { privateRoutePath, publicRoutePath } from "@/config/route-paths";
import { hasAnyRole, STAFF_ROLES } from "@/lib/auth/session-user";
import { useAuth } from "@/providers/auth-context";

const initials = (name: string) => name.split(/\s+/).filter(Boolean).slice(0, 2).map((p) => p[0]?.toUpperCase()).join("") || "?";

/** Sign-in links for visitors; for shoppers their orders, addresses, the seller centre and the back office if theirs. */
export function StoreUserMenu() {
  const { user, status, logout } = useAuth();
  if (status === "idle") return <Skeleton className="size-8 rounded-full" />;
  if (!user) {
    return (
      <div className="flex items-center gap-1">
        <Button variant="ghost" size="sm" asChild><Link href={publicRoutePath.login}>Sign in</Link></Button>
        <Button size="sm" className="hidden sm:inline-flex" asChild><Link href={publicRoutePath.register}>Create account</Link></Button>
      </div>
    );
  }
  const a = privateRoutePath.account;
  const seller = hasAnyRole(user, "VENDOR_OWNER", "VENDOR_STAFF");
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <Button variant="ghost" size="icon" className="rounded-full" aria-label="Account menu">
          <Avatar className="size-8"><AvatarFallback className="bg-primary/10 text-xs font-medium text-primary">{initials(user.fullName)}</AvatarFallback></Avatar>
        </Button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end" className="w-60">
        <DropdownMenuLabel className="font-normal">
          <p className="truncate text-sm font-medium">{user.fullName}</p>
          <p className="truncate text-xs text-muted-foreground">{user.email}</p>
        </DropdownMenuLabel>
        <DropdownMenuSeparator />
        <DropdownMenuItem asChild><Link href={a.orders}><Package /> My orders</Link></DropdownMenuItem>
        <DropdownMenuItem asChild><Link href={a.addresses}><MapPin /> Addresses</Link></DropdownMenuItem>
        <DropdownMenuItem asChild><Link href={a.notifications}><Bell /> Notifications</Link></DropdownMenuItem>
        <DropdownMenuItem asChild><Link href={a.security}><ShieldCheck /> Account and security</Link></DropdownMenuItem>
        <DropdownMenuSeparator />
        <DropdownMenuItem asChild>
          <Link href={seller ? privateRoutePath.seller.home : privateRoutePath.seller.apply}><Store /> {seller ? "Seller centre" : "Sell here"}</Link>
        </DropdownMenuItem>
        {hasAnyRole(user, ...STAFF_ROLES) && <DropdownMenuItem asChild><Link href={privateRoutePath.admin.overview}><LayoutDashboard /> Back office</Link></DropdownMenuItem>}
        <DropdownMenuSeparator />
        <DropdownMenuItem onSelect={() => void logout()}><LogOut /> Sign out</DropdownMenuItem>
      </DropdownMenuContent>
    </DropdownMenu>
  );
}
