"use client";

import { Chess } from "chess.js";
import { CheckCircle2, Eye, Loader2, Pause, Play, RotateCcw, SkipForward, StepBack, StepForward, Undo2, XCircle } from "lucide-react";
import Link from "next/link";
import { useEffect, useMemo, useRef, useState } from "react";
import { ChessBoard, EvalBar } from "@/components/chess/board";
import { lineFens } from "@/components/chess/engine-lines";
import { ClassificationBadge, SourceLabel } from "@/components/shared/badges";
import { ErrorState, InlineError } from "@/components/shared/states";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/form";
import { cn, formatDate, formatEval, tagLabels, titleCase } from "@/lib/format";
import { useCheckPuzzle, useEvaluation, useInvalidateDerived, usePuzzle, useRevealPuzzle, useSettings } from "@/lib/queries";
import type { CheckResult } from "@/lib/types";

type Phase = "solving" | "waiting" | "solved" | "failed";

/** The solution plus Stockfish's continuation; the first {@link keyPlies} half-moves are the puzzle's answer. */
interface Answer {
  uci: string[];
  san: string[];
  keyPlies: number;
}

const STEP_MS = 900;

/** Moves the player tries on their own after the puzzle; fens[0] is where they branched off. */
interface Exploration {
  fens: string[];
  uci: string[];
  san: string[];
}

function toAnswer(r: CheckResult): Answer | null {
  const uci = r.lineUci?.length ? r.lineUci : r.solutionUci ?? [];
  const san = r.lineSan?.length ? r.lineSan : r.solutionSan ?? [];
  if (uci.length === 0) return null;
  return { uci, san, keyPlies: r.solutionUci?.length ?? 1 };
}

/** Move-number prefix ("16." or "16…") for the i-th half-move of a line starting at this FEN. */
function movePrefix(fen: string, i: number): string {
  const parts = fen.split(" ");
  const offset = (parts[1] === "b" ? 1 : 0) + i;
  const number = Number(parts[5] ?? 1) + Math.floor(offset / 2);
  if (offset % 2 === 0) return `${number}.`;
  return i === 0 ? `${number}…` : "";
}

