"use client";

import { BrainCircuit, ChevronDown, Clock, ExternalLink, Info } from "lucide-react";
import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { Suspense, useState, type ReactNode } from "react";
import { BarChart, BreakdownBars, LineChart } from "@/components/charts/charts";
import { ClassificationBadge, ConfidenceBadge, SourceLabel, StatusBadge, TrendBadge } from "@/components/shared/badges";
import { PageHeader, SectionTitle, StatCard } from "@/components/shared/page";
import { EmptyState, ErrorState, LoadingCards } from "@/components/shared/states";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Skeleton } from "@/components/ui/form";
import { cn, formatDate, pct, tagLabels, titleCase } from "@/lib/format";
import { useIntelligence, usePatternDetail, useProgress } from "@/lib/queries";
import type { Pattern, Progress, WeaknessTrend } from "@/lib/types";

function InsightsInner() {
  const { data, isLoading, error, refetch } = useIntelligence();
  const progress = useProgress();
  const trends = new Map((progress.data?.weaknesses ?? []).map((w) => [w.patternId, w]));
  const initial = useSearchParams().get("pattern");
  const [open, setOpen] = useState<number | null>(initial ? Number(initial) : null);

  if (isLoading) return <><PageHeader title="Insights" /><LoadingCards count={3} /></>;
  if (error || !data) return <><PageHeader title="Insights" /><ErrorState error={error} onRetry={() => refetch()} /></>;

  return (
    <>
      <PageHeader
        title="Insights"
        description="What keeps going wrong across your analysed games, the positions that prove it, and whether it is getting better."
      />

      {data.movesAnalyzed === 0 ? (
        <EmptyState
          icon={BrainCircuit}
          title="No analysed games yet"
          description={data.gamesImported > 0
            ? "Your games are imported. Once Stockfish has analysed them (and your side is known), patterns will appear here."
            : "Import and analyse a few games to build your player profile."}
          action={<Button asChild><Link href={data.gamesImported > 0 ? "/games" : "/import"}>{data.gamesImported > 0 ? "Go to games" : "Import games"}</Link></Button>}
        />
      ) : (
        <div className="space-y-8">
          <div className="grid grid-cols-2 gap-4 lg:grid-cols-4">
            <StatCard label="Games in profile" value={data.gamesAnalyzed} hint={`${data.movesAnalyzed} of your moves`} />
            <StatCard label="Average accuracy" value={pct(data.avgAccuracy)} />
            <StatCard label="Errors / 100 moves" value={data.errorsPer100.toFixed(1)} hint="mistakes + blunders" />
            <StatCard label="Blunders / 100 moves" value={data.blundersPer100.toFixed(1)} />
          </div>
          {data.gamesNeedingSide > 0 && (
            <p className="text-sm text-muted">
              {data.gamesNeedingSide} game(s) are excluded because your side is unknown. <Link className="text-accent hover:underline" href="/games?filter=NEEDS_SIDE">Assign them</Link>.
            </p>
          )}

          <section>
            <SectionTitle aside={<SourceLabel source="rules" />}>Recurring weaknesses</SectionTitle>
            {data.established.length === 0 ? (
              <Card><CardContent className="text-sm text-muted">
                No pattern is established yet. A weakness is only reported once it appears in at least three different games
                {data.gamesAnalyzed < 3 ? ` — you have ${data.gamesAnalyzed} analysed game(s) so far.` : "."}
              </CardContent></Card>
            ) : (
              <div className="space-y-3">
                {data.established.map((p) => <PatternCard key={p.id} p={p} trend={trends.get(p.id)} trendState={progress.isLoading ? "loading" : progress.error ? "error" : "ready"} open={open === p.id} onToggle={() => setOpen(open === p.id ? null : p.id)} />)}
              </div>
            )}
          </section>

          <section id="trends" className="scroll-mt-20 space-y-6">
            <SectionTitle>Your game over time</SectionTitle>
            <GameTrends progress={progress.data} loading={progress.isLoading} />
          <div className="grid gap-6 lg:grid-cols-2">
            <section>
              <h3 className="mb-3 text-sm font-medium text-muted">Errors by game phase</h3>
              <Card><CardContent>
                <BreakdownBars
                  unit=""
                  rows={data.phases.map((r) => ({
                    label: titleCase(r.key),
                    value: r.errorRate,
                    detail: `${r.moves} moves · ${r.mistakes} mistakes · ${r.blunders} blunders · accuracy ${pct(r.avgAccuracy)}`,
                    highlight: data.established.some((p) => p.code === "PHASE:" + r.key),
                  }))}
                />
                <BreakdownTable rows={data.phases} />
                <p className="mt-3 text-xs text-subtle">Mistakes + blunders per 100 of your moves in each phase.</p>
              </CardContent></Card>
            </section>
            <section>
              <h3 className="mb-3 text-sm font-medium text-muted">Errors by piece moved</h3>
              <Card><CardContent>
                <BreakdownBars
                  rows={data.pieces.map((r) => ({
                    label: titleCase(r.key),
                    value: r.errorRate,
                    detail: `${r.moves} moves`,
                    highlight: data.established.some((p) => p.code === "PIECE:" + r.key),
                  }))}
                />
                <BreakdownTable rows={data.pieces} />
                <p className="mt-3 text-xs text-subtle">Mistakes + blunders per 100 moves made with each piece.</p>
              </CardContent></Card>
            </section>
          </div>

          <section>
            <h3 className="mb-3 text-sm font-medium text-muted">Time pressure</h3>
            <Card><CardContent className="flex items-start gap-3 text-sm">
              <Clock className="mt-0.5 size-4 shrink-0 text-muted" />
              {data.timePressure == null ? (
                <p className="text-muted">No reliable clock data in your analysed games, so time-pressure correlation is not computed. PGN exports with <span className="font-mono">[%clk]</span> comments enable it.</p>
              ) : (
                <div>
                  <p>
                    Under time pressure you made <span className="font-mono">{data.timePressure.pressureErrorRate ?? "—"}</span> errors per 100 moves
                    ({data.timePressure.pressureMoves} moves), versus <span className="font-mono">{data.timePressure.normalErrorRate ?? "—"}</span> otherwise
                    ({data.timePressure.normalMoves} moves).
                  </p>
                  <p className="mt-1 text-xs text-subtle">From {data.timePressure.gamesWithClock} games with clock data. Low clock = under 10% of base time (10–60 s).</p>
                </div>
              )}
            </CardContent></Card>
          </section>

          </section>

          <section>
            <SectionTitle aside={progress.data && <TrendBadge value={progress.data.puzzles.trend} />}>Training</SectionTitle>
            <PuzzleProgress progress={progress.data} loading={progress.isLoading} />
          </section>

          {data.emerging.length > 0 && (
            <section>
              <SectionTitle>Emerging signals <span className="font-normal text-subtle">· seen in two games, not yet a pattern</span></SectionTitle>
              <div className="space-y-3">
                {data.emerging.map((p) => <PatternCard key={p.id} p={p} trend={trends.get(p.id)} trendState={progress.isLoading ? "loading" : progress.error ? "error" : "ready"} open={open === p.id} onToggle={() => setOpen(open === p.id ? null : p.id)} />)}
              </div>
            </section>
          )}

          <section>
            <SectionTitle>Profile history</SectionTitle>
            <ProfileHistory progress={progress.data} loading={progress.isLoading} />
          </section>

          <details className="rounded-[var(--radius-card)] border border-border bg-surface px-5 py-4 text-sm">
            <summary className="flex cursor-pointer items-center gap-2 font-medium"><Info className="size-4 text-muted" /> How patterns and trends are measured</summary>
            <div className="mt-3 space-y-2 text-muted">
              <p>Every move is evaluated by Stockfish. Mistakes and blunders are then labelled with transparent rules: a piece left en prise, a threat that was already on the board, a missed forcing move (capture, check or promotion), an allowed or missed forced mate, or otherwise a strategic (quiet) error.</p>
              <p>A pattern is <em>recurring</em> only when it appears in 3+ different games; 2 games make an emerging signal; single mistakes are never reported. Rates are per 100 opportunities so they stay comparable as you import more games. Phase and piece patterns must also be at least 1.5× your own baseline.</p>
              <p>Confidence: high needs 6+ supporting games out of 10+ analysed; medium needs 4+ out of 6+; otherwise low.</p>
              {progress.data && <p>{progress.data.method}</p>}
            </div>
          </details>
        </div>
      )}
    </>
  );
}

