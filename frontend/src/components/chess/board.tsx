"use client";

import { Chessboard, type PieceDropHandlerArgs } from "react-chessboard";
import { evalForChart, formatEval } from "@/lib/format";

export const boardColors = {
  light: "#b9c3d1",
  dark: "#5a6a82",
};

export interface BoardArrow {
  from: string;
  to: string;
  color?: string;
}

/** Thin, themed wrapper around react-chessboard. */
export function ChessBoard({
  fen,
  orientation = "white",
  arrows = [],
  highlights = {},
  showCoordinates = true,
  onDrop,
  draggable = false,
  id = "board",
}: {
  fen: string;
  orientation?: "white" | "black";
  arrows?: BoardArrow[];
  highlights?: Record<string, string>;
  showCoordinates?: boolean;
  onDrop?: (from: string, to: string, piece: string) => boolean;
  draggable?: boolean;
  id?: string;
}) {
  const squareStyles = Object.fromEntries(
    Object.entries(highlights).map(([sq, color]) => [sq, { background: color }]),
  );
  return (
    <div className="aspect-square w-full overflow-hidden rounded-xl border border-border">
      <Chessboard
        options={{
          id,
          position: fen,
          boardOrientation: orientation,
          allowDragging: draggable,
          showNotation: showCoordinates,
          animationDurationInMs: 180,
          lightSquareStyle: { backgroundColor: boardColors.light },
          darkSquareStyle: { backgroundColor: boardColors.dark },
          squareStyles,
          arrows: arrows.map((a) => ({ startSquare: a.from, endSquare: a.to, color: a.color ?? "rgba(52,199,89,0.85)" })),
          onPieceDrop: onDrop
            ? ({ sourceSquare, targetSquare, piece }: PieceDropHandlerArgs) =>
                targetSquare ? onDrop(sourceSquare, targetSquare, piece.pieceType) : false
            : undefined,
        }}
      />
    </div>
  );
}

/** Vertical evaluation bar (White's point of view). */
export function EvalBar({ cp, mate, orientation = "white" }: { cp: number | null; mate: number | null; orientation?: "white" | "black" }) {
  const v = evalForChart(cp, mate);
  const whiteShare = 50 + (Math.sign(v) * Math.min(Math.log1p(Math.abs(v)) / Math.log1p(10), 1) * 50);
  const flipped = orientation === "black";
  return (
    <div
      className="relative flex w-5 shrink-0 overflow-hidden rounded-md border border-border bg-[#1a1d23]"
      style={{ flexDirection: flipped ? "column" : "column-reverse" }}
      aria-label={`Evaluation ${formatEval(cp, mate)}`}
      title={`Stockfish evaluation ${formatEval(cp, mate)} (White's point of view)`}
    >
      <div className="bg-[#dfe5ee] transition-all duration-300" style={{ height: `${whiteShare}%` }} />
      <span
        className="absolute left-1/2 -translate-x-1/2 font-mono text-[8px] font-semibold"
        style={{ [v >= 0 !== flipped ? "bottom" : "top"]: 4, color: v >= 0 ? "#0b0d10" : "#dfe5ee" }}
      >
        {formatEval(cp, mate).replace("+", "")}
      </span>
    </div>
  );
}

export function uciToArrow(uci: string | null | undefined, color?: string): BoardArrow[] {
  if (!uci || uci.length < 4) return [];
  return [{ from: uci.slice(0, 2), to: uci.slice(2, 4), color }];
}
