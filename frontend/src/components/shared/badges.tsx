import { Badge } from "@/components/ui/badge";
import { classificationMeta, cn, confidenceMeta, trendMeta } from "@/lib/format";
import type { AnalysisStatus, Classification, Confidence, PatternStatus, Trend } from "@/lib/types";

export function ClassificationBadge({ value, className }: { value: Classification; className?: string }) {
  const m = classificationMeta[value];
  return (
    <Badge className={cn("font-mono", className)} style={{ color: m.color, background: "color-mix(in srgb, " + m.color + " 14%, transparent)" }}>
      {m.symbol !== "★" && m.symbol !== "✓" ? m.symbol + " " : ""}
      {m.label}
    </Badge>
  );
}

export function ConfidenceBadge({ value }: { value: Confidence }) {
  const m = confidenceMeta[value];
  return <Badge className={m.cls}>{m.label}</Badge>;
}

export function StatusBadge({ status }: { status: PatternStatus }) {
  return status === "ESTABLISHED" ? (
    <Badge className="bg-warning-soft text-warning">Recurring</Badge>
  ) : (
    <Badge className="bg-elevated text-subtle">Monitoring</Badge>
  );
}

export function TrendBadge({ value }: { value: Trend }) {
  const m = trendMeta[value];
  return <Badge className={m.cls}>{m.label}</Badge>;
}

export function AnalysisStatusBadge({ status }: { status: AnalysisStatus }) {
  const map: Record<AnalysisStatus, { label: string; cls: string }> = {
    NONE: { label: "Not analysed", cls: "" },
    QUEUED: { label: "Queued", cls: "bg-accent-soft text-accent" },
    RUNNING: { label: "Analysing…", cls: "bg-accent-soft text-accent" },
    DONE: { label: "Analysed", cls: "bg-success-soft text-success" },
    FAILED: { label: "Analysis failed", cls: "bg-error-soft text-error" },
  };
  return <Badge className={map[status].cls}>{map[status].label}</Badge>;
}

export function OutcomeBadge({ outcome }: { outcome: "WIN" | "LOSS" | "DRAW" | "UNKNOWN" }) {
  const map = {
    WIN: { label: "Win", cls: "bg-success-soft text-success" },
    LOSS: { label: "Loss", cls: "bg-error-soft text-error" },
    DRAW: { label: "Draw", cls: "bg-elevated text-muted" },
    UNKNOWN: { label: "—", cls: "bg-elevated text-subtle" },
  };
  return <Badge className={map[outcome].cls}>{map[outcome].label}</Badge>;
}

/** Labels content that comes from Stockfish vs. the AI coach, so the two are never confused. */
export function SourceLabel({ source }: { source: "engine" | "rules" | "ai" }) {
  const map = {
    engine: { label: "Stockfish", cls: "text-accent" },
    rules: { label: "Rule-based", cls: "text-muted" },
    ai: { label: "AI coach", cls: "text-warning" },
  };
  return (
    <span className={cn("font-mono text-[10px] uppercase tracking-wider", map[source].cls)}>{map[source].label}</span>
  );
}
