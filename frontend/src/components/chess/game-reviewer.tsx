"use client";

import { DEFAULT_POSITION } from "chess.js";
import {
  ArrowLeft, ChevronFirst, ChevronLast, ChevronLeft, ChevronRight, Cpu, Eye, Maximize2, MessageSquareText, Minimize2,
} from "lucide-react";
import Link from "next/link";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { ChessBoard, EvalBar, uciToArrow } from "@/components/chess/board";
import { EngineLines, MoveExplanationPanel, lineFens, type ActiveVariation } from "@/components/chess/engine-lines";
import { EvalGraph } from "@/components/chess/eval-graph";
import { ClassificationBadge, OutcomeBadge, SourceLabel } from "@/components/shared/badges";
import { ErrorState, InlineError } from "@/components/shared/states";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { ProgressBar, Select, Skeleton } from "@/components/ui/form";
import { ApiError } from "@/lib/api";
import { classificationMeta, cn, formatDate, formatEval, moveLabel, pct } from "@/lib/format";
import { useActiveJobs, useAnalysis, useEnqueueAnalysis, useGame, useSetPlayerColor, useSettings } from "@/lib/queries";
import type { MoveAnalysis } from "@/lib/types";

export function GameReviewer({ gameId, focus = false, initialPly }: { gameId: number; focus?: boolean; initialPly?: number }) {
  const game = useGame(gameId);
  const settings = useSettings();
  const jobs = useActiveJobs();
  const job = jobs.data?.find((j) => j.gameId === gameId);
  const status = job?.status ?? game.data?.summary.analysisStatus;
  const analysis = useAnalysis(gameId, status === "DONE");
  const enqueue = useEnqueueAnalysis();
  const setColor = useSetPlayerColor();

  const moves = useMemo(() => game.data?.moves ?? [], [game.data]);
  const total = moves.length;
  const [ply, setPly] = useState(initialPly ?? 0);
  const [variation, setVariation] = useState<ActiveVariation | null>(null);
  const [playing, setPlaying] = useState(false);
  const [engineArrow, setEngineArrow] = useState(true);
  const listRef = useRef<HTMLDivElement>(null);

  const go = useCallback((p: number) => {
    setVariation(null);
    setPlaying(false);
    setPly(Math.max(0, Math.min(total, p)));
  }, [total]);

  const am: MoveAnalysis | undefined = ply > 0 ? analysis.data?.moves[ply - 1] : undefined;
  const allLines = useMemo(() => {
    if (!am) return [];
    return am.playedLine ? [...am.engineLines, am.playedLine] : am.engineLines;
  }, [am]);
  const activeLine = variation ? allLines.find((l) => l.rank === variation.rank) : undefined;
  const activeFens = useMemo(() => (activeLine && am ? lineFens(am.fenBefore, activeLine.uci) : []), [activeLine, am]);
  const lineLength = activeFens.length - 1;

  const stepVariation = useCallback((delta: number) => {
    setVariation((v) => (v ? { ...v, step: Math.max(0, Math.min(lineLength, v.step + delta)) } : v));
  }, [lineLength]);

  useEffect(() => {
    if (!playing || !variation) return;
    if (variation.step >= lineLength) { setPlaying(false); return; }
    const t = setTimeout(() => stepVariation(1), 900);
    return () => clearTimeout(t);
  }, [playing, variation, lineLength, stepVariation]);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.target instanceof HTMLInputElement || e.target instanceof HTMLTextAreaElement || e.target instanceof HTMLSelectElement) return;
      if (variation) {
        if (e.key === "ArrowLeft") stepVariation(-1);
        else if (e.key === "ArrowRight") stepVariation(1);
        else if (e.key === "Escape") { setVariation(null); setPlaying(false); }
        else return;
        e.preventDefault();
        return;
      }
      if (e.key === "ArrowLeft") go(ply - 1);
      else if (e.key === "ArrowRight") go(ply + 1);
      else if (e.key === "Home") go(0);
      else if (e.key === "End") go(total);
      else return;
      e.preventDefault();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [go, ply, total, variation, stepVariation]);

  useEffect(() => {
    listRef.current?.querySelector(`[data-ply="${ply}"]`)?.scrollIntoView({ block: "nearest" });
  }, [ply]);

  if (game.isLoading) return <Skeleton className="h-[480px] w-full rounded-[var(--radius-card)]" />;
  if (game.error || !game.data) return <ErrorState error={game.error} onRetry={() => game.refetch()} />;

  const g = game.data;
  const s = g.summary;
  const a = analysis.data;
  const nextBest = a && ply < total ? a.moves[ply] : undefined;
  const orientation = s.playerColor === "BLACK" ? "black" : "white";
  const current = ply > 0 ? moves[ply - 1] : null;

  let fen = ply === 0 ? g.startFen ?? DEFAULT_POSITION : moves[ply - 1].fenAfter;
  const highlights: Record<string, string> = {};
  let arrows = engineArrow && nextBest && !variation ? uciToArrow(nextBest.bestMoveUci, "rgba(79,140,255,0.8)") : [];
  if (current) {
    const color = am ? classificationMeta[am.classification].color : "#4f8cff";
    highlights[current.uci.slice(0, 2)] = `color-mix(in srgb, ${color} 40%, transparent)`;
    highlights[current.uci.slice(2, 4)] = `color-mix(in srgb, ${color} 55%, transparent)`;
  }
  if (variation && activeLine && activeFens.length > 0) {
    const step = Math.min(variation.step, lineLength);
    fen = activeFens[step];
    for (const k of Object.keys(highlights)) delete highlights[k];
    const lineColor = activeLine.rank === 0 ? "#ff5a5f" : "#34c759";
    const last = step > 0 ? activeLine.uci[step - 1] : null;
    if (last) {
      highlights[last.slice(0, 2)] = `color-mix(in srgb, ${lineColor} 30%, transparent)`;
      highlights[last.slice(2, 4)] = `color-mix(in srgb, ${lineColor} 50%, transparent)`;
    }
    const next = step < lineLength ? activeLine.uci[step] : null;
    arrows = next ? uciToArrow(next, activeLine.rank === 0 ? "rgba(255,90,95,0.75)" : "rgba(52,199,89,0.85)") : [];
  }
  const evalCp = variation && activeLine ? activeLine.evalCp : am ? am.evalAfterCp : a?.initialEvalCp ?? null;
  const evalMate = variation && activeLine ? activeLine.mate : am ? am.mateAfter : a?.initialMate ?? null;
  const keyMoments = a?.moves.filter((m) => m.classification === "MISTAKE" || m.classification === "BLUNDER" || (m.critical && m.color === s.playerColor)) ?? [];

  return (
    <div className="space-y-5">
      {!focus && (
        <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
          <div>
            <Link href="/games" className="mb-2 inline-flex items-center gap-1 text-xs text-muted hover:text-fg"><ArrowLeft className="size-3" /> Games</Link>
            <h1 className="text-xl font-semibold tracking-tight">
              {s.white ?? "?"} <span className="text-subtle">vs</span> {s.black ?? "?"}
            </h1>
            <p className="mt-1 text-sm text-muted">
              {formatDate(s.date ?? s.rawDate)} · {s.result} · {s.opening ?? "Unknown opening"}
              {s.eco ? ` (${s.eco})` : ""}
              {g.openingSource === "INFERRED" && <span className="text-subtle"> · opening inferred</span>}
              {s.timeControl ? ` · ${s.timeControl}` : ""}
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            {s.playerColor && <OutcomeBadge outcome={s.outcome} />}
            <Button variant="secondary" size="sm" asChild>
              <Link href={`/focus/games/${gameId}?ply=${ply}`}><Maximize2 /> Focus mode</Link>
            </Button>
          </div>
        </div>
      )}

      {s.playerColor == null && (
        <div className="flex flex-wrap items-center gap-3 rounded-[var(--radius-card)] border border-warning/30 bg-warning-soft px-4 py-3 text-sm">
          <span>Which side did you play? Until you choose, this game is not used for your player profile.</span>
          <Select aria-label="Choose your side" className="h-8 w-32" defaultValue="" onChange={(e) => e.target.value && setColor.mutate({ id: gameId, color: e.target.value as "WHITE" | "BLACK" })}>
            <option value="" disabled>I played…</option>
            <option value="WHITE">White</option>
            <option value="BLACK">Black</option>
          </Select>
        </div>
      )}

      {status !== "DONE" && (
        <Card>
          <CardContent className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
            {status === "QUEUED" || status === "RUNNING" ? (
              <div className="w-full">
                <p className="text-sm">Stockfish is analysing this game{job && job.progressTotal ? ` · ${job.progressDone}/${job.progressTotal} positions` : "…"}</p>
                <ProgressBar className="mt-2" value={job && job.progressTotal ? (100 * job.progressDone) / job.progressTotal : 5} />
              </div>
            ) : (
              <>
                <p className="text-sm text-muted">
                  {status === "FAILED" ? "The last analysis failed. " : "This game has not been analysed yet. "}
                  You can replay the moves; engine evaluations appear after analysis.
                </p>
                <Button onClick={() => enqueue.mutate({ gameIds: [gameId] })} disabled={enqueue.isPending}>
                  <Cpu /> Run Stockfish analysis
                </Button>
              </>
            )}
            <InlineError error={enqueue.error} />
          </CardContent>
        </Card>
      )}
      {analysis.error && !(analysis.error instanceof ApiError && analysis.error.code === "NOT_ANALYZED") && <ErrorState error={analysis.error} />}

      <div className={cn("grid gap-5", focus ? "lg:grid-cols-[minmax(0,640px)_320px] lg:justify-center" : "lg:grid-cols-[minmax(0,560px)_1fr]")}>
        <div className="space-y-3">
          <div className="flex gap-2">
            {a && <EvalBar cp={evalCp} mate={evalMate} orientation={orientation} />}
            <div className="min-w-0 flex-1">
              <ChessBoard fen={fen} orientation={orientation} arrows={arrows} highlights={highlights} showCoordinates={settings.data?.showCoordinates ?? true} />
            </div>
          </div>
          <div className="flex items-center justify-between gap-2">
            <div className="flex gap-1">
              <Button size="icon" variant="secondary" aria-label="First move" onClick={() => go(0)}><ChevronFirst /></Button>
              <Button size="icon" variant="secondary" aria-label="Previous move" onClick={() => go(ply - 1)}><ChevronLeft /></Button>
              <Button size="icon" variant="secondary" aria-label="Next move" onClick={() => go(ply + 1)}><ChevronRight /></Button>
              <Button size="icon" variant="secondary" aria-label="Last move" onClick={() => go(total)}><ChevronLast /></Button>
            </div>
            <span className="font-mono text-xs text-muted">{current ? moveLabel(ply, current.san) : "Start"} · {ply}/{total}</span>
            {a && (
              <Button size="sm" variant={engineArrow ? "secondary" : "ghost"} onClick={() => setEngineArrow((v) => !v)} title="Show Stockfish's best move in this position">
                <Eye /> Best move
              </Button>
            )}
          </div>
          {a && <EvalGraph moves={a.moves} initialCp={a.initialEvalCp} initialMate={a.initialMate} currentPly={ply} onSelect={go} />}
          {focus && (
            <div className="flex justify-center">
              <Button variant="ghost" size="sm" asChild><Link href={`/games/${gameId}?ply=${ply}`}><Minimize2 /> Exit focus mode</Link></Button>
            </div>
          )}
        </div>

        <div className="space-y-4">
          {/* current move: engine facts */}
          <Card>
            <CardContent className="space-y-3">
              {!current ? (
                <p className="text-sm text-muted">Starting position. Use ← → or click a move.</p>
              ) : (
                <>
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <span className="font-mono text-base font-semibold">{moveLabel(ply, current.san)}</span>
                    {am && <ClassificationBadge value={am.classification} />}
                  </div>
                  {am ? (
                    <>
                      <div className="flex items-center justify-between"><SourceLabel source="engine" /><span className="text-[10px] text-subtle">{a?.engineName} · depth {a?.depth}</span></div>
                      <dl className="grid grid-cols-2 gap-x-4 gap-y-1.5 font-mono text-xs">
                        <dt className="text-subtle">Eval before</dt><dd className="text-right">{formatEval(am.evalBeforeCp, am.mateBefore)}</dd>
                        <dt className="text-subtle">Eval after</dt><dd className="text-right">{formatEval(am.evalAfterCp, am.mateAfter)}</dd>
                        <dt className="text-subtle">Win chance (mover)</dt><dd className="text-right">{am.winBefore.toFixed(0)}% → {am.winAfter.toFixed(0)}%</dd>
                        <dt className="text-subtle">Accuracy</dt><dd className="text-right">{am.accuracy.toFixed(0)}%</dd>
                      </dl>
                      {am.explanation && <MoveExplanationPanel explanation={am.explanation} />}
                      <EngineLines
                        lines={am.engineLines}
                        playedLine={am.playedLine}
                        playedIsBest={am.bestMoveUci === am.uci}
                        startPly={ply}
                        active={variation}
                        playing={playing}
                        onSelect={(rank, step) => { setPlaying(false); setVariation({ rank, step }); }}
                        onStep={(d) => { setPlaying(false); stepVariation(d); }}
                        onTogglePlay={() => {
                          if (!variation) return;
                          if (!playing && variation.step >= lineLength) setVariation({ ...variation, step: 0 });
                          setPlaying((p) => !p);
                        }}
                        onClose={() => { setVariation(null); setPlaying(false); }}
                      />
                      {am.critical && <p className="text-xs text-warning">Critical position: one move was clearly better than the alternatives.</p>}
                      <Button size="sm" variant="secondary" asChild>
                        <Link href={`/coach?gameId=${gameId}&ply=${ply}`}><MessageSquareText /> Ask the coach about this move</Link>
                      </Button>
                    </>
                  ) : (
                    <p className="text-xs text-muted">No engine data for this move yet.</p>
                  )}
                </>
              )}
            </CardContent>
          </Card>

          {/* move list */}
          <Card>
            <div ref={listRef} className="max-h-72 overflow-y-auto p-2">
              <div className="grid grid-cols-[2.5rem_1fr_1fr] gap-y-0.5 font-mono text-xs">
                {Array.from({ length: Math.ceil(total / 2) }).map((_, i) => (
                  <MovePair key={i} index={i} moves={moves} analysis={a?.moves} ply={ply} onSelect={go} />
                ))}
              </div>
            </div>
          </Card>

          {a && !focus && (
            <Card>
              <CardContent className="space-y-3 text-xs">
                <div className="grid grid-cols-3 gap-2 text-center">
                  <span />
                  <span className="text-muted">White</span>
                  <span className="text-muted">Black</span>
                  <span className="text-left text-subtle">Accuracy</span>
                  <span className="font-mono">{pct(a.white.accuracy)}</span>
                  <span className="font-mono">{pct(a.black.accuracy)}</span>
                  {(["inaccuracies", "mistakes", "blunders"] as const).map((k) => (
                    <FragmentRow key={k} label={k} w={a.white[k]} b={a.black[k]} />
                  ))}
                </div>
                {keyMoments.length > 0 && (
                  <div className="border-t border-border pt-3">
                    <p className="mb-2 text-subtle">Key moments</p>
                    <div className="flex flex-wrap gap-1.5">
                      {keyMoments.map((m) => (
                        <button key={m.ply} onClick={() => go(m.ply)} className="rounded-md bg-bg px-2 py-1 font-mono hover:bg-elevated" style={{ color: classificationMeta[m.classification].color }}>
                          {moveLabel(m.ply, m.san)}
                        </button>
                      ))}
                    </div>
                  </div>
                )}
                <p className="text-[11px] text-subtle">
                  Classification by win chance lost versus Stockfish&apos;s best move: inaccuracy ≥ {a.thresholds.inaccuracy}, mistake ≥ {a.thresholds.mistake}, blunder ≥ {a.thresholds.blunder} points.
                </p>
              </CardContent>
            </Card>
          )}
        </div>
      </div>
    </div>
  );
}

