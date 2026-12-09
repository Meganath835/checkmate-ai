"use client";

import { Chess } from "chess.js";
import { Lightbulb, Pause, Play, StepBack, StepForward, TriangleAlert, X } from "lucide-react";
import { SourceLabel } from "@/components/shared/badges";
import { Button } from "@/components/ui/button";
import { cn, formatEval } from "@/lib/format";
import type { EngineLine, MoveExplanation } from "@/lib/types";

/** FEN after each step of a UCI line: index 0 is the start position. Stops at the first illegal move. */
export function lineFens(startFen: string, uci: string[]): string[] {
  const chess = new Chess(startFen);
  const fens = [chess.fen()];
  for (const m of uci) {
    try {
      chess.move({ from: m.slice(0, 2), to: m.slice(2, 4), promotion: m.length > 4 ? m[4] : undefined });
    } catch {
      break;
    }
    fens.push(chess.fen());
  }
  return fens;
}

/** Move-number prefix for the i-th move of a line that starts at the given ply (1-based ply of its first move). */
function prefix(startPly: number, i: number): string {
  const ply = startPly + i;
  const moveNo = Math.ceil(ply / 2);
  const white = ply % 2 === 1;
  if (white) return `${moveNo}.`;
  return i === 0 ? `${moveNo}…` : "";
}

export function MoveExplanationPanel({ explanation }: { explanation: MoveExplanation }) {
  return (
    <div className="space-y-2 rounded-lg border border-border bg-bg p-3 text-sm leading-relaxed">
      <div className="flex items-center justify-between">
        <span className="text-xs font-semibold text-fg">In plain English</span>
        <SourceLabel source="rules" />
      </div>
      <p className="flex gap-2 text-muted">
        <TriangleAlert className="mt-0.5 size-4 shrink-0 text-warning" />
        <span>{explanation.problem}</span>
      </p>
      {explanation.better && (
        <p className="flex gap-2 text-muted">
          <Lightbulb className="mt-0.5 size-4 shrink-0 text-success" />
          <span>{explanation.better}</span>
        </p>
      )}
    </div>
  );
}

export interface ActiveVariation {
  rank: number;
  step: number;
}

/**
 * Stockfish's candidate lines plus the line that follows the move actually played.
 * Clicking a line (or any move in it) replays that scenario on the board.
 */
export function EngineLines({
  lines, playedLine, playedIsBest, startPly, active, playing, onSelect, onStep, onTogglePlay, onClose,
}: {
  lines: EngineLine[];
  playedLine: EngineLine | null;
  playedIsBest: boolean;
  startPly: number;
  active: ActiveVariation | null;
  playing: boolean;
  onSelect: (rank: number, step: number) => void;
  onStep: (delta: number) => void;
  onTogglePlay: () => void;
  onClose: () => void;
}) {
  const rows = [...lines];
  if (playedLine && !playedIsBest) rows.push(playedLine);
  if (rows.length === 0) return null;
  const activeLine = active ? rows.find((l) => l.rank === active.rank) : undefined;

  return (
    <div className="space-y-2">
      <div className="flex items-center justify-between">
        <span className="text-xs font-semibold">Engine lines</span>
        <span className="text-[10px] text-subtle">Click a line to play it out on the board</span>
      </div>
      <div className="space-y-1.5">
        {rows.map((line) => {
          const isActive = active?.rank === line.rank;
          const played = line.rank === 0;
          return (
            <div
              key={line.rank}
              role="button"
              tabIndex={0}
              onClick={() => onSelect(line.rank, isActive ? active.step : 1)}
              onKeyDown={(e) => { if (e.key === "Enter") onSelect(line.rank, 1); }}
              className={cn(
                "cursor-pointer rounded-lg border px-2.5 py-2 text-xs transition-colors",
                isActive ? "border-accent bg-accent-soft" : "border-border bg-bg hover:bg-elevated",
              )}
            >
              <div className="mb-1 flex items-center gap-2">
                <span className={cn("rounded px-1.5 py-0.5 font-mono text-[11px] font-semibold",
                  played ? "bg-error-soft text-error" : "bg-elevated text-fg")}>
                  {formatEval(line.evalCp, line.mate)}
                </span>
                <span className="text-[11px] text-subtle">{played ? "What happens after the game move" : line.rank === 1 ? "Best" : `Option ${line.rank}`}</span>
              </div>
              <p className="flex flex-wrap gap-x-1 gap-y-0.5 font-mono leading-5">
                {line.san.map((san, i) => (
                  <button
                    key={i}
                    type="button"
                    onClick={(e) => { e.stopPropagation(); onSelect(line.rank, i + 1); }}
                    className={cn("rounded px-0.5 hover:bg-elevated",
                      i === 0 && "font-semibold " + (played ? "text-error" : "text-success"),
                      isActive && active.step === i + 1 && "bg-accent text-white")}
                  >
                    <span className="text-subtle">{prefix(startPly, i)}</span>{san}
                  </button>
                ))}
              </p>
            </div>
          );
        })}
      </div>
      {activeLine && active && (
        <div className="flex items-center justify-between rounded-lg bg-bg px-2 py-1.5">
          <div className="flex gap-1">
            <Button size="icon" variant="ghost" aria-label="Previous move in line" onClick={() => onStep(-1)} disabled={active.step <= 0}><StepBack /></Button>
            <Button size="icon" variant="ghost" aria-label={playing ? "Pause" : "Play line"} onClick={onTogglePlay}>{playing ? <Pause /> : <Play />}</Button>
            <Button size="icon" variant="ghost" aria-label="Next move in line" onClick={() => onStep(1)} disabled={active.step >= activeLine.san.length}><StepForward /></Button>
          </div>
          <span className="font-mono text-[11px] text-muted">{active.step}/{activeLine.san.length}</span>
          <Button size="sm" variant="ghost" onClick={onClose}><X /> Back to game</Button>
        </div>
      )}
    </div>
  );
}
