"use client";

import { Loader2, LogIn } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { Suspense, useState } from "react";
import { AuthCard, FullPageLoader, PasswordInput, useLoggedOutOnly } from "@/components/auth/auth-card";
import { InlineError } from "@/components/shared/states";
import { Button } from "@/components/ui/button";
import { Input, Label } from "@/components/ui/form";
import { useLogin } from "@/lib/queries";

function LoginForm() {
  const { ready, next } = useLoggedOutOnly();
  const router = useRouter();
  const login = useLogin();
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");

  if (!ready) return <FullPageLoader />;

  function submit(e: React.FormEvent) {
    e.preventDefault();
    login.mutate({ email, password }, { onSuccess: () => router.replace(next) });
  }

  const registerHref = next === "/" ? "/register" : `/register?next=${encodeURIComponent(next)}`;

  return (
    <AuthCard
      title="Welcome back"
      subtitle="Log in to see your games, insights and puzzles."
      footer={<>New to Checkmate AI? <Link href={registerHref} className="font-medium text-accent hover:underline">Create an account</Link></>}
    >
      <form onSubmit={submit} className="space-y-4" noValidate>
        <div>
          <Label htmlFor="email">Email</Label>
          <Input id="email" name="email" type="email" autoComplete="email" required autoFocus
                 value={email} onChange={(e) => setEmail(e.target.value)} className="h-10" />
        </div>
        <div>
          <Label htmlFor="password">Password</Label>
          <PasswordInput id="password" autoComplete="current-password" value={password} onChange={setPassword} />
        </div>
        <InlineError error={login.error} />
        <Button type="submit" className="h-10 w-full" disabled={login.isPending || !email || !password}>
          {login.isPending ? <Loader2 className="animate-spin" /> : <LogIn />} Log in
        </Button>
      </form>
    </AuthCard>
  );
}

export default function LoginPage() {
  return (
    <Suspense fallback={<FullPageLoader />}>
      <LoginForm />
    </Suspense>
  );
}