function BreakdownTable({ rows }: { rows: { key: string; moves: number; mistakes: number; blunders: number }[] }) {
  return (
    <table className="mt-4 w-full text-xs">
      <caption className="sr-only">Breakdown table</caption>
      <thead><tr className="text-left text-subtle"><th className="font-normal">Group</th><th className="text-right font-normal">Moves</th><th className="text-right font-normal">Mistakes</th><th className="text-right font-normal">Blunders</th></tr></thead>
      <tbody className="font-mono">
        {rows.map((r) => (
          <tr key={r.key} className="border-t border-border"><td className="py-1 font-sans text-muted">{titleCase(r.key)}</td><td className="text-right">{r.moves}</td><td className="text-right">{r.mistakes}</td><td className="text-right">{r.blunders}</td></tr>
        ))}
      </tbody>
    </table>
  );
}

function PatternCard({
  p, trend, trendState, open, onToggle,
}: {
  p: Pattern;
  trend?: WeaknessTrend;
  trendState: "loading" | "error" | "ready";
  open: boolean;
  onToggle: () => void;
}) {
  return (
    <Card className={cn(open && "border-border-strong")}>
      <button className="w-full px-5 py-4 text-left" onClick={onToggle} aria-expanded={open}>
        <div className="flex flex-wrap items-center gap-2">
          <span className="text-sm font-semibold">{p.title}</span>
          <StatusBadge status={p.status} />
          <ConfidenceBadge value={p.confidence} />
          <span className="ml-auto"><ChevronDown className={cn("size-4 text-muted transition-transform", open && "rotate-180")} /></span>
        </div>
        <p className="mt-1.5 text-sm text-muted">{p.description}</p>
        <div className="mt-3 flex flex-wrap gap-x-5 gap-y-1 text-xs text-subtle">
          <span><span className="font-mono text-fg">{p.occurrences}</span> occurrences</span>
          <span><span className="font-mono text-fg">{p.distinctGames}</span> games</span>
          <span><span className="font-mono text-fg">{p.rate}</span> {p.rateUnit}{p.baselineRate != null && <> (baseline <span className="font-mono">{p.baselineRate}</span>)</>}</span>
          {p.firstSeenDate && <span>First {formatDate(p.firstSeenDate)} · latest {formatDate(p.lastSeenDate)}</span>}
        </div>
        <TrendRow trend={trend} state={trendState} />
      </button>
      {open && <PatternEvidence id={p.id} />}
    </Card>
  );
}

