import { clsx, type ClassValue } from "clsx";
import { twMerge } from "tailwind-merge";
import type { Classification, Confidence, Trend } from "./types";

/** The backend setting that enables the AI coach for its provider. */
export function coachKeyName(provider: string | undefined): string {
  return provider === "anthropic" ? "ANTHROPIC_API_KEY" : "GEMINI_API_KEY";
}

export function cn(...inputs: ClassValue[]) {
  return twMerge(clsx(inputs));
}

/** Formats a White-POV engine score: +1.24, -0.30, M3, -M2, or # for a finished mate. */
export function formatEval(cp: number | null | undefined, mate: number | null | undefined): string {
  if (mate != null) {
    if (mate === 0) return "#";
    return mate > 0 ? `M${mate}` : `-M${Math.abs(mate)}`;
  }
  if (cp == null) return "—";
  const v = cp / 100;
  return (v > 0 ? "+" : "") + v.toFixed(2);
}

/** Clamped White-POV value in pawns for charts (mates map to ±10). */
export function evalForChart(cp: number | null | undefined, mate: number | null | undefined): number {
  if (mate != null) {
    if (mate === 0) return (cp ?? 0) > 0 ? 10 : -10;
    return mate > 0 ? 10 : -10;
  }
  return Math.max(-10, Math.min(10, (cp ?? 0) / 100));
}

export function moveLabel(ply: number, san: string) {
  const n = Math.ceil(ply / 2);
  return ply % 2 === 1 ? `${n}. ${san}` : `${n}… ${san}`;
}

export function formatDate(d: string | null | undefined) {
  if (!d) return "Unknown date";
  const date = new Date(d.length === 10 ? d + "T00:00:00" : d);
  return date.toLocaleDateString(undefined, { year: "numeric", month: "short", day: "numeric" });
}

export function formatRelative(iso: string | null | undefined) {
  if (!iso) return "";
  const diff = Date.now() - new Date(iso).getTime();
  const min = Math.round(diff / 60000);
  if (min < 1) return "just now";
  if (min < 60) return `${min} min ago`;
  const h = Math.round(min / 60);
  if (h < 24) return `${h} h ago`;
  return formatDate(iso);
}

export function pct(v: number | null | undefined, digits = 1) {
  return v == null ? "—" : `${v.toFixed(digits)}%`;
}

export const classificationMeta: Record<Classification, { label: string; symbol: string; color: string; text: string }> = {
  BEST: { label: "Best", symbol: "★", color: "var(--color-best)", text: "text-best" },
  GOOD: { label: "Good", symbol: "✓", color: "var(--color-good)", text: "text-good" },
  INACCURACY: { label: "Inaccuracy", symbol: "?!", color: "var(--color-inaccuracy)", text: "text-inaccuracy" },
  MISTAKE: { label: "Mistake", symbol: "?", color: "var(--color-mistake)", text: "text-mistake" },
  BLUNDER: { label: "Blunder", symbol: "??", color: "var(--color-blunder)", text: "text-blunder" },
};

export const confidenceMeta: Record<Confidence, { label: string; cls: string }> = {
  HIGH: { label: "High confidence", cls: "bg-success-soft text-success" },
  MEDIUM: { label: "Medium confidence", cls: "bg-accent-soft text-accent" },
  LOW: { label: "Low confidence", cls: "bg-elevated text-muted" },
};

export const trendMeta: Record<Trend, { label: string; cls: string }> = {
  IMPROVING: { label: "Improving", cls: "bg-success-soft text-success" },
  STABLE: { label: "Stable", cls: "bg-elevated text-muted" },
  WORSENING: { label: "Needs attention", cls: "bg-error-soft text-error" },
  INSUFFICIENT_DATA: { label: "Not enough data", cls: "bg-elevated text-subtle" },
};

export function titleCase(s: string | null | undefined) {
  if (!s) return "";
  return s.charAt(0) + s.slice(1).toLowerCase().replace(/_/g, " ");
}

export const tagLabels: Record<string, string> = {
  HUNG_PIECE: "Hung piece",
  OVERLOOKED_THREAT: "Overlooked threat",
  MISSED_TACTIC: "Missed tactic",
  ALLOWED_MATE: "Allowed mate",
  MISSED_MATE: "Missed mate",
  QUIET_ERROR: "Strategic error",
};
