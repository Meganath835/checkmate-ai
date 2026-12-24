"use client";

import { Chess } from "chess.js";
import {
  AlertTriangle, Camera, CheckCircle2, ImageUp, Loader2, Plus, RotateCcw, ScanLine, ShieldCheck, Trash2, ZoomIn, ZoomOut,
} from "lucide-react";
import Link from "next/link";
import { useEffect, useMemo, useRef, useState } from "react";
import { ChessBoard, type BoardArrow } from "@/components/chess/board";
import { InlineError } from "@/components/shared/states";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Input, Label, Select } from "@/components/ui/form";
import { cn } from "@/lib/format";
import {
  useImportPgn, useProfile, useScanScoresheet, useScanStatus, useSetPlayerColor, useValidateScoresheet,
} from "@/lib/queries";
import type { ImportResult, ScanDraft, ScanHeaders, ScanMove, ScanMoveInput, ScanMoveStatus } from "@/lib/types";

const ACCEPT = "image/jpeg,image/png,image/webp,image/heic,image/heif,.heic,.heif";
const IMAGE_NAME = /\.(jpe?g|png|webp|heic|heif)$/i;

const statusStyle: Record<ScanMoveStatus, { cell: string; label: string; chip: string }> = {
  OK: { cell: "text-fg hover:bg-elevated", label: "Read correctly", chip: "bg-success-soft text-success" },
  CORRECTED: { cell: "bg-warning-soft text-warning hover:bg-warning/20", label: "Auto-corrected", chip: "bg-warning-soft text-warning" },
  UNCLEAR: { cell: "bg-error-soft text-error hover:bg-error/20", label: "Needs checking", chip: "bg-error-soft text-error" },
  UNCHECKED: { cell: "text-subtle italic hover:bg-elevated", label: "Not checked yet", chip: "bg-elevated text-subtle" },
};

/**
 * What to send back when re-checking. Moves the player hasn't touched are sent as they were
 * written (so auto-corrections are recomputed and unclear moves stay flagged); moves the player
 * chose are sent as plain legal SAN.
 */
function entriesFrom(draft: ScanDraft): ScanMoveInput[] {
  return draft.moves.map((m) => {
    if (m.status === "OK" && m.san) return { text: m.san, unclear: false };
    return { text: m.read, unclear: m.status === "UNCLEAR" };
  });
}

function firstProblem(draft: ScanDraft): number | null {
  const i = draft.moves.findIndex((m) => m.status === "UNCLEAR" || m.status === "UNCHECKED");
  return i < 0 ? null : i;
}

/** from/to squares of a SAN move in a position, for board arrows; null if it doesn't parse. */
function squaresOf(fen: string, san: string): BoardArrow | null {
  try {
    const m = new Chess(fen).move(san);
    return { from: m.from, to: m.to };
  } catch {
    return null;
  }
}

