import { ArrowRight, Boxes, ShieldCheck, Store } from "lucide-react";
import { ThemeToggle } from "@/components/layout/theme-toggle";
import { Button } from "@/components/ui/button";
import { siteConfig } from "@/config/site";
import { platformUrl } from "@/lib/site/site";

const POINTS = [
  { icon: Store, title: "Your own marketplace", text: "Your address, your stores, your customers: each marketplace is kept apart from every other." },
  { icon: Boxes, title: "Plans that fit", text: "Features, limits and commission ranges come from a plan, and can be adjusted per marketplace." },
  { icon: ShieldCheck, title: "Secure by default", text: "Verified emails, one-time codes and device sessions for every account." },
];

/** The bare root domain: what the platform is, and the way into the console. */
export function WelcomeView() {
  return (
    <main className="min-h-svh bg-muted/40">
      <header className="mx-auto flex max-w-6xl items-center justify-between p-4 md:p-6">
        <span className="flex items-center gap-2 font-semibold">
          <span className="flex size-8 items-center justify-center rounded-lg bg-primary text-primary-foreground"><Store className="size-4" /></span>
          {siteConfig.name}
        </span>
        <ThemeToggle />
      </header>
      <section className="mx-auto flex max-w-3xl flex-col items-center gap-6 px-6 py-16 text-center md:py-24">
        <h1 className="text-4xl font-semibold tracking-tight md:text-5xl">Run a marketplace, not the servers behind it</h1>
        <p className="max-w-xl text-lg text-muted-foreground">{siteConfig.description}</p>
        <Button size="lg" asChild>
          <a href={platformUrl("/login")}>Platform console <ArrowRight /></a>
        </Button>
      </section>
      <section className="mx-auto grid max-w-6xl gap-4 px-6 pb-24 md:grid-cols-3 md:gap-6">
        {POINTS.map(({ icon: Icon, title, text }) => (
          <div key={title} className="space-y-3 rounded-2xl border bg-card p-6 shadow-sm">
            <span className="flex size-10 items-center justify-center rounded-xl bg-primary/10 text-primary"><Icon className="size-5" /></span>
            <h2 className="font-medium">{title}</h2>
            <p className="text-sm text-muted-foreground">{text}</p>
          </div>
        ))}
      </section>
    </main>
  );
}