function PatternEvidence({ id }: { id: number }) {
  const { data, isLoading, error } = usePatternDetail(id);
  if (isLoading) return <div className="px-5 pb-5"><Skeleton className="h-24 w-full" /></div>;
  if (error || !data) return <div className="px-5 pb-5"><ErrorState error={error} /></div>;
  return (
    <div className="border-t border-border px-5 py-4">
      <div className="mb-2 flex items-center justify-between">
        <p className="text-xs font-medium text-muted">Supporting positions</p>
        <Button size="sm" variant="ghost" asChild><Link href={`/training?pattern=${encodeURIComponent(data.pattern.code)}`}>Practise this</Link></Button>
      </div>
      <ul className="divide-y divide-border text-xs">
        {data.evidence.map((e) => (
          <li key={`${e.gameId}-${e.ply}`} className="flex flex-wrap items-center gap-x-3 gap-y-1 py-2">
            <Link href={`/games/${e.gameId}?ply=${e.ply}`} className="inline-flex items-center gap-1 font-mono text-accent hover:underline">
              {e.moveNumber}{e.color === "WHITE" ? "." : "…"} {e.san} <ExternalLink className="size-3" />
            </Link>
            <ClassificationBadge value={e.classification} />
            {e.bestMoveSan && <span className="text-subtle">best <span className="font-mono text-success">{e.bestMoveSan}</span></span>}
            <span className="text-subtle">vs {e.opponent ?? "?"} · {formatDate(e.date)} · {titleCase(e.phase)}</span>
            <span className="text-subtle">{e.tags.split(",").filter(Boolean).map((t) => tagLabels[t] ?? t).join(", ")}</span>
          </li>
        ))}
      </ul>
      {data.history.length > 1 && (
        <p className="mt-3 text-xs text-subtle">
          Tracked since {formatDate(data.history[0].computedAt)}: rate {data.history[0].rate} → {data.history[data.history.length - 1].rate} {data.pattern.rateUnit} as games were added ({data.history[0].gamesAnalyzed} → {data.history[data.history.length - 1].gamesAnalyzed} games).
        </p>
      )}
    </div>
  );
}

/** Earlier-vs-recent comparison for one weakness, shown inside its card. */
function TrendRow({ trend, state }: { trend?: WeaknessTrend; state: "loading" | "error" | "ready" }) {
  if (state === "loading") return <Skeleton className="mt-3 h-6 w-64" />;
  if (state === "error") return <p className="mt-3 text-xs text-subtle">Trend unavailable right now.</p>;
  if (!trend || trend.trend === "INSUFFICIENT_DATA") {
    return (
      <p className="mt-3 flex flex-wrap items-center gap-2 border-t border-border pt-3 text-xs text-subtle">
        <TrendBadge value="INSUFFICIENT_DATA" /> Not enough games for a trend yet: it needs enough games in both your earlier and your recent half.
      </p>
    );
  }
  return (
    <div className="mt-3 flex flex-wrap items-center gap-x-3 gap-y-1 border-t border-border pt-3 text-xs">
      <TrendBadge value={trend.trend} />
      <span className="text-muted">
        Earlier <span className="font-mono text-fg">{trend.earlier.rate ?? "—"}</span> → recent <span className="font-mono text-fg">{trend.recent.rate ?? "—"}</span> {trend.rateUnit}
      </span>
      <span className="text-subtle">({trend.earlier.games} vs {trend.recent.games} games)</span>
    </div>
  );
}

