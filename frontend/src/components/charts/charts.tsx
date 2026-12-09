"use client";

import { useState } from "react";
import { cn } from "@/lib/format";

/**
 * Minimal single-series SVG charts. Conventions (see dataviz guidance):
 * one measure per chart (never dual axes), thin marks, recessive grid,
 * hover tooltips, text in text colours, a title naming the series.
 */

interface Point {
  label: string;
  value: number | null;
  detail?: string;
}

const W = 600;
const PAD = { l: 36, r: 12, t: 12, b: 24 };

function niceMax(v: number) {
  if (v <= 0) return 1;
  const p = Math.pow(10, Math.floor(Math.log10(v)));
  const n = v / p;
  return (n <= 1 ? 1 : n <= 2 ? 2 : n <= 5 ? 5 : 10) * p;
}

function Tooltip({ x, y, children }: { x: number; y: number; children: React.ReactNode }) {
  return (
    <div
      className="pointer-events-none absolute z-10 -translate-x-1/2 -translate-y-full rounded-md border border-border bg-elevated px-2 py-1 text-[11px] whitespace-nowrap text-fg shadow-lg"
      style={{ left: `${x}%`, top: `${y}%` }}
    >
      {children}
    </div>
  );
}

export function LineChart({
  points,
  height = 160,
  unit = "",
  max,
  className,
  ariaLabel,
}: {
  points: Point[];
  height?: number;
  unit?: string;
  max?: number;
  className?: string;
  ariaLabel: string;
}) {
  const [hover, setHover] = useState<number | null>(null);
  const vals = points.map((p) => p.value).filter((v): v is number => v != null);
  const top = max ?? niceMax(Math.max(...vals, 0) * 1.1);
  const iw = W - PAD.l - PAD.r;
  const ih = height - PAD.t - PAD.b;
  const x = (i: number) => PAD.l + (points.length <= 1 ? iw / 2 : (i * iw) / (points.length - 1));
  const y = (v: number) => PAD.t + ih - (v / top) * ih;
  const path = points
    .map((p, i) => (p.value == null ? null : `${x(i)},${y(p.value)}`))
    .filter(Boolean)
    .join(" L ");
  const ticks = [0, top / 2, top];
  return (
    <div className={cn("relative", className)}>
      <svg viewBox={`0 0 ${W} ${height}`} className="w-full" role="img" aria-label={ariaLabel} onMouseLeave={() => setHover(null)}>
        {ticks.map((t) => (
          <g key={t}>
            <line x1={PAD.l} x2={W - PAD.r} y1={y(t)} y2={y(t)} stroke="var(--color-border)" />
            <text x={PAD.l - 6} y={y(t) + 3} textAnchor="end" className="fill-subtle font-mono text-[10px]">
              {Math.round(t * 10) / 10}
            </text>
          </g>
        ))}
        {path && <path d={`M ${path}`} fill="none" stroke="var(--color-accent)" strokeWidth={2} strokeLinejoin="round" strokeLinecap="round" />}
        {points.map((p, i) =>
          p.value == null ? null : (
            <circle key={i} cx={x(i)} cy={y(p.value)} r={hover === i ? 5 : 3.5} fill="var(--color-accent)" stroke="var(--color-surface)" strokeWidth={2} />
          ),
        )}
        {points.map((p, i) => (
          <text key={"l" + i} x={x(i)} y={height - 6} textAnchor="middle" className="fill-subtle text-[10px]">
            {p.label}
          </text>
        ))}
        {points.map((_, i) => (
          <rect
            key={"h" + i}
            x={x(i) - iw / Math.max(points.length, 1) / 2}
            y={PAD.t}
            width={iw / Math.max(points.length, 1)}
            height={ih}
            fill="transparent"
            onMouseEnter={() => setHover(i)}
          />
        ))}
        {hover != null && <line x1={x(hover)} x2={x(hover)} y1={PAD.t} y2={PAD.t + ih} stroke="var(--color-border-strong)" />}
      </svg>
      {hover != null && points[hover].value != null && (
        <Tooltip x={(x(hover) / W) * 100} y={(y(points[hover].value!) / height) * 100 - 4}>
          <span className="font-mono">{points[hover].value}{unit}</span>
          {points[hover].detail && <span className="ml-1.5 text-muted">{points[hover].detail}</span>}
        </Tooltip>
      )}
    </div>
  );
}

