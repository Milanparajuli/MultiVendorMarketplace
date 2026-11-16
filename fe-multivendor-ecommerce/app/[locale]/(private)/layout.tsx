import { requireSession } from "@/services/auth.server";
import QueryProvider from "@/lib/react-query/provider";

export default async function PrivateLayout({ children }: LayoutProps<"/[locale]">) {
  await requireSession();
  return <QueryProvider><main className="private-shell">{children}</main></QueryProvider>;
}
