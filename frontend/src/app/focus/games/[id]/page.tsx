"use client";

import { useParams, useSearchParams } from "next/navigation";
import { Suspense } from "react";
import { GameReviewer } from "@/components/chess/game-reviewer";

/** Distraction-free review: no navigation shell, board-first layout. */
function Inner() {
  const { id } = useParams<{ id: string }>();
  const ply = useSearchParams().get("ply");
  return (
    <main className="min-h-screen px-4 py-6 sm:px-8">
      <GameReviewer gameId={Number(id)} focus initialPly={ply ? Number(ply) : undefined} />
    </main>
  );
}

export default function FocusGamePage() {
  return (
    <Suspense>
      <Inner />
    </Suspense>
  );
}
