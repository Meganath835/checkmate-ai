"use client";

import { AnimatePresence, motion } from "framer-motion";
import {
  BrainCircuit, Crown, Dumbbell, LayoutDashboard, ListChecks, Loader2, Menu, MessageSquareText, Settings,
  Upload, X,
} from "lucide-react";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { useEffect, useState } from "react";
import { useActiveJobs, useInvalidateDerived } from "@/lib/queries";
import { cn } from "@/lib/format";

const nav = [
  { href: "/", label: "Dashboard", icon: LayoutDashboard },
  { href: "/import", label: "Import games", icon: Upload },
  { href: "/games", label: "Games", icon: ListChecks },
  { href: "/insights", label: "Insights", icon: BrainCircuit },
  { href: "/coach", label: "AI coach", icon: MessageSquareText },
  { href: "/training", label: "Training", icon: Dumbbell },
  { href: "/settings", label: "Settings", icon: Settings },
];

function isActive(pathname: string, href: string) {
  return href === "/" ? pathname === "/" : pathname.startsWith(href);
}

function NavLinks({ onNavigate }: { onNavigate?: () => void }) {
  const pathname = usePathname();
  return (
    <nav className="flex flex-col gap-0.5">
      {nav.map(({ href, label, icon: Icon }) => (
        <Link
          key={href}
          href={href}
          onClick={onNavigate}
          className={cn(
            "flex items-center gap-3 rounded-lg px-3 py-2 text-sm transition-colors",
            isActive(pathname, href) ? "bg-elevated text-fg" : "text-muted hover:bg-elevated/60 hover:text-fg",
          )}
        >
          <Icon className="size-4" aria-hidden />
          {label}
        </Link>
      ))}
    </nav>
  );
}

/** Shows live Stockfish progress and refreshes derived data when jobs finish. */
function AnalysisIndicator() {
  const { data } = useActiveJobs();
  const invalidate = useInvalidateDerived();
  const count = data?.length ?? 0;
  const [prev, setPrev] = useState(0);
  useEffect(() => {
    if (count !== prev) {
      if (count < prev) invalidate();
      setPrev(count);
    }
  }, [count, prev, invalidate]);
  if (!data || count === 0) return null;
  const running = data.find((j) => j.status === "RUNNING");
  const pct = running && running.progressTotal > 0 ? Math.round((100 * running.progressDone) / running.progressTotal) : 0;
  return (
    <Link href="/games" className="block rounded-lg border border-border bg-bg px-3 py-2.5 text-xs hover:border-border-strong">
      <div className="flex items-center gap-2 text-fg">
        <Loader2 className="size-3.5 animate-spin text-accent" aria-hidden />
        Stockfish: {count} game{count > 1 ? "s" : ""} in queue
      </div>
      {running && (
        <div className="mt-2 h-1 overflow-hidden rounded-full bg-elevated">
          <div className="h-full bg-accent transition-all" style={{ width: `${pct}%` }} />
        </div>
      )}
    </Link>
  );
}

function Brand() {
  return (
    <Link href="/" className="flex items-center gap-2.5 px-2">
      <div className="flex size-7 items-center justify-center rounded-lg bg-accent-soft">
        <Crown className="size-4 text-accent" aria-hidden />
      </div>
      <div className="leading-tight">
        <div className="text-sm font-semibold tracking-tight">Checkmate AI</div>
        <div className="text-[10px] text-subtle">Understand. Improve. Master.</div>
      </div>
    </Link>
  );
}

export function AppShell({ children }: { children: React.ReactNode }) {
  const [open, setOpen] = useState(false);
  const pathname = usePathname();
  useEffect(() => setOpen(false), [pathname]);

  return (
    <div className="min-h-screen lg:grid lg:grid-cols-[240px_1fr]">
      <aside className="sticky top-0 hidden h-screen flex-col gap-6 border-r border-border bg-bg px-3 py-5 lg:flex">
        <Brand />
        <NavLinks />
        <div className="mt-auto">
          <AnalysisIndicator />
        </div>
      </aside>

      <header className="sticky top-0 z-30 flex h-14 items-center justify-between border-b border-border bg-bg/85 px-4 backdrop-blur lg:hidden">
        <Brand />
        <button
          type="button"
          className="rounded-lg p-2 text-muted hover:bg-elevated hover:text-fg"
          aria-label={open ? "Close menu" : "Open menu"}
          aria-expanded={open}
          onClick={() => setOpen((v) => !v)}
        >
          {open ? <X className="size-5" /> : <Menu className="size-5" />}
        </button>
      </header>
      <AnimatePresence>
        {open && (
          <motion.div
            initial={{ opacity: 0, y: -8 }}
            animate={{ opacity: 1, y: 0 }}
            exit={{ opacity: 0, y: -8 }}
            transition={{ duration: 0.15 }}
            className="fixed inset-x-0 top-14 z-20 border-b border-border bg-bg px-3 py-3 lg:hidden"
          >
            <NavLinks onNavigate={() => setOpen(false)} />
            <div className="mt-3">
              <AnalysisIndicator />
            </div>
          </motion.div>
        )}
      </AnimatePresence>

      <main className="min-w-0 px-4 py-6 sm:px-6 lg:px-10 lg:py-8">
        <div className="mx-auto w-full max-w-6xl">{children}</div>
      </main>
    </div>
  );
}
