"use client";

import { useParams, useSearchParams } from "next/navigation";
import { Suspense } from "react";
import { GameReviewer } from "@/components/chess/game-reviewer";

function Inner() {
  const { id } = useParams<{ id: string }>();
  const ply = useSearchParams().get("ply");
  return <GameReviewer gameId={Number(id)} initialPly={ply ? Number(ply) : undefined} />;
}

export default function GamePage() {
  return (
    <Suspense>
      <Inner />
    </Suspense>
  );
}
