import { redirect } from "next/navigation";
import { publicRoutePath } from "@/config/route-paths";
import { hasSessionCookie } from "@/lib/auth/session.server";

/** Defense in depth: the proxy already sends signed-out visitors to sign in; this checks again on the server. */
export default async function PrivateLayout({ children }: { children: React.ReactNode }) {
  if (!(await hasSessionCookie())) redirect(publicRoutePath.login);
  return children;
}
