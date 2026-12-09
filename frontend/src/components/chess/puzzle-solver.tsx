"use client";

import { Chess } from "chess.js";
import { CheckCircle2, Eye, Loader2, SkipForward, XCircle } from "lucide-react";
import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import { ChessBoard } from "@/components/chess/board";
import { ClassificationBadge, SourceLabel } from "@/components/shared/badges";
import { ErrorState, InlineError } from "@/components/shared/states";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/form";
import { formatDate, tagLabels, titleCase } from "@/lib/format";
import { useCheckPuzzle, useInvalidateDerived, usePuzzle, useRevealPuzzle, useSettings } from "@/lib/queries";

type Phase = "solving" | "waiting" | "solved" | "failed";

export function PuzzleSolver({ puzzleId, onNext, compact = false }: { puzzleId: number; onNext?: () => void; compact?: boolean }) {
  const { data: p, isLoading, error } = usePuzzle(puzzleId);
  const settings = useSettings();
  const check = useCheckPuzzle();
  const reveal = useRevealPuzzle();
  const invalidate = useInvalidateDerived();
  const [fen, setFen] = useState<string>("start");
  const [line, setLine] = useState<string[]>([]);
  const [phase, setPhase] = useState<Phase>("solving");
  const [solution, setSolution] = useState<string[] | null>(null);
  const [lastMove, setLastMove] = useState<string | null>(null);
  const game = useRef<Chess | null>(null);
  const started = useRef(Date.now());

  useEffect(() => {
    if (!p) return;
    game.current = new Chess(p.fen);
    setFen(p.fen);
    setLine([]);
    setPhase("solving");
    setSolution(null);
    setLastMove(null);
    started.current = Date.now();
  }, [p]);

  if (isLoading) return <Skeleton className="aspect-square w-full rounded-xl" />;
  if (error || !p) return <ErrorState error={error} />;

  const orientation = p.sideToMove === "BLACK" ? "black" : "white";

  function applyUci(uci: string) {
    const g = game.current!;
    g.move({ from: uci.slice(0, 2), to: uci.slice(2, 4), promotion: uci.length > 4 ? uci[4] : undefined });
    setFen(g.fen());
    setLastMove(uci);
  }

  function onDrop(from: string, to: string, piece: string): boolean {
    if (phase !== "solving" || !game.current) return false;
    const g = game.current;
    const isPawn = piece.toLowerCase().endsWith("p");
    const promotion = isPawn && (to.endsWith("8") || to.endsWith("1")) ? "q" : undefined;
    let san;
    try {
      san = g.move({ from, to, promotion });
    } catch {
      return false;
    }
    if (!san) return false;
    const uci = from + to + (promotion ?? "");
    const next = [...line, uci];
    setFen(g.fen());
    setLastMove(uci);
    setLine(next);
    setPhase("waiting");
    check.mutate(
      { id: p!.id, moves: next, timeMs: Date.now() - started.current },
      {
        onSuccess: (r) => {
          if (r.status === "CONTINUE" && r.opponentReplyUci) {
            const reply = r.opponentReplyUci;
            setTimeout(() => {
              applyUci(reply);
              setLine([...next, reply]);
              setPhase("solving");
            }, 450);
          } else if (r.status === "SOLVED") {
            setPhase("solved");
            setSolution(r.solutionSan);
            invalidate();
          } else {
            setPhase("failed");
            setSolution(r.solutionSan);
            invalidate();
          }
        },
        onError: () => {
          g.undo();
          setFen(g.fen());
          setLine(line);
          setPhase("solving");
        },
      },
    );
    return true;
  }

  function giveUp() {
    reveal.mutate(
      { id: p!.id, timeMs: Date.now() - started.current },
      {
        onSuccess: (r) => {
          setPhase("failed");
          setSolution(r.solutionSan);
          // show the key move on the board
          if (r.solutionUci && r.solutionUci.length > 0) {
            game.current = new Chess(p!.fen);
            setFen(p!.fen);
            applyUci(r.solutionUci[0]);
          }
          invalidate();
        },
      },
    );
  }

  const highlights: Record<string, string> = lastMove
    ? { [lastMove.slice(0, 2)]: "rgba(79,140,255,0.35)", [lastMove.slice(2, 4)]: "rgba(79,140,255,0.5)" }
    : {};

  return (
    <div className={compact ? "space-y-4" : "grid gap-5 lg:grid-cols-[minmax(0,520px)_1fr]"}>
      <ChessBoard
        id={`puzzle-${p.id}`}
        fen={fen}
        orientation={orientation}
        draggable={phase === "solving"}
        onDrop={onDrop}
        highlights={highlights}
        showCoordinates={settings.data?.showCoordinates ?? true}
      />
      <div className="space-y-4">
        <div>
          <p className="text-lg font-semibold">{p.sideToMove === "WHITE" ? "White" : "Black"} to move</p>
          <p className="mt-1 text-sm text-muted">
            Find the best move{p.playerMoves > 1 ? ` and follow up (${p.playerMoves} moves)` : ""}.
          </p>
        </div>

        <div aria-live="polite">
          {phase === "waiting" && <p className="flex items-center gap-2 text-sm text-muted"><Loader2 className="size-4 animate-spin" /> Checking…</p>}
          {phase === "solved" && (
            <div className="flex items-center gap-2 rounded-lg bg-success-soft px-3 py-2 text-sm text-success"><CheckCircle2 className="size-4" /> Solved. Attempt recorded.</div>
          )}
          {phase === "failed" && (
            <div className="space-y-1 rounded-lg bg-error-soft px-3 py-2 text-sm">
              <p className="flex items-center gap-2 text-error"><XCircle className="size-4" /> Not the move. Attempt recorded.</p>
              {solution && <p className="text-fg">Solution: <span className="font-mono">{solution.join(" ")}</span></p>}
            </div>
          )}
          <InlineError error={check.error ?? reveal.error} />
        </div>

        <div className="flex flex-wrap gap-2">
          {phase === "solving" && (
            <Button variant="secondary" size="sm" onClick={giveUp} disabled={reveal.isPending}><Eye /> Show solution</Button>
          )}
          {(phase === "solved" || phase === "failed") && onNext && <Button size="sm" onClick={onNext}><SkipForward /> Next puzzle</Button>}
        </div>

        <div className="space-y-2 rounded-xl border border-border bg-bg p-4 text-xs">
          <div className="flex items-center justify-between"><SourceLabel source="engine" /><span className="text-subtle">verified at depth {p.validatedDepth}</span></div>
          <p className="text-muted">
            From your game vs {p.opponent ?? "?"} ({formatDate(p.gameDate)}), move {p.moveNumber}.
            {(phase === "solved" || phase === "failed") && <> In the game you played <span className="font-mono text-fg">{p.playedMoveSan}</span> <ClassificationBadge value={p.sourceClassification} />.</>}
          </p>
          <div className="flex flex-wrap gap-1.5">
            <Badge>{titleCase(p.theme)}</Badge>
            <Badge>{titleCase(p.phase)}</Badge>
            {(phase === "solved" || phase === "failed") && p.tags.map((t) => <Badge key={t}>{tagLabels[t] ?? t}</Badge>)}
          </div>
          {p.patterns.length > 0 && (
            <p className="text-subtle">
              Trains: {p.patterns.map((x, i) => <span key={x.id}>{i > 0 && ", "}<Link className="text-accent hover:underline" href={`/insights?pattern=${x.id}`}>{x.title}</Link></span>)}
            </p>
          )}
          <p className="text-subtle">Attempts so far: {p.attempts} · solved {p.solved}</p>
        </div>
      </div>
    </div>
  );
}
