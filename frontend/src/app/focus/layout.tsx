import { AuthGate } from "@/components/auth/auth-gate";

/** Focus mode pages have no sidebar, but they need a login just the same. */
export default function FocusLayout({ children }: { children: React.ReactNode }) {
  return <AuthGate>{children}</AuthGate>;
}
