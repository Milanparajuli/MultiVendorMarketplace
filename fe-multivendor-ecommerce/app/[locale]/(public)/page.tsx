import type { Metadata } from "next";
import HomeFeature from "@/features/public/Home";

export const metadata: Metadata = {
  title: "marketfolk — Good things, well made",
  description: "A considered marketplace for independent makers and curious shoppers.",
};

export default function HomePage() {
  return <HomeFeature />;
}