function FragmentRow({ label, w, b }: { label: string; w: number; b: number }) {
  return (
    <>
      <span className="text-left capitalize text-subtle">{label}</span>
      <span className="font-mono">{w}</span>
      <span className="font-mono">{b}</span>
    </>
  );
}

function MovePair({
  index, moves, analysis, ply, onSelect,
}: {
  index: number;
  moves: { san: string }[];
  analysis?: MoveAnalysis[];
  ply: number;
  onSelect: (p: number) => void;
}) {
  const cell = (p: number) => {
    const m = moves[p - 1];
    if (!m) return <span />;
    const c = analysis?.[p - 1]?.classification;
    const marked = c && c !== "BEST" && c !== "GOOD";
    return (
      <button
        data-ply={p}
        onClick={() => onSelect(p)}
        className={cn("rounded px-2 py-1 text-left hover:bg-elevated", ply === p && "bg-accent-soft text-fg")}
        style={marked ? { color: classificationMeta[c].color } : undefined}
      >
        {m.san}
        {marked && <span className="ml-0.5">{classificationMeta[c].symbol}</span>}
      </button>
    );
  };
  return (
    <>
      <span className="px-1 py-1 text-subtle">{index + 1}.</span>
      {cell(index * 2 + 1)}
      {cell(index * 2 + 2)}
    </>
  );
}
