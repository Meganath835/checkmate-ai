"use client";

import { useQueryClient } from "@tanstack/react-query";
import { Crown, Loader2 } from "lucide-react";
import { useRouter } from "next/navigation";
import { useEffect } from "react";
import { ErrorState } from "@/components/shared/states";
import { ApiError, setUnauthorizedListener } from "@/lib/api";
import { useMe } from "@/lib/queries";

/**
 * Where to go after logging in. Only same-site paths are allowed, so a crafted
 * "?next=https://evil.example" link can't bounce the user to another website.
 */
export function safeNext(next: string | null | undefined): string {
  if (!next || !next.startsWith("/") || next.startsWith("//") || next.startsWith("/\\")) return "/";
  if (next.startsWith("/login") || next.startsWith("/register")) return "/";
  return next;
}

/** /login, remembering the page the user was on. */
export function loginUrl(): string {
  if (typeof window === "undefined") return "/login";
  const here = window.location.pathname + window.location.search;
  return here === "/" ? "/login" : `/login?next=${encodeURIComponent(here)}`;
}

/** True when the backend runs without accounts (AUTH_ENABLED=false): /api/auth/me doesn't exist. */
export function isSinglePlayerMode(error: unknown): boolean {
  return error instanceof ApiError && error.status === 404;
}

export function FullPageLoader({ label = "Loading…" }: { label?: string }) {
  return (
    <div className="flex min-h-screen flex-col items-center justify-center gap-3 text-sm text-muted">
      <div className="flex size-10 items-center justify-center rounded-xl bg-accent-soft">
        <Crown className="size-5 text-accent" aria-hidden />
      </div>
      <p className="flex items-center gap-2"><Loader2 className="size-4 animate-spin" aria-hidden /> {label}</p>
    </div>
  );
}

/**
 * Shows the app only to a logged-in user; everyone else is sent to /login and comes back here
 * afterwards. The backend enforces the same rule on every request: this only keeps the screen honest.
 */
export function AuthGate({ children }: { children: React.ReactNode }) {
  const me = useMe();
  const router = useRouter();
  const qc = useQueryClient();
  const needsLogin = me.error instanceof ApiError && me.error.status === 401;

  // A request that comes back 401 later (session expired, logged out in another tab) ends here too.
  useEffect(() => {
    setUnauthorizedListener(() => {
      qc.clear();
      router.replace(loginUrl());
    });
    return () => setUnauthorizedListener(null);
  }, [qc, router]);

  useEffect(() => {
    if (needsLogin) router.replace(loginUrl());
  }, [needsLogin, router]);

  if (me.isPending || needsLogin) return <FullPageLoader />;
  if (me.error && !isSinglePlayerMode(me.error)) {
    return (
      <div className="mx-auto flex min-h-screen max-w-md items-center px-4">
        <ErrorState error={me.error} onRetry={() => me.refetch()} className="w-full" />
      </div>
    );
  }
  return <>{children}</>;
}
