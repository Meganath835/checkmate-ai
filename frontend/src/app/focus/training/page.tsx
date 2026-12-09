"use client";

import { Minimize2 } from "lucide-react";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { Suspense, useEffect } from "react";
import { PuzzleSolver } from "@/components/chess/puzzle-solver";
import { Button } from "@/components/ui/button";
import { useDeck } from "@/lib/queries";

/** Distraction-free puzzle solving: board, prompt, next. Esc returns to Training. */
function Inner() {
  const params = useSearchParams();
  const router = useRouter();
  const pattern = params.get("pattern") ?? undefined;
  const theme = params.get("theme") ?? undefined;
  const deck = useDeck(pattern, theme);
  const current = params.get("puzzle") ? Number(params.get("puzzle")) : deck.data?.find((z) => z.due)?.id ?? deck.data?.[0]?.id;
  const back = `/training?${new URLSearchParams({ ...(pattern ? { pattern } : {}), ...(theme ? { theme } : {}) })}`;

  useEffect(() => {
    if (!params.get("puzzle") && current != null) {
      const sp = new URLSearchParams(params.toString());
      sp.set("puzzle", String(current));
      router.replace(`/focus/training?${sp}`);
    }
  }, [params, current, router]);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === "Escape" && router.push(back);
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [router, back]);

  function next() {
    const list = deck.data ?? [];
    const idx = list.findIndex((z) => z.id === current);
    const after = list.slice(idx + 1).find((z) => z.due) ?? list[idx + 1];
    const sp = new URLSearchParams(params.toString());
    if (after) sp.set("puzzle", String(after.id));
    router.replace(`/focus/training?${sp}`);
  }

  return (
    <main className="mx-auto flex min-h-screen max-w-3xl flex-col justify-center px-4 py-8">
      {current != null ? (
        <PuzzleSolver key={current} puzzleId={current} onNext={next} compact />
      ) : (
        <p className="text-center text-sm text-muted">{deck.isLoading ? "Loading…" : "No puzzles to show."}</p>
      )}
      <div className="mt-6 flex justify-center">
        <Button variant="ghost" size="sm" asChild><Link href={back}><Minimize2 /> Exit focus mode (Esc)</Link></Button>
      </div>
    </main>
  );
}

export default function FocusTrainingPage() {
  return (
    <Suspense>
      <Inner />
    </Suspense>
  );
}
