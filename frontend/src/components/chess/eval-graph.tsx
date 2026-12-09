"use client";

import { useState } from "react";
import { classificationMeta, evalForChart, formatEval, moveLabel } from "@/lib/format";
import type { MoveAnalysis } from "@/lib/types";

const W = 800;
const H = 140;
const MID = H / 2;

/**
 * Stockfish evaluation over the game (White's point of view, clamped to ±10).
 * The area above the zero line is White's advantage. Click a point to jump to that move.
 */
export function EvalGraph({
  moves,
  initialCp,
  initialMate,
  currentPly,
  onSelect,
}: {
  moves: MoveAnalysis[];
  initialCp: number | null;
  initialMate: number | null;
  currentPly: number;
  onSelect: (ply: number) => void;
}) {
  const [hover, setHover] = useState<number | null>(null);
  const values = [evalForChart(initialCp, initialMate), ...moves.map((m) => evalForChart(m.evalAfterCp, m.mateAfter))];
  const n = values.length;
  const x = (i: number) => (n <= 1 ? 0 : (i / (n - 1)) * W);
  // compress large evaluations so small swings stay visible
  const y = (v: number) => MID - (Math.sign(v) * Math.log1p(Math.abs(v)) / Math.log1p(10)) * (MID - 6);
  const line = values.map((v, i) => `${x(i)},${y(v)}`).join(" L ");
  const area = `M 0,${MID} L ${line} L ${W},${MID} Z`;
  const marked = moves.filter((m) => m.classification === "MISTAKE" || m.classification === "BLUNDER");
  const hv = hover != null ? values[hover] : null;
  const hm = hover != null && hover > 0 ? moves[hover - 1] : null;

  return (
    <div className="relative">
      <svg
        viewBox={`0 0 ${W} ${H}`}
        className="h-28 w-full cursor-pointer sm:h-32"
        preserveAspectRatio="none"
        role="img"
        aria-label="Stockfish evaluation graph from White's point of view"
        onMouseLeave={() => setHover(null)}
        onMouseMove={(e) => {
          const rect = (e.currentTarget as SVGSVGElement).getBoundingClientRect();
          const i = Math.round(((e.clientX - rect.left) / rect.width) * (n - 1));
          setHover(Math.max(0, Math.min(n - 1, i)));
        }}
        onClick={() => hover != null && onSelect(hover)}
      >
        <rect x={0} y={0} width={W} height={H} fill="#0e1014" />
        <clipPath id="eval-top">
          <rect x={0} y={0} width={W} height={MID} />
        </clipPath>
        <path d={area} fill="#c9d1dc" opacity={0.85} clipPath="url(#eval-top)" />
        <line x1={0} x2={W} y1={MID} y2={MID} stroke="var(--color-border-strong)" />
        <path d={`M ${line}`} fill="none" stroke="#c9d1dc" strokeWidth={1.5} vectorEffect="non-scaling-stroke" />
        {marked.map((m) => (
          <circle
            key={m.ply}
            cx={x(m.ply)}
            cy={y(values[m.ply])}
            r={4}
            fill={classificationMeta[m.classification].color}
            stroke="#0e1014"
            strokeWidth={2}
            vectorEffect="non-scaling-stroke"
          />
        ))}
        <line x1={x(currentPly)} x2={x(currentPly)} y1={0} y2={H} stroke="var(--color-accent)" strokeWidth={2} vectorEffect="non-scaling-stroke" />
        {hover != null && <line x1={x(hover)} x2={x(hover)} y1={0} y2={H} stroke="var(--color-muted)" vectorEffect="non-scaling-stroke" />}
      </svg>
      {hover != null && hv != null && (
        <div
          className="pointer-events-none absolute top-1 z-10 -translate-x-1/2 rounded-md border border-border bg-elevated px-2 py-1 text-[11px] whitespace-nowrap shadow-lg"
          style={{ left: `${Math.min(92, Math.max(8, (x(hover) / W) * 100))}%` }}
        >
          {hm ? (
            <>
              <span className="font-mono">{moveLabel(hm.ply, hm.san)}</span>
              <span className="ml-2 font-mono text-muted">{formatEval(hm.evalAfterCp, hm.mateAfter)}</span>
              {hm.classification !== "BEST" && hm.classification !== "GOOD" && (
                <span className="ml-2" style={{ color: classificationMeta[hm.classification].color }}>
                  {classificationMeta[hm.classification].label}
                </span>
              )}
            </>
          ) : (
            <span className="font-mono text-muted">Start {formatEval(initialCp, initialMate)}</span>
          )}
        </div>
      )}
    </div>
  );
}
