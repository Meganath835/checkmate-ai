"use client";

import { AlertTriangle, ArrowRight, BrainCircuit, Dumbbell, Gauge, ListChecks, Upload } from "lucide-react";
import Link from "next/link";
import { LineChart } from "@/components/charts/charts";
import { ConfidenceBadge, OutcomeBadge, StatusBadge } from "@/components/shared/badges";
import { PageHeader, SectionTitle, StatCard } from "@/components/shared/page";
import { EmptyState, ErrorState, LoadingCards } from "@/components/shared/states";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { formatDate, pct } from "@/lib/format";
import { useDashboard } from "@/lib/queries";

export default function DashboardPage() {
  const { data, isLoading, error, refetch } = useDashboard();

  if (isLoading) return <><PageHeader title="Dashboard" /><LoadingCards count={4} className="sm:grid-cols-2 lg:grid-cols-4" /></>;
  if (error || !data) return <><PageHeader title="Dashboard" /><ErrorState error={error} onRetry={() => refetch()} /></>;

  const c = data.counts;
  const hasGames = c.gamesImported > 0;

  return (
    <>
      <PageHeader
        title={`Welcome back, ${data.profile.displayName}`}
        description="Your improvement overview, built from your own analysed games."
        actions={
          <Button asChild>
            <Link href="/import"><Upload /> Import PGN</Link>
          </Button>
        }
      />

      {!data.engine.available && (
        <div className="mb-6 flex items-start gap-3 rounded-[var(--radius-card)] border border-warning/30 bg-warning-soft px-4 py-3 text-sm">
          <AlertTriangle className="mt-0.5 size-4 shrink-0 text-warning" />
          <div><span className="font-medium">Stockfish is unavailable.</span> <span className="text-muted">{data.engine.message} Games can be imported but not analysed.</span></div>
        </div>
      )}

      {!hasGames ? (
        <EmptyState
          icon={Upload}
          title="Start by importing your games"
          description="Upload a PGN file exported from Chess.com, Lichess or any chess app. Checkmate AI analyses every move with Stockfish and looks for patterns across your games."
          action={<Button asChild><Link href="/import">Import your first PGN</Link></Button>}
        />
      ) : (
        <div className="space-y-8">
          <div className="grid grid-cols-2 gap-4 lg:grid-cols-4">
            <StatCard label="Games imported" value={c.gamesImported} icon={ListChecks} hint={`${c.gamesAnalyzed} analysed · ${c.gamesPendingAnalysis} pending`} />
            <StatCard label="Average accuracy" value={pct(data.avgAccuracy)} icon={Gauge} hint="Your moves, Stockfish-based" />
            <StatCard label="Recurring weaknesses" value={data.establishedWeaknesses} icon={BrainCircuit} hint={`${data.emergingSignals} emerging signal${data.emergingSignals === 1 ? "" : "s"}`} />
            <StatCard label="Puzzles due" value={data.training.dueCount} icon={Dumbbell} hint={`${data.training.totalPuzzles} in your deck`} />
          </div>

          {c.gamesNeedingSide > 0 && (
            <Link href="/games?filter=NEEDS_SIDE" className="flex items-center justify-between rounded-[var(--radius-card)] border border-border bg-surface px-4 py-3 text-sm hover:border-border-strong">
              <span><span className="font-medium">{c.gamesNeedingSide} game{c.gamesNeedingSide > 1 ? "s" : ""}</span> <span className="text-muted">need your side (White/Black) before they count toward your profile.</span></span>
              <ArrowRight className="size-4 text-muted" />
            </Link>
          )}

          <div className="grid gap-6 lg:grid-cols-2">
            <section>
              <SectionTitle aside={<Link href="/insights" className="text-xs text-accent hover:underline">All insights</Link>}>Identified weaknesses</SectionTitle>
              {data.topWeaknesses.length === 0 ? (
                <Card><CardContent className="text-sm text-muted">
                  No recurring weakness yet. A pattern must appear in at least three different analysed games before it is reported.
                  {data.emergingSignals > 0 && ` ${data.emergingSignals} early signal(s) are being monitored.`}
                </CardContent></Card>
              ) : (
                <div className="space-y-3">
                  {data.topWeaknesses.map((w) => (
                    <Link key={w.id} href={`/insights?pattern=${w.id}`}>
                      <Card className="p-4 transition-colors hover:border-border-strong">
                        <div className="flex flex-wrap items-center gap-2">
                          <span className="text-sm font-medium">{w.title}</span>
                          <StatusBadge status={w.status} />
                          <ConfidenceBadge value={w.confidence} />
                        </div>
                        <p className="mt-1.5 text-xs text-muted">{w.occurrences} times in {w.distinctGames} games · {w.rate} {w.rateUnit}</p>
                      </Card>
                    </Link>
                  ))}
                </div>
              )}
            </section>

            <section>
              <SectionTitle aside={<Link href="/training" className="text-xs text-accent hover:underline">Open training</Link>}>Recommended training</SectionTitle>
              <Card>
                <CardContent className="space-y-4">
                  {data.training.totalPuzzles === 0 ? (
                    <p className="text-sm text-muted">No puzzles yet. Puzzles are created only from positions in your analysed games where Stockfish confirms a single clearly best move.</p>
                  ) : (
                    <>
                      <div className="flex items-center justify-between text-sm">
                        <span className="text-muted">{data.training.dueCount} puzzles due · solve rate {pct(data.training.solveRate)}</span>
                        {data.training.nextPuzzleId && (
                          <Button size="sm" asChild><Link href={`/training?puzzle=${data.training.nextPuzzleId}`}>Start <ArrowRight /></Link></Button>
                        )}
                      </div>
                      {data.training.recommendations.map((r) => (
                        <div key={r.patternId} className="border-t border-border pt-3">
                          <p className="text-sm font-medium">{r.title}</p>
                          <p className="mt-1 text-xs text-muted">{r.advice}</p>
                          <p className="mt-1 text-xs text-subtle">{r.puzzleCount} related puzzle{r.puzzleCount === 1 ? "" : "s"}</p>
                        </div>
                      ))}
                    </>
                  )}
                </CardContent>
              </Card>
            </section>
          </div>

          <div className="grid gap-6 lg:grid-cols-[3fr_2fr]">
            <section>
              <SectionTitle aside={<Link href="/games" className="text-xs text-accent hover:underline">All games</Link>}>Recent analyses</SectionTitle>
              <Card className="divide-y divide-border">
                {data.recentGames.length === 0 && <CardContent className="text-sm text-muted">No analysed games yet. Analysis runs in the background after import.</CardContent>}
                {data.recentGames.map((g) => (
                  <Link key={g.id} href={`/games/${g.id}`} className="flex items-center justify-between gap-3 px-5 py-3 hover:bg-elevated/40">
                    <div className="min-w-0">
                      <p className="truncate text-sm">{g.white ?? "?"} <span className="text-subtle">vs</span> {g.black ?? "?"}</p>
                      <p className="truncate text-xs text-subtle">{formatDate(g.date)} · {g.opening ?? "Unknown opening"}</p>
                    </div>
                    <div className="flex shrink-0 items-center gap-3 text-xs">
                      <span className="hidden font-mono text-muted sm:inline">{pct(g.playerAccuracy)}</span>
                      {g.blunders != null && <span className="font-mono text-blunder">{g.blunders}??</span>}
                      <OutcomeBadge outcome={g.outcome} />
                    </div>
                  </Link>
                ))}
              </Card>
            </section>
            <section>
              <SectionTitle aside={<Link href="/insights#trends" className="text-xs text-accent hover:underline">Trends</Link>}>Errors per 100 moves</SectionTitle>
              <Card>
                <CardContent>
                  {data.trend.length < 2 ? (
                    <p className="text-sm text-muted">Trends appear once at least two groups of three analysed games exist.</p>
                  ) : (
                    <LineChart
                      ariaLabel="Mistakes and blunders per 100 moves, by group of games in date order"
                      points={data.trend.map((b) => ({ label: `#${b.index}`, value: b.errorsPer100, detail: `${b.games} games` }))}
                    />
                  )}
                  <p className="mt-2 text-xs text-subtle">Lower is better. Each point groups consecutive analysed games in date order.</p>
                </CardContent>
              </Card>
            </section>
          </div>
        </div>
      )}
    </>
  );
}
