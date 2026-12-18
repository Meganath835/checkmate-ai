"use client";

import { CheckCircle2, FileUp, History, Loader2, ScanLine } from "lucide-react";
import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { Suspense, useEffect, useRef, useState } from "react";
import { ScoresheetScanner } from "@/components/scoresheet/scoresheet-scanner";
import { PageHeader, SectionTitle } from "@/components/shared/page";
import { InlineError } from "@/components/shared/states";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Input, Label } from "@/components/ui/form";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { cn, formatRelative } from "@/lib/format";
import { useEnqueueAnalysis, useImportHistory, useImportPgn, useProfile, useSettings } from "@/lib/queries";
import type { ImportResult } from "@/lib/types";

const MAX_BYTES = 5 * 1024 * 1024;

export default function ImportPage() {
  // useSearchParams needs a Suspense boundary in Next.js.
  return <Suspense><ImportPageContent /></Suspense>;
}

function ImportPageContent() {
  // /import?tab=scan opens the scoresheet scanner directly.
  const initialTab = useSearchParams().get("tab") === "scan" ? "scan" : "pgn";
  const profile = useProfile();
  const settings = useSettings();
  const history = useImportHistory();
  const importPgn = useImportPgn();
  const analyse = useEnqueueAnalysis();
  const inputRef = useRef<HTMLInputElement>(null);
  const [file, setFile] = useState<File | null>(null);
  const [username, setUsername] = useState("");
  const [dragging, setDragging] = useState(false);
  const [clientError, setClientError] = useState<string | null>(null);
  const [result, setResult] = useState<ImportResult | null>(null);

  useEffect(() => {
    if (profile.data && profile.data.usernames.length > 0 && !username) setUsername(profile.data.usernames[0]);
  }, [profile.data, username]);

  function pick(f: File | undefined) {
    setResult(null);
    setClientError(null);
    if (!f) return;
    if (!/\.(pgn|txt)$/i.test(f.name)) return setClientError("Please choose a .pgn file.");
    if (f.size > MAX_BYTES) return setClientError("The file is larger than 5 MB.");
    setFile(f);
  }

  async function submit() {
    if (!file) return;
    const r = await importPgn.mutateAsync({ file, username: username.trim() || undefined });
    setResult(r);
    setFile(null);
  }

  return (
    <>
      <PageHeader
        title="Import games"
        description="Upload a PGN file with one or many games, or scan a handwritten scoresheet from an over-the-board game. Every move is checked against the rules of chess before it's saved."
      />
      <Tabs defaultValue={initialTab}>
        <TabsList className="mb-6">
          <TabsTrigger value="pgn"><FileUp className="mr-1.5 inline size-3.5" />PGN file</TabsTrigger>
          <TabsTrigger value="scan"><ScanLine className="mr-1.5 inline size-3.5" />Scan scoresheet</TabsTrigger>
        </TabsList>
        <TabsContent value="scan"><ScoresheetScanner /></TabsContent>
        <TabsContent value="pgn">
      <div className="grid gap-6 lg:grid-cols-[3fr_2fr]">
        <Card>
          <CardContent className="space-y-5">
            <div
              role="button"
              tabIndex={0}
              onClick={() => inputRef.current?.click()}
              onKeyDown={(e) => (e.key === "Enter" || e.key === " ") && inputRef.current?.click()}
              onDragOver={(e) => { e.preventDefault(); setDragging(true); }}
              onDragLeave={() => setDragging(false)}
              onDrop={(e) => { e.preventDefault(); setDragging(false); pick(e.dataTransfer.files[0]); }}
              className={cn(
                "flex cursor-pointer flex-col items-center justify-center rounded-xl border border-dashed px-6 py-12 text-center transition-colors",
                dragging ? "border-accent bg-accent-soft" : "border-border-strong hover:border-accent/60",
              )}
            >
              <FileUp className="mb-3 size-6 text-muted" />
              {file ? (
                <p className="text-sm"><span className="font-medium">{file.name}</span> <span className="text-subtle">({Math.ceil(file.size / 1024)} KB)</span></p>
              ) : (
                <>
                  <p className="text-sm font-medium">Drop a PGN file here, or click to browse</p>
                  <p className="mt-1 text-xs text-subtle">.pgn up to 5 MB · up to 500 games per file</p>
                </>
              )}
              <input ref={inputRef} type="file" accept=".pgn,.txt" className="hidden" onChange={(e) => pick(e.target.files?.[0] ?? undefined)} />
            </div>

            <div>
              <Label htmlFor="username">Your username in these games</Label>
              <Input id="username" value={username} onChange={(e) => setUsername(e.target.value)} placeholder="e.g. your Lichess or Chess.com name" maxLength={80} />
              <p className="mt-1.5 text-xs text-subtle">Used to work out which side you played. Saved to your profile. Games where it can&apos;t be matched can be assigned later.</p>
            </div>

            {clientError && <p className="text-sm text-error">{clientError}</p>}
            <InlineError error={importPgn.error} />

            <div className="flex items-center gap-3">
              <Button onClick={submit} disabled={!file || importPgn.isPending}>
                {importPgn.isPending ? <Loader2 className="animate-spin" /> : <FileUp />} Import
              </Button>
              {settings.data && (
                <span className="text-xs text-subtle">
                  {settings.data.autoAnalyze ? "Stockfish analysis starts automatically after import." : "Automatic analysis is off (Settings)."}
                </span>
              )}
            </div>

            {result && (
              <div className="rounded-xl border border-border bg-bg p-4" aria-live="polite">
                <div className="flex items-center gap-2 text-sm font-medium">
                  <CheckCircle2 className="size-4 text-success" /> {result.fileName}
                </div>
                <dl className="mt-3 grid grid-cols-2 gap-3 sm:grid-cols-4">
                  {[["Found", result.gamesFound], ["Imported", result.imported], ["Duplicates", result.duplicates], ["Failed", result.failed]].map(([k, v]) => (
                    <div key={k as string}><dt className="text-xs text-subtle">{k}</dt><dd className="font-mono text-lg">{v}</dd></div>
                  ))}
                </dl>
                {result.unresolvedSide > 0 && (
                  <p className="mt-3 text-xs text-warning">
                    {result.unresolvedSide} game(s) didn&apos;t match your username. <Link href="/games?filter=NEEDS_SIDE" className="underline">Choose your side</Link> so they count toward your profile.
                  </p>
                )}
                {result.errors.length > 0 && (
                  <details className="mt-3 text-xs">
                    <summary className="cursor-pointer text-muted">Show {result.errors.length} problem(s)</summary>
                    <ul className="mt-2 space-y-1 text-subtle">
                      {result.errors.map((e) => (
                        <li key={e.gameIndex}>Game #{e.gameIndex}{e.white ? ` (${e.white} vs ${e.black ?? "?"})` : ""}: {e.message}</li>
                      ))}
                    </ul>
                  </details>
                )}
                <div className="mt-4 flex flex-wrap gap-2">
                  <Button size="sm" variant="secondary" asChild><Link href="/games">View games</Link></Button>
                  {settings.data && !settings.data.autoAnalyze && result.imported > 0 && (
                    <Button size="sm" onClick={() => analyse.mutate({ gameIds: result.importedGameIds })} disabled={analyse.isPending || analyse.isSuccess}>
                      {analyse.isSuccess ? "Analysis queued" : "Analyse imported games"}
                    </Button>
                  )}
                </div>
                <InlineError error={analyse.error} />
              </div>
            )}
          </CardContent>
        </Card>

        <section>
          <SectionTitle>Import history</SectionTitle>
          <Card className="divide-y divide-border">
            {history.data?.length === 0 && (
              <CardContent className="flex items-center gap-2 text-sm text-muted"><History className="size-4" /> No imports yet.</CardContent>
            )}
            {history.data?.map((h) => (
              <div key={h.id} className="px-5 py-3">
                <div className="flex justify-between gap-2 text-sm"><span className="truncate">{h.fileName}</span><span className="shrink-0 text-xs text-subtle">{formatRelative(h.createdAt)}</span></div>
                <p className="mt-0.5 text-xs text-subtle">{h.imported} imported · {h.duplicates} duplicates · {h.failed} failed</p>
              </div>
            ))}
          </Card>
        </section>
      </div>
        </TabsContent>
      </Tabs>
    </>
  );
}
