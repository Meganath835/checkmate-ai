"use client";

import { ChevronLeft, ChevronRight, Cpu, ListChecks, Search, Trash2 } from "lucide-react";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { Suspense, useState } from "react";
import { AnalysisStatusBadge, OutcomeBadge } from "@/components/shared/badges";
import { PageHeader } from "@/components/shared/page";
import { EmptyState, ErrorState, InlineError, LoadingCards } from "@/components/shared/states";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { Input, Select } from "@/components/ui/form";
import { Tabs, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { formatDate, pct } from "@/lib/format";
import { useActiveJobs, useDeleteGame, useEnqueueAnalysis, useGames, useSetPlayerColor } from "@/lib/queries";
import type { GameSummary } from "@/lib/types";

const FILTERS = [
  ["ALL", "All"],
  ["ANALYZED", "Analysed"],
  ["NOT_ANALYZED", "Not analysed"],
  ["NEEDS_SIDE", "Needs side"],
] as const;

function GamesInner() {
  const params = useSearchParams();
  const router = useRouter();
  const filter = params.get("filter") ?? "ALL";
  const [q, setQ] = useState("");
  const [page, setPage] = useState(0);
  const jobs = useActiveJobs();
  const activeJobs = jobs.data ?? [];
  const { data, isLoading, error, refetch } = useGames(filter, q, page, activeJobs.length > 0);
  const analyse = useEnqueueAnalysis();
  const setColor = useSetPlayerColor();
  const del = useDeleteGame();

  const totalPages = data ? Math.max(1, Math.ceil(data.total / data.size)) : 1;

  return (
    <>
      <PageHeader
        title="Games"
        description="Every imported game. Analysis runs Stockfish over every position; only games where your side is known feed your player profile."
        actions={
          <Button variant="secondary" onClick={() => analyse.mutate({ pending: true })} disabled={analyse.isPending}>
            <Cpu /> Analyse all pending
          </Button>
        }
      />
      <InlineError error={analyse.error ?? setColor.error ?? del.error} />
      {analyse.data && (
        <p className="mb-3 text-sm text-muted">Queued {analyse.data.queued} game(s){analyse.data.skipped ? `, ${analyse.data.skipped} already analysed or queued` : ""}.</p>
      )}

      <div className="mb-4 flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
        <Tabs value={filter} onValueChange={(v) => { setPage(0); router.replace(v === "ALL" ? "/games" : `/games?filter=${v}`); }}>
          <TabsList>
            {FILTERS.map(([v, l]) => <TabsTrigger key={v} value={v}>{l}</TabsTrigger>)}
          </TabsList>
        </Tabs>
        <div className="relative w-full sm:w-64">
          <Search className="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-subtle" />
          <Input aria-label="Search games" placeholder="Player or opening" className="pl-9" value={q} onChange={(e) => { setPage(0); setQ(e.target.value); }} />
        </div>
      </div>

      {isLoading ? (
        <LoadingCards count={4} />
      ) : error ? (
        <ErrorState error={error} onRetry={() => refetch()} />
      ) : data && data.items.length === 0 ? (
        <EmptyState
          icon={ListChecks}
          title={filter === "ALL" && !q ? "No games yet" : "No games match"}
          description={filter === "ALL" && !q ? "Import a PGN file to get started." : "Try another filter or search term."}
          action={filter === "ALL" && !q ? <Button asChild><Link href="/import">Import PGN</Link></Button> : undefined}
        />
      ) : (
        <Card className="divide-y divide-border overflow-hidden">
          {data?.items.map((g) => (
            <GameRow
              key={g.id}
              g={g}
              progress={activeJobs.find((j) => j.gameId === g.id)}
              onAnalyse={(force) => analyse.mutate({ gameIds: [g.id], force })}
              onSide={(color) => setColor.mutate({ id: g.id, color })}
              onDelete={() => {
                if (confirm("Delete this game and its analysis? Your profile will be recomputed.")) del.mutate(g.id);
              }}
            />
          ))}
        </Card>
      )}

      {data && data.total > data.size && (
        <div className="mt-4 flex items-center justify-end gap-2 text-sm text-muted">
          <Button size="icon" variant="ghost" aria-label="Previous page" disabled={page === 0} onClick={() => setPage((p) => p - 1)}><ChevronLeft /></Button>
          Page {page + 1} of {totalPages}
          <Button size="icon" variant="ghost" aria-label="Next page" disabled={page + 1 >= totalPages} onClick={() => setPage((p) => p + 1)}><ChevronRight /></Button>
        </div>
      )}
    </>
  );
}

function GameRow({
  g,
  progress,
  onAnalyse,
  onSide,
  onDelete,
}: {
  g: GameSummary;
  progress?: { status: string; progressDone: number; progressTotal: number };
  onAnalyse: (force: boolean) => void;
  onSide: (c: "WHITE" | "BLACK") => void;
  onDelete: () => void;
}) {
  const status = progress ? (progress.status as GameSummary["analysisStatus"]) : g.analysisStatus;
  const pctDone = progress && progress.progressTotal ? Math.round((100 * progress.progressDone) / progress.progressTotal) : null;
  return (
    <div className="flex flex-col gap-3 px-5 py-4 lg:flex-row lg:items-center">
      <Link href={`/games/${g.id}`} className="min-w-0 flex-1 group">
        <p className="truncate text-sm group-hover:text-accent">
          <span className={g.playerColor === "WHITE" ? "font-semibold" : ""}>{g.white ?? "?"}</span>
          {g.whiteElo && <span className="text-subtle"> ({g.whiteElo})</span>}
          <span className="text-subtle"> vs </span>
          <span className={g.playerColor === "BLACK" ? "font-semibold" : ""}>{g.black ?? "?"}</span>
          {g.blackElo && <span className="text-subtle"> ({g.blackElo})</span>}
        </p>
        <p className="mt-0.5 truncate text-xs text-subtle">
          {formatDate(g.date ?? g.rawDate)} · {g.result} · {g.opening ?? "Unknown opening"} · {Math.ceil(g.plyCount / 2)} moves
          {g.timeControl ? ` · ${g.timeControl}` : ""}
        </p>
      </Link>
      <div className="flex flex-wrap items-center gap-2 text-xs">
        {g.playerColor == null ? (
          <Select aria-label="Choose your side" className="h-8 w-36 text-xs" defaultValue="" onChange={(e) => e.target.value && onSide(e.target.value as "WHITE" | "BLACK")}>
            <option value="" disabled>I played…</option>
            <option value="WHITE">White</option>
            <option value="BLACK">Black</option>
          </Select>
        ) : (
          <OutcomeBadge outcome={g.outcome} />
        )}
        {g.analysisStatus === "DONE" && g.mistakes != null && (
          <span className="font-mono text-muted" title="Your accuracy · mistakes · blunders">
            {pct(g.playerAccuracy)} · <span className="text-mistake">{g.mistakes}?</span> · <span className="text-blunder">{g.blunders}??</span>
          </span>
        )}
        <AnalysisStatusBadge status={status} />
        {pctDone != null && status === "RUNNING" && <span className="font-mono text-accent">{pctDone}%</span>}
        {(status === "NONE" || status === "FAILED") && (
          <Button size="sm" variant="secondary" onClick={() => onAnalyse(false)}>Analyse</Button>
        )}
        {status === "DONE" && (
          <Button size="sm" variant="ghost" onClick={() => onAnalyse(true)} title="Run Stockfish again with your current depth setting">Re-analyse</Button>
        )}
        <Button size="icon" variant="ghost" aria-label="Delete game" onClick={onDelete}><Trash2 /></Button>
      </div>
    </div>
  );
}

export default function GamesPage() {
  return (
    <Suspense fallback={<LoadingCards count={4} />}>
      <GamesInner />
    </Suspense>
  );
}