function TrendPlaceholder({ loading, children }: { loading: boolean; children: ReactNode }) {
  if (loading) return <Skeleton className="h-40 w-full" />;
  return <p className="text-sm text-muted">{children}</p>;
}

function GameTrends({ progress, loading }: { progress?: Progress; loading: boolean }) {
  const buckets = progress?.gameTrend ?? [];
  const enough = buckets.length >= 2;
  const label = (b: { index: number }) => `#${b.index}`;
  const detail = (b: { from: string; to: string; games: number }) => `${b.games} games · ${formatDate(b.from)}–${formatDate(b.to)}`;
  return (
    <div className="grid gap-6 lg:grid-cols-2">
      <Card><CardContent>
        <h3 className="mb-3 text-sm font-medium text-muted">Average accuracy</h3>
        {enough ? (
          <LineChart ariaLabel="Average accuracy by group of games" unit="%" max={100} points={buckets.map((b) => ({ label: label(b), value: b.accuracy, detail: detail(b) }))} />
        ) : (
          <TrendPlaceholder loading={loading}>Needs at least two groups of analysed games.</TrendPlaceholder>
        )}
        <p className="mt-2 text-xs text-subtle">Stockfish-based accuracy of your moves. Each point is a group of consecutive games in date order.</p>
      </CardContent></Card>
      <Card><CardContent>
        <h3 className="mb-3 text-sm font-medium text-muted">Mistakes + blunders per 100 moves</h3>
        {enough ? (
          <LineChart ariaLabel="Errors per 100 moves by group of games" points={buckets.map((b) => ({ label: label(b), value: b.errorsPer100, detail: detail(b) }))} />
        ) : (
          <TrendPlaceholder loading={loading}>Needs at least two groups of analysed games.</TrendPlaceholder>
        )}
        <p className="mt-2 text-xs text-subtle">Lower is better.</p>
      </CardContent></Card>
    </div>
  );
}

function PuzzleProgress({ progress, loading }: { progress?: Progress; loading: boolean }) {
  const p = progress?.puzzles;
  return (
    <Card><CardContent>
      {!p || p.totalAttempts === 0 ? (
        <TrendPlaceholder loading={loading}>
          No puzzle attempts recorded yet. <Link href="/training" className="text-accent hover:underline">Start training</Link>.
        </TrendPlaceholder>
      ) : (
        <>
          <p className="mb-3 text-sm">
            {p.solved}/{p.totalAttempts} attempts solved ({pct(p.solveRate)}). Earlier half {pct(p.earlierSolveRate)} → recent half {pct(p.recentSolveRate)}.
          </p>
          <BarChart ariaLabel="Puzzle solve rate per week" unit="%" max={100} points={p.weeks.map((w) => ({ label: formatDate(w.weekStart).replace(/,? \d{4}$/, ""), value: w.solveRate, detail: `${w.solved}/${w.attempts}` }))} />
          <p className="mt-2 text-xs text-subtle">Solve rate per week on puzzles from your own games. A trend needs at least 10 attempts.</p>
        </>
      )}
    </CardContent></Card>
  );
}

function ProfileHistory({ progress, loading }: { progress?: Progress; loading: boolean }) {
  const h = progress?.profileHistory ?? [];
  return (
    <Card><CardContent>
      {h.length < 2 ? (
        <TrendPlaceholder loading={loading}>The profile is recomputed every time a game is analysed; history appears after a few updates.</TrendPlaceholder>
      ) : (
        <BarChart
          ariaLabel="Number of recurring weaknesses after each profile update"
          points={h.slice(-12).map((x) => ({ label: `${x.gamesAnalyzed}g`, value: x.established, detail: `${x.emerging} emerging` }))}
        />
      )}
      <p className="mt-2 text-xs text-subtle">Recurring weaknesses after each update, labelled by the number of games analysed at that point.</p>
    </CardContent></Card>
  );
}

export default function InsightsPage() {
  return (
    <Suspense fallback={<LoadingCards count={3} />}>
      <InsightsInner />
    </Suspense>
  );
}