export function PuzzleSolver({ puzzleId, onNext, compact = false }: { puzzleId: number; onNext?: () => void; compact?: boolean }) {
  const { data: p, isLoading, error } = usePuzzle(puzzleId);
  const settings = useSettings();
  const check = useCheckPuzzle();
  const reveal = useRevealPuzzle();
  const invalidate = useInvalidateDerived();
  // null until the puzzle has loaded; the board then falls back to the puzzle's own FEN.
  // (react-chessboard v5 has no "start" keyword and would parse it as a broken FEN.)
  const [fen, setFen] = useState<string | null>(null);
  const [line, setLine] = useState<string[]>([]);
  const [phase, setPhase] = useState<Phase>("solving");
  const [answer, setAnswer] = useState<Answer | null>(null);
  // A wrong move keeps the solution hidden so the player can retry; it shows only once asked for.
  const [revealed, setRevealed] = useState(false);
  // Half-move of the answer line shown on the board (0 = puzzle start); null = the live puzzle board.
  const [view, setView] = useState<number | null>(null);
  const [playing, setPlaying] = useState(false);
  const [explore, setExplore] = useState<Exploration | null>(null);
  const [lastMove, setLastMove] = useState<string | null>(null);
  const game = useRef<Chess | null>(null);
  const started = useRef(Date.now());

  // Reset only when the position changes, not when a refetch updates the attempt counts.
  const startFen = p?.fen;
  useEffect(() => {
    if (!startFen) return;
    game.current = new Chess(startFen);
    setFen(startFen);
    setLine([]);
    setPhase("solving");
    setAnswer(null);
    setRevealed(false);
    setView(null);
    setPlaying(false);
    setExplore(null);
    setLastMove(null);
    started.current = Date.now();
  }, [startFen]);

  const answerFens = useMemo(() => (startFen && answer ? lineFens(startFen, answer.uci) : null), [startFen, answer]);
  const lastStep = answerFens ? answerFens.length - 1 : 0;

  useEffect(() => {
    if (!playing || view == null) return;
    if (view >= lastStep) {
      setPlaying(false);
      return;
    }
    const t = setTimeout(() => setView((v) => (v ?? 0) + 1), STEP_MS);
    return () => clearTimeout(t);
  }, [playing, view, lastStep]);

  // Once the puzzle is solved or its solution shown, the board becomes free to explore, with an eval bar.
  const reviewing = answer != null && (phase === "solved" || (phase === "failed" && revealed));
  const viewing = view != null && answerFens != null;
  const shownFen = explore ? explore.fens[explore.fens.length - 1] : viewing ? answerFens[view] : fen ?? startFen ?? null;
  const evaluation = useEvaluation(reviewing ? shownFen : null);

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
    if (reviewing) return exploreMove(from, to, piece);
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
            setAnswer(toAnswer(r));
            invalidate();
          } else {
            setPhase("failed");
            setAnswer(toAnswer(r));
            setRevealed(false);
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
          setAnswer(toAnswer(r));
          playAnswer();
          invalidate();
        },
      },
    );
  }

  /** A free move for either side from whatever position is on the board; nothing is checked or recorded. */
  function exploreMove(from: string, to: string, piece: string): boolean {
    const base = shownFen ?? p!.fen;
    const c = new Chess(base);
    const isPawn = piece.toLowerCase().endsWith("p");
    const promotion = isPawn && (to.endsWith("8") || to.endsWith("1")) ? "q" : undefined;
    let move;
    try {
      move = c.move({ from, to, promotion });
    } catch {
      return false;
    }
    const uci = from + to + (promotion ?? "");
    setPlaying(false);
    setExplore(explore
      ? { fens: [...explore.fens, c.fen()], uci: [...explore.uci, uci], san: [...explore.san, move.san] }
      : { fens: [base, c.fen()], uci: [uci], san: [move.san] });
    return true;
  }

  function undoExplore() {
    if (!explore || explore.uci.length <= 1) {
      setExplore(null);
      return;
    }
    setExplore({ fens: explore.fens.slice(0, -1), uci: explore.uci.slice(0, -1), san: explore.san.slice(0, -1) });
  }

  /** Reset the board to the puzzle's start for another go. Each finished try is recorded as its own attempt. */
  function retry() {
    game.current = new Chess(p!.fen);
    setFen(p!.fen);
    setLine([]);
    setLastMove(null);
    setAnswer(null);
    setRevealed(false);
    setView(null);
    setPlaying(false);
    setExplore(null);
    setPhase("solving");
    check.reset();
    reveal.reset();
    started.current = Date.now();
  }

  /** Reveal the answer and play it out on the board from the puzzle's starting position. */
  function playAnswer() {
    setExplore(null);
    setRevealed(true);
    setView(0);
    setPlaying(true);
  }

  function stepTo(next: number) {
    setExplore(null);
    setPlaying(false);
    setView(Math.max(0, Math.min(lastStep, next)));
  }

  const boardFen = shownFen ?? p.fen;
  const boardMove = explore
    ? explore.uci[explore.uci.length - 1]
    : viewing ? (view > 0 ? answer!.uci[view - 1] : null) : lastMove;
  const ev = evaluation.data;
  const highlights: Record<string, string> = boardMove
    ? { [boardMove.slice(0, 2)]: "rgba(79,140,255,0.35)", [boardMove.slice(2, 4)]: "rgba(79,140,255,0.5)" }
    : {};

  return (
    <div className={compact ? "space-y-4" : "grid gap-5 lg:grid-cols-[minmax(0,520px)_1fr]"}>
      <div className="flex gap-2 self-start">
        {reviewing && <EvalBar cp={ev?.cp ?? null} mate={ev?.mate ?? null} orientation={orientation} />}
        <div className="min-w-0 flex-1">
          <ChessBoard
            id={`puzzle-${p.id}`}
            fen={boardFen}
            orientation={orientation}
            draggable={reviewing || (phase === "solving" && !viewing)}
            onDrop={onDrop}
            highlights={highlights}
            showCoordinates={settings.data?.showCoordinates ?? true}
          />
        </div>
      </div>
      <div className="space-y-4">
        <div>
          <p className="text-lg font-semibold">{(reviewing ? boardFen.split(" ")[1] === "b" : p.sideToMove === "BLACK") ? "Black" : "White"} to move</p>
          <p className="mt-1 text-sm text-muted">
            {reviewing
              ? "Drag any piece, for either side, to test other ideas. The eval bar shows Stockfish's verdict."
              : `Find the best move${p.playerMoves > 1 ? ` and follow up (${p.playerMoves} moves)` : ""}.`}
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
              {!revealed && <p className="text-muted">Try again, or show the solution.</p>}
            </div>
          )}
          <InlineError error={check.error ?? reveal.error} />
        </div>

        <div className="flex flex-wrap gap-2">
          {phase === "solving" && (
            <Button variant="secondary" size="sm" onClick={giveUp} disabled={reveal.isPending}><Eye /> Show solution</Button>
          )}
          {phase === "failed" && (
            <Button size="sm" variant={revealed ? "secondary" : "primary"} onClick={retry}><RotateCcw /> Try again</Button>
          )}
          {phase === "failed" && !revealed && (
            <Button variant="secondary" size="sm" onClick={playAnswer}><Eye /> Show solution</Button>
          )}
          {(phase === "solved" || phase === "failed") && onNext && (
            <Button size="sm" variant={phase === "solved" || revealed ? "primary" : "secondary"} onClick={onNext}><SkipForward /> Next puzzle</Button>
          )}
        </div>

        {reviewing && (
          <p className="flex items-center gap-2 text-xs text-muted">
            <span className="font-mono text-sm text-fg">{ev ? formatEval(ev.cp, ev.mate) : "…"}</span>
            {evaluation.isFetching ? <><Loader2 className="size-3 animate-spin" /> Stockfish is evaluating…</> : ev ? `Stockfish, depth ${ev.depth || "—"}, White's point of view` : null}
            {evaluation.isError && <span className="text-error">Evaluation unavailable</span>}
          </p>
        )}

        {reviewing && explore && (
          <div className="space-y-2 rounded-xl border border-accent/40 bg-bg p-4">
            <div className="flex items-center justify-between gap-2">
              <p className="text-xs font-medium text-muted">Your exploration</p>
              <div className="flex gap-1">
                <Button size="sm" variant="ghost" onClick={undoExplore}><Undo2 /> Undo</Button>
                <Button size="sm" variant="secondary" onClick={() => setExplore(null)}>Back to solution</Button>
              </div>
            </div>
            <p className="font-mono text-sm leading-7">
              {explore.san.map((san, i) => (
                <span key={i}>
                  {movePrefix(explore.fens[0], i) && <span className="mr-1 text-subtle">{movePrefix(explore.fens[0], i)}</span>}
                  <span className={cn("mr-1.5 px-1", i === explore.san.length - 1 && "rounded bg-accent-soft text-accent")}>{san}</span>
                </span>
              ))}
            </p>
          </div>
        )}

        {reviewing && answer && (
          <div className="space-y-2 rounded-xl border border-border bg-bg p-4">
            <p className="text-xs font-medium text-muted">Solution and what follows</p>
            <p className="font-mono text-sm leading-7">
              {answer.san.map((san, i) => (
                <span key={i}>
                  {movePrefix(p.fen, i) && <span className="mr-1 text-subtle">{movePrefix(p.fen, i)}</span>}
                  <button
                    onClick={() => stepTo(i + 1)}
                    className={cn(
                      "mr-1.5 rounded px-1 hover:bg-elevated",
                      i < answer.keyPlies ? "font-semibold text-success" : "text-fg",
                      view === i + 1 && "bg-accent-soft text-accent",
                    )}
                  >
                    {san}
                  </button>
                </span>
              ))}
            </p>
            <p className="text-[11px] text-subtle">
              <span className="font-semibold text-success">Green</span> is the puzzle&apos;s answer; the rest is Stockfish&apos;s best play for both sides after it.
            </p>
            <div className="flex items-center gap-1">
              <Button size="icon" variant="ghost" aria-label="Previous move" onClick={() => stepTo((view ?? 0) - 1)} disabled={!viewing || view === 0}><StepBack /></Button>
              <Button
                size="icon"
                variant="ghost"
                aria-label={playing ? "Pause" : "Play line"}
                onClick={() => (playing ? setPlaying(false) : (setView(view == null || view >= lastStep ? 0 : view), setPlaying(true)))}
              >
                {playing ? <Pause /> : <Play />}
              </Button>
              <Button size="icon" variant="ghost" aria-label="Next move" onClick={() => stepTo((view ?? 0) + 1)} disabled={viewing && view >= lastStep}><StepForward /></Button>
              {viewing && view > 0 && <span className="ml-1 text-xs text-subtle">move {view} of {lastStep}</span>}
            </div>
          </div>
        )}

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
        </div>
      </div>
    </div>
  );
}
