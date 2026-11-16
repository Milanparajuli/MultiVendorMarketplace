import QueryProvider from "@/lib/react-query/provider";

export default function PublicLayout({ children }: LayoutProps<"/[locale]">) {
  return <QueryProvider>{children}</QueryProvider>;
}
