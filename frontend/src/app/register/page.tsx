"use client";

import { Loader2, UserPlus } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { Suspense, useState } from "react";
import { AuthCard, FullPageLoader, PasswordInput, useLoggedOutOnly } from "@/components/auth/auth-card";
import { InlineError } from "@/components/shared/states";
import { Button } from "@/components/ui/button";
import { Input, Label } from "@/components/ui/form";
import { ApiError } from "@/lib/api";
import { useRegister } from "@/lib/queries";

const MIN_PASSWORD = 8;

function RegisterForm() {
  const { ready, next } = useLoggedOutOnly();
  const router = useRouter();
  const register = useRegister();
  const [displayName, setDisplayName] = useState("");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");

  if (!ready) return <FullPageLoader />;

  function submit(e: React.FormEvent) {
    e.preventDefault();
    register.mutate({ email, password, displayName }, { onSuccess: () => router.replace(next) });
  }

  const tooShort = password.length > 0 && password.length < MIN_PASSWORD;
  const emailTaken = register.error instanceof ApiError && register.error.code === "EMAIL_TAKEN";
  const loginHref = next === "/" ? "/login" : `/login?next=${encodeURIComponent(next)}`;
  // The backend's field messages ("email: must be a well-formed email address") are clearer than "Request validation failed".
  const details = register.error instanceof ApiError && register.error.code === "VALIDATION_FAILED" ? register.error.details : [];

  return (
    <AuthCard
      title="Create your account"
      subtitle="Your games, analysis and puzzles stay private to you."
      footer={<>Already have an account? <Link href={loginHref} className="font-medium text-accent hover:underline">Log in</Link></>}
    >
      <form onSubmit={submit} className="space-y-4" noValidate>
        <div>
          <Label htmlFor="displayName">Your name</Label>
          <Input id="displayName" name="displayName" autoComplete="nickname" required maxLength={80} autoFocus
                 value={displayName} onChange={(e) => setDisplayName(e.target.value)} className="h-10" />
        </div>
        <div>
          <Label htmlFor="email">Email</Label>
          <Input id="email" name="email" type="email" autoComplete="email" required maxLength={254}
                 value={email} onChange={(e) => setEmail(e.target.value)} className="h-10" />
        </div>
        <div>
          <Label htmlFor="password">Password</Label>
          <PasswordInput id="password" autoComplete="new-password" value={password} onChange={setPassword} minLength={MIN_PASSWORD} />
          <p className={tooShort ? "mt-1.5 text-xs text-warning" : "mt-1.5 text-xs text-subtle"}>At least {MIN_PASSWORD} characters.</p>
        </div>
        {emailTaken ? (
          <p className="text-sm text-error" role="alert">
            An account with this email already exists. <Link href={loginHref} className="font-medium underline">Log in instead</Link>
          </p>
        ) : details.length > 0 ? (
          <ul className="space-y-0.5 text-sm text-error" role="alert">{details.map((d) => <li key={d}>{d}</li>)}</ul>
        ) : (
          <InlineError error={register.error} />
        )}
        <Button type="submit" className="h-10 w-full"
                disabled={register.isPending || !displayName.trim() || !email || password.length < MIN_PASSWORD}>
          {register.isPending ? <Loader2 className="animate-spin" /> : <UserPlus />} Create account
        </Button>
      </form>
    </AuthCard>
  );
}

export default function RegisterPage() {
  return (
    <Suspense fallback={<FullPageLoader />}>
      <RegisterForm />
    </Suspense>
  );
}