export function BarChart({
  points,
  height = 160,
  unit = "",
  max,
  className,
  ariaLabel,
}: {
  points: Point[];
  height?: number;
  unit?: string;
  max?: number;
  className?: string;
  ariaLabel: string;
}) {
  const [hover, setHover] = useState<number | null>(null);
  const vals = points.map((p) => p.value ?? 0);
  const top = max ?? niceMax(Math.max(...vals, 0) * 1.1);
  const iw = W - PAD.l - PAD.r;
  const ih = height - PAD.t - PAD.b;
  const slot = iw / Math.max(points.length, 1);
  const bw = Math.min(36, slot * 0.6);
  const y = (v: number) => PAD.t + ih - (v / top) * ih;
  return (
    <div className={cn("relative", className)}>
      <svg viewBox={`0 0 ${W} ${height}`} className="w-full" role="img" aria-label={ariaLabel} onMouseLeave={() => setHover(null)}>
        {[0, top / 2, top].map((t) => (
          <g key={t}>
            <line x1={PAD.l} x2={W - PAD.r} y1={y(t)} y2={y(t)} stroke="var(--color-border)" />
            <text x={PAD.l - 6} y={y(t) + 3} textAnchor="end" className="fill-subtle font-mono text-[10px]">
              {Math.round(t * 10) / 10}
            </text>
          </g>
        ))}
        {points.map((p, i) => {
          const v = p.value ?? 0;
          const cx = PAD.l + slot * i + slot / 2;
          const h = Math.max(0, (v / top) * ih);
          const r = Math.min(4, h / 2);
          const x0 = cx - bw / 2;
          const yTop = PAD.t + ih - h;
          // rounded data-end, square baseline
          const d = h <= 0 ? "" : `M ${x0} ${PAD.t + ih} L ${x0} ${yTop + r} Q ${x0} ${yTop} ${x0 + r} ${yTop} L ${x0 + bw - r} ${yTop} Q ${x0 + bw} ${yTop} ${x0 + bw} ${yTop + r} L ${x0 + bw} ${PAD.t + ih} Z`;
          return (
            <g key={i} onMouseEnter={() => setHover(i)}>
              <rect x={PAD.l + slot * i} y={PAD.t} width={slot} height={ih} fill="transparent" />
              {d && <path d={d} fill="var(--color-accent)" opacity={hover == null || hover === i ? 1 : 0.55} />}
              <text x={cx} y={height - 6} textAnchor="middle" className="fill-subtle text-[10px]">
                {p.label}
              </text>
            </g>
          );
        })}
      </svg>
      {hover != null && (
        <Tooltip
          x={((PAD.l + slot * hover + slot / 2) / W) * 100}
          y={(y(points[hover].value ?? 0) / height) * 100 - 4}
        >
          <span className="font-mono">{points[hover].value ?? "—"}{unit}</span>
          {points[hover].detail && <span className="ml-1.5 text-muted">{points[hover].detail}</span>}
        </Tooltip>
      )}
    </div>
  );
}

/** Horizontal bars for a breakdown (e.g. errors per 100 moves by phase). Values are labelled in text ink. */
export function BreakdownBars({
  rows,
  unit = "",
  className,
}: {
  rows: { label: string; value: number; detail?: string; highlight?: boolean }[];
  unit?: string;
  className?: string;
}) {
  const top = niceMax(Math.max(...rows.map((r) => r.value), 0));
  return (
    <div className={cn("space-y-3", className)}>
      {rows.map((r) => (
        <div key={r.label} className="grid grid-cols-[96px_1fr_auto] items-center gap-3 text-xs">
          <span className="truncate text-muted">{r.label}</span>
          <div className="h-2 overflow-hidden rounded-full bg-elevated" title={r.detail}>
            <div
              className="h-full rounded-full"
              style={{ width: `${top ? (r.value / top) * 100 : 0}%`, background: r.highlight ? "var(--color-warning)" : "var(--color-accent)" }}
            />
          </div>
          <span className="w-16 text-right font-mono text-fg">
            {r.value}
            {unit}
          </span>
        </div>
      ))}
    </div>
  );
}
