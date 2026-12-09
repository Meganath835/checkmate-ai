"use client";

import { Dumbbell, Maximize2, X } from "lucide-react";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { Suspense, useEffect, useMemo } from "react";
import { PuzzleSolver } from "@/components/chess/puzzle-solver";
import { ConfidenceBadge, SourceLabel, StatusBadge } from "@/components/shared/badges";
import { PageHeader, SectionTitle, StatCard } from "@/components/shared/page";
import { EmptyState, ErrorState, LoadingCards } from "@/components/shared/states";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Tabs, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { cn, pct, titleCase } from "@/lib/format";
import { useDeck, useTrainingOverview } from "@/lib/queries";

function TrainingInner() {
  const params = useSearchParams();
  const router = useRouter();
  const pattern = params.get("pattern") ?? undefined;
  const theme = params.get("theme") ?? undefined;
  const puzzleParam = params.get("puzzle");
  const overview = useTrainingOverview();
  const deck = useDeck(pattern, theme);

  const selected = useMemo(() => {
    if (puzzleParam) return Number(puzzleParam);
    return deck.data?.find((z) => z.due)?.id ?? deck.data?.[0]?.id ?? null;
  }, [puzzleParam, deck.data]);

  function setParam(next: Record<string, string | undefined>) {
    const sp = new URLSearchParams(params.toString());
    Object.entries(next).forEach(([k, v]) => (v ? sp.set(k, v) : sp.delete(k)));
    router.replace(`/training${sp.toString() ? "?" + sp : ""}`);
  }

  // Pin the auto-selected puzzle in the URL so refreshing the deck after an attempt doesn't swap it away.
  useEffect(() => {
    if (!puzzleParam && selected != null) {
      const sp = new URLSearchParams(params.toString());
      sp.set("puzzle", String(selected));
      router.replace(`/training?${sp}`);
    }
  }, [puzzleParam, selected, params, router]);

  function nextPuzzle() {
    const list = deck.data ?? [];
    const idx = list.findIndex((z) => z.id === selected);
    const after = list.slice(idx + 1).find((z) => z.due) ?? list.find((z) => z.due && z.id !== selected) ?? list[idx + 1];
    setParam({ puzzle: after ? String(after.id) : undefined });
  }

  const activeRec = overview.data?.recommendations.find((r) => r.code === pattern);

  return (
    <>
      <PageHeader
        title="Training"
        description="Puzzles built from your own games, kept only where Stockfish confirms a single clearly best move, and prioritised by your recurring weaknesses."
        actions={
          selected != null && (
            <Button variant="secondary" asChild>
              <Link href={`/focus/training?${new URLSearchParams({ ...(pattern ? { pattern } : {}), ...(theme ? { theme } : {}), puzzle: String(selected) })}`}><Maximize2 /> Focus mode</Link>
            </Button>
          )
        }
      />

      {overview.isLoading ? (
        <LoadingCards count={2} />
      ) : overview.error || !overview.data ? (
        <ErrorState error={overview.error} onRetry={() => overview.refetch()} />
      ) : overview.data.totalPuzzles === 0 ? (
        <EmptyState
          icon={Dumbbell}
          title="No puzzles yet"
          description="Puzzles are generated after analysis, from your own mistakes where exactly one move was clearly best. Analyse more games (with your side set) to grow your deck."
          action={<Button asChild><Link href="/games">Go to games</Link></Button>}
        />
      ) : (
        <div className="space-y-8">
          <div className="grid grid-cols-2 gap-4 lg:grid-cols-4">
            <StatCard label="Puzzles in deck" value={overview.data.totalPuzzles} hint={`${overview.data.tacticalPuzzles} tactical · ${overview.data.positionalPuzzles} positional`} />
            <StatCard label="Due now" value={overview.data.dueCount} hint="new, failed, or due for review" />
            <StatCard label="Solve rate" value={pct(overview.data.solveRate)} hint={`${overview.data.solvedAttempts}/${overview.data.totalAttempts} attempts`} />
            <StatCard label="Puzzles tried" value={overview.data.attemptedPuzzles} />
          </div>

          {overview.data.recommendations.length > 0 && (
            <section>
              <SectionTitle aside={<SourceLabel source="rules" />}>Targeted practice</SectionTitle>
              <div className="grid gap-3 md:grid-cols-2">
                {overview.data.recommendations.map((r) => (
                  <Card key={r.patternId} className={cn("p-4", pattern === r.code && "border-accent")}>
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="text-sm font-medium">{r.title}</span>
                      <StatusBadge status={r.status} />
                      <ConfidenceBadge value={r.confidence} />
                    </div>
                    <p className="mt-2 text-xs text-muted">{r.advice}</p>
                    <div className="mt-3 flex items-center justify-between text-xs text-subtle">
                      <span>{r.puzzleCount} puzzles · {r.puzzlesSolved} solved{r.solveRate != null ? ` · ${r.solveRate}% of attempts` : ""}</span>
                      {r.puzzleCount > 0 && (
                        <Button size="sm" variant={pattern === r.code ? "primary" : "secondary"} onClick={() => setParam({ pattern: r.code, puzzle: r.nextPuzzleId ? String(r.nextPuzzleId) : undefined })}>
                          Practise
                        </Button>
                      )}
                    </div>
                  </Card>
                ))}
              </div>
            </section>
          )}

          <section>
            <div className="mb-3 flex flex-wrap items-center gap-3">
              <Tabs value={theme ?? "ALL"} onValueChange={(v) => setParam({ theme: v === "ALL" ? undefined : v, puzzle: undefined })}>
                <TabsList>
                  <TabsTrigger value="ALL">All</TabsTrigger>
                  <TabsTrigger value="TACTICAL">Tactical</TabsTrigger>
                  <TabsTrigger value="POSITIONAL">Positional</TabsTrigger>
                </TabsList>
              </Tabs>
              {pattern && (
                <Badge className="bg-accent-soft text-accent">
                  {activeRec?.title ?? pattern}
                  <button aria-label="Clear pattern filter" onClick={() => setParam({ pattern: undefined, puzzle: undefined })}><X className="size-3" /></button>
                </Badge>
              )}
            </div>
            <div className="grid gap-6 xl:grid-cols-[1fr_280px]">
              <Card><CardContent>
                {selected != null ? (
                  <PuzzleSolver key={selected} puzzleId={selected} onNext={nextPuzzle} />
                ) : (
                  <p className="text-sm text-muted">No puzzles match this filter.</p>
                )}
              </CardContent></Card>
              <div>
                <p className="mb-2 text-xs font-medium text-muted">Deck ({deck.data?.length ?? 0})</p>
                <div className="max-h-[560px] space-y-1 overflow-y-auto">
                  {deck.data?.map((z) => (
                    <button
                      key={z.id}
                      onClick={() => setParam({ puzzle: String(z.id) })}
                      className={cn("w-full rounded-lg px-3 py-2 text-left text-xs", z.id === selected ? "bg-elevated" : "hover:bg-elevated/60")}
                    >
                      <div className="flex items-center justify-between">
                        <span>vs {z.opponent ?? "?"} · move {z.moveNumber}</span>
                        {z.lastResult === "SOLVED" ? <span className="text-success">✓</span> : z.lastResult === "FAILED" ? <span className="text-error">✗</span> : <span className="text-accent">new</span>}
                      </div>
                      <p className="mt-0.5 text-subtle">{titleCase(z.theme)} · {titleCase(z.phase)}{z.patterns[0] ? ` · ${z.patterns[0].title}` : ""}</p>
                    </button>
                  ))}
                </div>
              </div>
            </div>
          </section>
        </div>
      )}
    </>
  );
}

export default function TrainingPage() {
  return (
    <Suspense fallback={<LoadingCards count={2} />}>
      <TrainingInner />
    </Suspense>
  );
}