/** True when the move used is exactly what's on the sheet (the reader was just unsure), not a guess between options. */
function readAsWritten(m: ScanMove) {
  const strip = (s: string) => s.replace(/[+#!?\s]/g, "").replace(/0/g, "O");
  return m.san !== null && strip(m.read) === strip(m.san);
}

function sameName(a: string, b: string) {
  return a.trim().length > 0 && a.trim().toLowerCase() === b.trim().toLowerCase();
}

export function ScoresheetScanner() {
  const status = useScanStatus();
  const profile = useProfile();
  const scan = useScanScoresheet();
  const validate = useValidateScoresheet();
  const importPgn = useImportPgn();
  const setColor = useSetPlayerColor();

  const fileRef = useRef<HTMLInputElement>(null);
  const cameraRef = useRef<HTMLInputElement>(null);
  const [dragging, setDragging] = useState(false);
  const [clientError, setClientError] = useState<string | null>(null);
  const [photo, setPhoto] = useState<{ file: File; url: string | null } | null>(null);

  const [draft, setDraft] = useState<ScanDraft | null>(null);
  const [entries, setEntries] = useState<ScanMoveInput[]>([]);
  const [headers, setHeaders] = useState<ScanHeaders>({ white: "", black: "", event: "", date: "", result: "" });
  const [selected, setSelected] = useState<number | null>(null);
  const [typed, setTyped] = useState("");
  const [side, setSide] = useState<"WHITE" | "BLACK" | null>(null);
  const [zoom, setZoom] = useState(false);
  const [done, setDone] = useState<ImportResult | null>(null);
  const [confirmError, setConfirmError] = useState<string | null>(null);

  // Free the preview image's memory when it's replaced or the page closes.
  const urlRef = useRef<string | null>(null);
  useEffect(() => () => { if (urlRef.current) URL.revokeObjectURL(urlRef.current); }, []);

  // Keep the selected move visible in the (scrollable) move list.
  const listRef = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (selected === null) return;
    listRef.current?.querySelector(`[data-ply="${selected}"]`)?.scrollIntoView({ block: "nearest" });
  }, [selected, draft]);

  const maxMb = status.data?.maxImageMb ?? 10;
  const configured = status.data?.configured ?? false;
  // "paddle": the local OCR service on this server (fast, private, can't open HEIC). "gemini": Google's AI.
  const local = status.data?.provider !== "gemini";

  function choosePhoto(f: File | undefined) {
    setClientError(null);
    if (!f) return;
    if (!f.type.startsWith("image/") && !IMAGE_NAME.test(f.name)) return setClientError("Please choose a photo (JPG, PNG, WEBP or HEIC).");
    if (f.size > maxMb * 1024 * 1024) return setClientError(`The photo is larger than ${maxMb} MB.`);
    if (local && (/heic|heif/i.test(f.type) || /\.(heic|heif)$/i.test(f.name))) {
      return setClientError("HEIC photos can't be read here. Use a JPG or PNG (on iPhone: Settings → Camera → Formats → Most Compatible).");
    }
    if (urlRef.current) URL.revokeObjectURL(urlRef.current);
    // Most browsers can't display HEIC (iPhone) photos; the server can still read them.
    const url = /heic|heif/i.test(f.type) || /\.(heic|heif)$/i.test(f.name) ? null : URL.createObjectURL(f);
    urlRef.current = url;
    setPhoto({ file: f, url });
    scan.reset();
  }

  function startReview(d: ScanDraft) {
    setDraft(d);
    setEntries(entriesFrom(d));
    setHeaders(d.headers);
    setSelected(firstProblem(d));
    setTyped("");
    const name = profile.data?.displayName ?? "";
    const names = [name, ...(profile.data?.usernames ?? [])];
    setSide(names.some((n) => sameName(n, d.headers.white)) ? "WHITE" : names.some((n) => sameName(n, d.headers.black)) ? "BLACK" : null);
  }

  async function read() {
    if (!photo) return;
    try {
      startReview(await scan.mutateAsync(photo.file));
    } catch {
      // shown below the upload box via scan.error
    }
  }

  function recheck(next: ScanMoveInput[], focusAfter?: number) {
    setTyped("");
    setConfirmError(null);
    validate.mutate({ headers, moves: next }, {
      onSuccess: (d) => {
        setDraft(d);
        setEntries(next.slice(0, d.moves.length));
        const problem = firstProblem(d);
        setSelected(problem ?? (focusAfter !== undefined && focusAfter < d.moves.length ? focusAfter : null));
      },
    });
  }

  function setMove(i: number, text: string) {
    const t = text.trim();
    if (!t) return;
    const next = [...entries];
    if (i >= next.length) next.push({ text: t, unclear: false });
    else next[i] = { text: t, unclear: false };
    recheck(next, i + 1);
  }

  function insertBefore(i: number) {
    const next = [...entries];
    next.splice(i, 0, { text: "", unclear: true });
    recheck(next, i);
  }

  function remove(i: number) {
    const next = entries.filter((_, j) => j !== i);
    recheck(next, Math.min(i, next.length - 1));
  }

  function startOver() {
    setDraft(null);
    setDone(null);
    setSelected(null);
    setConfirmError(null);
    scan.reset();
    validate.reset();
    importPgn.reset();
  }

  async function confirmImport() {
    setConfirmError(null);
    if (!side) return setConfirmError("Choose which side you played.");
    try {
      await importConfirmed(side);
    } catch {
      // shown under the button via validate/import/setColor errors
    }
  }

  async function importConfirmed(side: "WHITE" | "BLACK") {
    // Re-check with the latest header edits so the PGN is exactly what's on screen.
    const d = await validate.mutateAsync({ headers, moves: entries });
    setDraft(d);
    if (!d.complete) return setConfirmError("Some moves still need checking (marked red).");
    const safe = (s: string) => s.replace(/[^\w-]+/g, "_").slice(0, 30) || "player";
    const file = new File([d.pgn], `scoresheet_${safe(d.headers.white)}_vs_${safe(d.headers.black)}.pgn`, { type: "text/plain" });
    const r = await importPgn.mutateAsync({ file });
    if (r.imported === 1 && r.importedGameIds[0] !== undefined) {
      await setColor.mutateAsync({ id: r.importedGameIds[0], color: side });
    }
    setDone(r);
  }

  // Positions for the board: the selected move's position, or the final position for "add a move".
  const finalFen = useMemo(() => {
    if (!draft?.complete) return null;
    const c = new Chess();
    try {
      draft.moves.forEach((m) => c.move(m.san!));
      return c.isGameOver() ? null : c.fen();
    } catch {
      return null;
    }
  }, [draft]);

  // ------------------------------------------------------------------ step 3: imported
  if (done) {
    const id = done.importedGameIds[0];
    return (
      <Card>
        <CardContent className="space-y-4" aria-live="polite">
          {done.imported === 1 ? (
            <div className="flex items-center gap-2 text-sm font-medium"><CheckCircle2 className="size-5 text-success" /> Game imported. Stockfish analysis will run like any other game.</div>
          ) : (
            <div className="flex items-center gap-2 text-sm font-medium"><AlertTriangle className="size-5 text-warning" /> This game is already in your library, so nothing new was imported.</div>
          )}
          <div className="flex flex-wrap gap-2">
            {id !== undefined && <Button asChild><Link href={`/games/${id}`}>Open the game</Link></Button>}
            <Button variant="secondary" onClick={() => { startOver(); setPhoto(null); }}><ScanLine /> Scan another sheet</Button>
          </div>
        </CardContent>
      </Card>
    );
  }

  // ------------------------------------------------------------------ step 2: review
  if (draft) {
    const rows: { n: number; white?: ScanMove; black?: ScanMove }[] = [];
    draft.moves.forEach((m) => {
      if (!rows[m.moveNumber - 1]) rows[m.moveNumber - 1] = { n: m.moveNumber };
      rows[m.moveNumber - 1][m.side] = m;
    });
    const addIndex = draft.moves.length;
    const sel = selected === null ? null : selected >= addIndex ? null : draft.moves[selected];
    const addingAtEnd = selected === addIndex && finalFen !== null;
    const boardFen = addingAtEnd ? finalFen : sel?.fenBefore ?? null;
    const arrows: BoardArrow[] = [];
    const highlights: Record<string, string> = {};
    if (sel && boardFen) {
      sel.candidates.filter((c) => c !== sel.san).forEach((c) => {
        const a = squaresOf(boardFen, c);
        if (a) arrows.push({ ...a, color: "rgba(79,140,255,0.7)" });
      });
      if (sel.uci) {
        highlights[sel.uci.slice(0, 2)] = "rgba(255,176,32,0.45)";
        highlights[sel.uci.slice(2, 4)] = "rgba(255,176,32,0.45)";
      }
    }
    const busy = validate.isPending || importPgn.isPending || setColor.isPending;
    const toCheck = draft.counts.unclear + draft.counts.unchecked;

    function boardMove(from: string, to: string, piece: string): boolean {
      if (!boardFen || selected === null) return false;
      const isPawn = piece.toLowerCase().endsWith("p");
      const promotion = isPawn && (to.endsWith("8") || to.endsWith("1")) ? "q" : undefined;
      try {
        const m = new Chess(boardFen).move({ from, to, promotion });
        setMove(selected, m.san);
        return true;
      } catch {
        return false;
      }
    }

    return (
      <div className="grid gap-6 xl:grid-cols-[minmax(0,5fr)_minmax(0,7fr)]">
        {/* the photo, to compare against */}
        <Card className="self-start xl:sticky xl:top-6">
          <CardContent className="space-y-3">
            <div className="flex items-center justify-between gap-2">
              <p className="text-sm font-medium">Your scoresheet</p>
              {photo?.url && (
                <Button size="sm" variant="ghost" onClick={() => setZoom(!zoom)} aria-pressed={zoom}>
                  {zoom ? <ZoomOut /> : <ZoomIn />} {zoom ? "Fit" : "Zoom"}
                </Button>
              )}
            </div>
            {photo?.url ? (
              <div className={cn("overflow-auto rounded-lg border border-border bg-bg", zoom ? "max-h-[75vh]" : "max-h-[70vh]")}>
                {/* eslint-disable-next-line @next/next/no-img-element -- local object URL preview */}
                <img src={photo.url} alt="Uploaded scoresheet" className={cn("block", zoom ? "w-[200%] max-w-none" : "w-full")} />
              </div>
            ) : (
              <p className="rounded-lg border border-border bg-bg p-6 text-center text-xs text-subtle">
                {photo ? "This browser can't preview HEIC photos, but the sheet was read." : "No preview."}
              </p>
            )}
            <Button size="sm" variant="secondary" onClick={startOver}><RotateCcw /> Start over</Button>
          </CardContent>
        </Card>

        <div className="space-y-6">
          {/* game details */}
          <Card>
            <CardContent className="space-y-4">
              <div className="grid gap-3 sm:grid-cols-2">
                <div><Label htmlFor="scan-white">White</Label><Input id="scan-white" maxLength={80} value={headers.white} onChange={(e) => setHeaders({ ...headers, white: e.target.value })} /></div>
                <div><Label htmlFor="scan-black">Black</Label><Input id="scan-black" maxLength={80} value={headers.black} onChange={(e) => setHeaders({ ...headers, black: e.target.value })} /></div>
                <div><Label htmlFor="scan-event">Event</Label><Input id="scan-event" maxLength={80} value={headers.event} onChange={(e) => setHeaders({ ...headers, event: e.target.value })} placeholder="e.g. Club championship, round 3" /></div>
                <div className="grid grid-cols-2 gap-3">
                  <div><Label htmlFor="scan-date">Date</Label><Input id="scan-date" maxLength={20} value={headers.date} onChange={(e) => setHeaders({ ...headers, date: e.target.value })} placeholder="YYYY.MM.DD" /></div>
                  <div>
                    <Label htmlFor="scan-result">Result</Label>
                    <Select id="scan-result" value={headers.result} onChange={(e) => setHeaders({ ...headers, result: e.target.value })}>
                      <option value="">Unknown</option>
                      <option value="1-0">1-0</option>
                      <option value="0-1">0-1</option>
                      <option value="1/2-1/2">½-½</option>
                    </Select>
                  </div>
                </div>
              </div>
              <div>
                <p className="mb-1.5 text-xs font-medium text-muted">Which side did you play?</p>
                <div className="flex flex-wrap gap-2" role="radiogroup" aria-label="Your side">
                  {(["WHITE", "BLACK"] as const).map((c) => (
                    <Button key={c} size="sm" role="radio" aria-checked={side === c} variant={side === c ? "primary" : "secondary"} onClick={() => setSide(c)}>
                      {c === "WHITE" ? "White" : "Black"}{(c === "WHITE" ? headers.white : headers.black) ? ` (${c === "WHITE" ? headers.white : headers.black})` : ""}
                    </Button>
                  ))}
                </div>
              </div>
            </CardContent>
          </Card>

          {/* moves */}
          <Card>
            <CardContent className="space-y-4">
              <div className="flex flex-wrap items-center gap-2 text-xs">
                <Badge className={statusStyle.OK.chip}>{draft.counts.ok} read correctly</Badge>
                {draft.counts.corrected > 0 && <Badge className={statusStyle.CORRECTED.chip}>{draft.counts.corrected} auto-corrected</Badge>}
                {toCheck > 0 && <Badge className={statusStyle.UNCLEAR.chip}>{toCheck} to check</Badge>}
                {validate.isPending && <Loader2 className="size-4 animate-spin text-muted" aria-label="Checking" />}
              </div>
              <p className="text-xs text-subtle">
                {toCheck > 0
                  ? "Red moves need you: compare them with the photo and pick the right one. Yellow moves were fixed automatically; click one to check it."
                  : "Every move is legal. Glance over the yellow (auto-corrected) moves, then import."}
              </p>

              <div ref={listRef} className="grid max-h-[22rem] grid-cols-[2.5rem_1fr_1fr] gap-x-1 gap-y-0.5 overflow-y-auto rounded-lg border border-border bg-bg p-2 font-mono text-sm" role="grid" aria-label="Moves read from the scoresheet">
                {rows.map((r) => (
                  <div key={r.n} className="contents" role="row">
                    <span className="py-1 pr-1 text-right text-subtle" role="rowheader">{r.n}.</span>
                    {(["white", "black"] as const).map((s) => {
                      const m = r[s];
                      if (!m) return <span key={s} />;
                      const i = m.ply - 1;
                      return (
                        <button
                          key={s}
                          type="button"
                          role="gridcell"
                          data-ply={i}
                          onClick={() => { setSelected(i); setTyped(""); }}
                          title={m.note ?? statusStyle[m.status].label}
                          aria-label={`Move ${m.moveNumber} ${m.side}: ${m.san ?? (m.read || "blank")}, ${statusStyle[m.status].label}`}
                          aria-selected={selected === i}
                          className={cn("rounded px-2 py-1 text-left transition-colors", statusStyle[m.status].cell, selected === i && "ring-2 ring-accent")}
                        >
                          {m.san ?? (m.read || "—")}
                          {m.status === "CORRECTED" && <span className="ml-1.5 text-[10px] text-subtle line-through">{m.read}</span>}
                        </button>
                      );
                    })}
                  </div>
                ))}
                {finalFen && (
                  <button type="button" data-ply={addIndex} onClick={() => { setSelected(addIndex); setTyped(""); }}
                          className={cn("col-span-3 mt-1 flex items-center justify-center gap-1 rounded py-1 text-xs text-subtle hover:bg-elevated hover:text-fg", addingAtEnd && "ring-2 ring-accent")}>
                    <Plus className="size-3" /> Add a missing move at the end
                  </button>
                )}
              </div>

              {/* editor for the selected move */}
              {(sel || addingAtEnd) && (
                <div className="grid gap-4 rounded-xl border border-border bg-bg p-4 md:grid-cols-[minmax(0,1fr)_minmax(0,16rem)]">
                  <div className="space-y-3">
                    {sel ? (
                      <>
                        <div className="flex flex-wrap items-center gap-2">
                          <p className="text-sm font-medium">Move {sel.moveNumber}, {sel.side === "white" ? "White" : "Black"}</p>
                          <Badge className={statusStyle[sel.status].chip}>{statusStyle[sel.status].label}</Badge>
                        </div>
                        <p className="text-xs text-muted">Written on the sheet: <span className="font-mono text-fg">{sel.read || "(blank)"}</span></p>
                        {sel.note && <p className="text-xs text-subtle">{sel.note}</p>}
                      </>
                    ) : (
                      <p className="text-sm font-medium">Add move {Math.floor(addIndex / 2) + 1}, {addIndex % 2 === 0 ? "White" : "Black"}</p>
                    )}

                    {sel && (sel.san || sel.candidates.length > 0) && sel.status !== "OK" && sel.status !== "UNCHECKED" && (
                      <div className="flex flex-wrap gap-2">
                        {[...new Set([...(sel.san ? [sel.san] : []), ...sel.candidates])].map((c) => (
                          <Button key={c} size="sm" variant={c === sel.san && readAsWritten(sel) ? "primary" : "secondary"} disabled={busy} onClick={() => setMove(selected!, c)} className="font-mono">
                            {c !== sel.san ? `Use ${c}` : sel.status === "CORRECTED" ? `Keep ${c}` : readAsWritten(sel) ? `Yes, ${c}` : `Use ${c}`}
                          </Button>
                        ))}
                      </div>
                    )}

                    <form className="flex gap-2" onSubmit={(e) => { e.preventDefault(); setMove(selected!, typed); }}>
                      <Input aria-label="Type the correct move" placeholder={sel?.status === "OK" ? "Change to…" : "Type the move, e.g. Nf3"} value={typed} maxLength={20} onChange={(e) => setTyped(e.target.value)} className="font-mono" />
                      <Button type="submit" size="md" variant="secondary" disabled={busy || !typed.trim()}>Use</Button>
                    </form>

                    {sel && (
                      <div className="flex flex-wrap gap-2">
                        <Button size="sm" variant="ghost" disabled={busy} onClick={() => insertBefore(selected!)}><Plus /> Insert a move before</Button>
                        <Button size="sm" variant="ghost" disabled={busy} onClick={() => remove(selected!)}><Trash2 /> Delete this move</Button>
                      </div>
                    )}
                    <InlineError error={validate.error} />
                  </div>

                  <div>
                    {boardFen ? (
                      <>
                        <ChessBoard id="scan-board" fen={boardFen} orientation={side === "BLACK" ? "black" : "white"} arrows={arrows} highlights={highlights} draggable={!busy} onDrop={boardMove} />
                        <p className="mt-1.5 text-[11px] text-subtle">Position before this move. Drag a piece to play the right move{arrows.length > 0 ? "; blue arrows are suggestions" : ""}.</p>
                      </>
                    ) : (
                      <p className="rounded-lg border border-border p-4 text-xs text-subtle">Fix the earlier red move first; then this move can be checked on the board.</p>
                    )}
                  </div>
                </div>
              )}
            </CardContent>
          </Card>

          {/* confirm */}
          <Card>
            <CardContent className="space-y-3">
              <div className="flex flex-wrap items-center gap-3">
                <Button onClick={confirmImport} disabled={busy || !draft.complete || !side}>
                  {importPgn.isPending || setColor.isPending ? <Loader2 className="animate-spin" /> : <CheckCircle2 />} Import this game
                </Button>
                <span className="text-xs text-subtle">
                  {!draft.complete ? "Check the red moves first." : !side ? "Choose which side you played." : `${draft.moves.length} moves will be imported and analysed.`}
                </span>
              </div>
              {confirmError && <p className="text-sm text-error" role="alert">{confirmError}</p>}
              <InlineError error={importPgn.error ?? setColor.error ?? validate.error} />
            </CardContent>
          </Card>
        </div>
      </div>
    );
  }

  // ------------------------------------------------------------------ step 1: choose a photo
  return (
    <div className="grid gap-6 lg:grid-cols-[3fr_2fr]">
      <Card>
        <CardContent className="space-y-5">
          {status.data && !configured && (
            <div className="rounded-xl border border-warning/30 bg-warning-soft p-4 text-sm text-warning" role="status">
              {local ? (
                <>Scoresheet scanning isn&apos;t set up on this server yet. Set <span className="font-mono">OCR_SERVICE_URL</span> in the backend&apos;s <span className="font-mono">.env</span> file and start the OCR service.</>
              ) : (
                <>Scoresheet scanning isn&apos;t set up on this server yet. Add <span className="font-mono">GEMINI_API_KEY</span> to the backend&apos;s <span className="font-mono">.env</span> file and restart it.</>
              )}
            </div>
          )}
          <div
            role="button"
            tabIndex={0}
            aria-disabled={!configured}
            onClick={() => configured && fileRef.current?.click()}
            onKeyDown={(e) => configured && (e.key === "Enter" || e.key === " ") && fileRef.current?.click()}
            onDragOver={(e) => { e.preventDefault(); if (configured) setDragging(true); }}
            onDragLeave={() => setDragging(false)}
            onDrop={(e) => { e.preventDefault(); setDragging(false); if (configured) choosePhoto(e.dataTransfer.files[0]); }}
            className={cn(
              "flex flex-col items-center justify-center rounded-xl border border-dashed px-6 py-10 text-center transition-colors",
              configured ? "cursor-pointer" : "cursor-not-allowed opacity-60",
              dragging ? "border-accent bg-accent-soft" : "border-border-strong hover:border-accent/60",
            )}
          >
            {photo?.url ? (
              // eslint-disable-next-line @next/next/no-img-element -- local object URL preview
              <img src={photo.url} alt="Selected scoresheet" className="mb-3 max-h-56 rounded-lg border border-border object-contain" />
            ) : (
              <ImageUp className="mb-3 size-6 text-muted" />
            )}
            {photo ? (
              <p className="text-sm"><span className="font-medium">{photo.file.name}</span> <span className="text-subtle">({Math.ceil(photo.file.size / 1024)} KB)</span></p>
            ) : (
              <>
                <p className="text-sm font-medium">Drop a photo of your scoresheet here, or click to browse</p>
                <p className="mt-1 text-xs text-subtle">{local ? "JPG, PNG or WEBP" : "JPG, PNG, WEBP or iPhone HEIC"} · up to {maxMb} MB · one game per photo · whole sheet, flat, from above</p>
              </>
            )}
            <input ref={fileRef} type="file" accept={ACCEPT} className="hidden" onChange={(e) => { choosePhoto(e.target.files?.[0] ?? undefined); e.target.value = ""; }} />
            <input ref={cameraRef} type="file" accept="image/*" capture="environment" className="hidden" onChange={(e) => { choosePhoto(e.target.files?.[0] ?? undefined); e.target.value = ""; }} />
          </div>

          {clientError && <p className="text-sm text-error">{clientError}</p>}
          <InlineError error={scan.error} />

          <div className="flex flex-wrap items-center gap-3">
            <Button onClick={read} disabled={!photo || !configured || scan.isPending}>
              {scan.isPending ? <Loader2 className="animate-spin" /> : <ScanLine />} Read scoresheet
            </Button>
            <Button variant="secondary" className="sm:hidden" disabled={!configured || scan.isPending} onClick={() => cameraRef.current?.click()}>
              <Camera /> Take a photo
            </Button>
            {scan.isPending && <span className="text-xs text-subtle" aria-live="polite">{local ? "Reading the handwriting… this takes a few seconds." : "Reading the handwriting… this usually takes 30–90 seconds."}</span>}
          </div>

          <p className="text-xs text-muted">
            Tip: for the most accurate scans, play on a{" "}
            <Link href="/templates" className="text-accent hover:underline">Checkmate AI scoresheet</Link>. You can design and print your own.
          </p>
          <p className="flex gap-2 text-xs text-subtle">
            <ShieldCheck className="mt-0.5 size-3.5 shrink-0" />
            <span>
              {local
                ? "Your photo is read on Checkmate AI's own server and isn't sent to any outside service or stored. Nothing is saved until you confirm the moves."
                : "To read the handwriting, your photo is sent to Google's Gemini AI. Checkmate AI doesn't store the photo, and nothing is saved until you confirm the moves."}
            </span>
          </p>
        </CardContent>
      </Card>

      <Card>
        <CardContent className="space-y-3 text-sm">
          <p className="font-medium">For the best result</p>
          <ul className="list-disc space-y-1.5 pl-5 text-xs text-muted">
            <li>Lay the sheet flat in good light, without shadows across it.</li>
            <li>Fit the whole sheet in the photo, including the players&apos; names.</li>
            <li>One game per photo, one side of the sheet.</li>
            <li>After reading, every move is checked against the rules of chess. You confirm anything unclear before it&apos;s saved.</li>
          </ul>
        </CardContent>
      </Card>
    </div>
  );
}
