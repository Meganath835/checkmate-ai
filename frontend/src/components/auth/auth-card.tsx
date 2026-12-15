"use client";

import { Crown, Eye, EyeOff } from "lucide-react";
import { useRouter, useSearchParams } from "next/navigation";
import { useEffect, useState } from "react";
import { FullPageLoader, isSinglePlayerMode, safeNext } from "@/components/auth/auth-gate";
import { Input } from "@/components/ui/form";
import { useMe } from "@/lib/queries";

/** Centered card used by /login and /register. */
export function AuthCard({ title, subtitle, children, footer }: {
  title: string;
  subtitle: string;
  children: React.ReactNode;
  footer: React.ReactNode;
}) {
  return (
    <main className="flex min-h-screen items-center justify-center px-4 py-10">
      <div className="w-full max-w-sm">
        <div className="mb-8 flex flex-col items-center text-center">
          <div className="mb-4 flex size-11 items-center justify-center rounded-xl bg-accent-soft">
            <Crown className="size-5 text-accent" aria-hidden />
          </div>
          <p className="text-xs font-medium uppercase tracking-[0.14em] text-subtle">Checkmate AI</p>
          <h1 className="mt-2 text-2xl font-semibold tracking-tight">{title}</h1>
          <p className="mt-1.5 text-sm text-muted">{subtitle}</p>
        </div>
        <div className="rounded-[var(--radius-card)] border border-border bg-surface p-6 shadow-sm">{children}</div>
        <p className="mt-6 text-center text-sm text-muted">{footer}</p>
      </div>
    </main>
  );
}

/** Password field with a show/hide toggle. */
export function PasswordInput({ id, autoComplete, value, onChange, minLength }: {
  id: string;
  autoComplete: "current-password" | "new-password";
  value: string;
  onChange: (v: string) => void;
  minLength?: number;
}) {
  const [visible, setVisible] = useState(false);
  return (
    <div className="relative">
      <Input
        id={id}
        name={id}
        type={visible ? "text" : "password"}
        autoComplete={autoComplete}
        required
        minLength={minLength}
        value={value}
        onChange={(e) => onChange(e.target.value)}
        className="h-10 pr-10"
      />
      <button
        type="button"
        onClick={() => setVisible((v) => !v)}
        className="absolute inset-y-0 right-0 flex w-10 items-center justify-center text-subtle hover:text-fg"
        aria-label={visible ? "Hide password" : "Show password"}
      >
        {visible ? <EyeOff className="size-4" /> : <Eye className="size-4" />}
      </button>
    </div>
  );
}

/**
 * Login and sign-up are for logged-out visitors only: someone already logged in (or a backend running
 * without accounts) goes straight on to where they were heading.
 */
export function useLoggedOutOnly(): { ready: boolean; next: string } {
  const me = useMe();
  const router = useRouter();
  const params = useSearchParams();
  const next = safeNext(params.get("next"));
  const goOn = me.isSuccess || isSinglePlayerMode(me.error);
  useEffect(() => {
    if (goOn) router.replace(next);
  }, [goOn, next, router]);
  return { ready: !me.isPending && !goOn, next };
}

export { FullPageLoader };
