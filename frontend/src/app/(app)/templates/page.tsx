"use client";

import { Download, ExternalLink, FilePlus2, Loader2, Pencil, Printer, Save, Trash2 } from "lucide-react";
import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import { PageHeader } from "@/components/shared/page";
import { EmptyState, ErrorState, InlineError, LoadingCards } from "@/components/shared/states";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input, Label, Switch } from "@/components/ui/form";
import { api, ApiError } from "@/lib/api";
import { cn, formatRelative } from "@/lib/format";
import { useDeleteTemplate, useSaveTemplate, useTemplateDefaults, useTemplates } from "@/lib/queries";
import type { ScoresheetTemplate, TemplateConfig, TemplateField } from "@/lib/types";

const FIELDS: { value: TemplateField; label: string }[] = [
  { value: "EVENT", label: "Event" },
  { value: "ROUND", label: "Round" },
  { value: "BOARD", label: "Board" },
  { value: "DATE", label: "Date" },
  { value: "WHITE", label: "White" },
  { value: "BLACK", label: "Black" },
  { value: "WHITE_RATING", label: "White rating" },
  { value: "BLACK_RATING", label: "Black rating" },
  { value: "TIME_CONTROL", label: "Time control" },
  { value: "RESULT", label: "Result" },
];
const MOVES = [40, 60, 80, 100] as const;
const COLUMNS = [1, 2, 3] as const;

interface Draft {
  id?: number;
  name: string;
  config: TemplateConfig;
}

function summary(c: TemplateConfig) {
  const extras = [c.logo && "logo", c.notes && "notes", c.signatures && "signatures"].filter(Boolean).join(" + ");
  return `${c.moves} moves · ${c.columns} column${c.columns > 1 ? "s" : ""} · ${c.fields.length} header box${c.fields.length === 1 ? "" : "es"}${extras ? ` · ${extras}` : ""}`;
}

function fileName(text: string) {
  return (text.replace(/[^A-Za-z0-9 _-]/g, "").trim() || "scoresheet") + ".pdf";
}

function saveFile(blob: Blob, name: string) {
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = name;
  a.click();
  setTimeout(() => URL.revokeObjectURL(url), 10_000);
}

/** Live PDF preview of unsaved settings, fetched a moment after the last change. */
function usePreview(config: TemplateConfig | null) {
  const [url, setUrl] = useState<string | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [loading, setLoading] = useState(false);
  const latest = useRef(0);
  const key = config ? JSON.stringify(config) : "";

  useEffect(() => {
    if (!key) return;
    const ticket = ++latest.current;
    setLoading(true);
    const timer = setTimeout(async () => {
      try {
        const blob = await api.postBlob("/scoresheet-templates/pdf", JSON.parse(key));
        if (ticket !== latest.current) return;
        setUrl((old) => {
          if (old) URL.revokeObjectURL(old);
          return URL.createObjectURL(blob);
        });
        setError(null);
      } catch (e) {
        if (ticket === latest.current) setError(e);
      } finally {
        if (ticket === latest.current) setLoading(false);
      }
    }, 400);
    return () => clearTimeout(timer);
  }, [key]);

  useEffect(() => () => { if (url) URL.revokeObjectURL(url); }, [url]);
  return { url, error, loading };
}

export default function TemplatesPage() {
  const defaults = useTemplateDefaults();
  const templates = useTemplates();
  const save = useSaveTemplate();
  const remove = useDeleteTemplate();
  const [draft, setDraft] = useState<Draft | null>(null);
  const [downloadError, setDownloadError] = useState<unknown>(null);
  const [downloading, setDownloading] = useState<number | "draft" | null>(null);
  const [saved, setSaved] = useState(false);

  useEffect(() => {
    if (!draft && defaults.data) setDraft({ name: "My scoresheet", config: defaults.data });
  }, [draft, defaults.data]);

  const preview = usePreview(draft?.config ?? null);
  const tooTight = preview.error instanceof ApiError && preview.error.code === "LAYOUT_TOO_TIGHT";

  function set<K extends keyof TemplateConfig>(key: K, value: TemplateConfig[K]) {
    setSaved(false);
    setDraft((d) => (d ? { ...d, config: { ...d.config, [key]: value } } : d));
  }

  function toggleField(f: TemplateField) {
    if (!draft) return;
    const on = draft.config.fields.includes(f);
    // Keep the printed order the same as the list on screen.
    const next = FIELDS.map((x) => x.value).filter((v) => (v === f ? !on : draft.config.fields.includes(v)));
    set("fields", next);
  }

  function edit(t: ScoresheetTemplate) {
    setSaved(false);
    save.reset();
    setDraft({ id: t.id, name: t.name, config: t.config });
    window.scrollTo({ top: 0, behavior: "smooth" });
  }

  function startNew() {
    if (!defaults.data) return;
    setSaved(false);
    save.reset();
    setDraft({ name: "My scoresheet", config: defaults.data });
  }

  async function onSave(asNew: boolean) {
    if (!draft) return;
    try {
      const t = await save.mutateAsync({ id: asNew ? undefined : draft.id, name: draft.name, config: draft.config });
      setDraft({ id: t.id, name: t.name, config: t.config });
      setSaved(true);
    } catch {
      // shown under the buttons via save.error
    }
  }

  async function download(target: ScoresheetTemplate | "draft") {
    setDownloadError(null);
    setDownloading(target === "draft" ? "draft" : target.id);
    try {
      if (target === "draft" && draft) {
        saveFile(await api.postBlob("/scoresheet-templates/pdf?download=true", draft.config), fileName(draft.name || draft.config.title));
      } else if (target !== "draft") {
        saveFile(await api.getBlob(`/scoresheet-templates/${target.id}/pdf`), fileName(target.name));
      }
    } catch (e) {
      setDownloadError(e);
    } finally {
      setDownloading(null);
    }
  }

  if (defaults.error) return <ErrorState error={defaults.error} onRetry={() => defaults.refetch()} />;
  if (!draft) return <LoadingCards count={2} />;
  const c = draft.config;

  return (
    <>
      <PageHeader
        title="Scoresheet templates"
        description="Design your own printable scoresheet. Games written on it scan more accurately: the corner squares and QR code tell the scanner exactly where every move box is."
        actions={<Button variant="secondary" onClick={startNew}><FilePlus2 /> New template</Button>}
      />

      <div className="grid gap-6 lg:grid-cols-[minmax(0,5fr)_minmax(0,6fr)]">
        <Card>
          <CardHeader>
            <div>
              <CardTitle>{draft.id ? "Edit template" : "New template"}</CardTitle>
              <CardDescription>Changes show in the preview straight away.</CardDescription>
            </div>
          </CardHeader>
          <CardContent className="space-y-5">
            <div className="grid gap-4 sm:grid-cols-2">
              <div>
                <Label htmlFor="tpl-name">Template name</Label>
                <Input id="tpl-name" value={draft.name} maxLength={60} onChange={(e) => { setSaved(false); setDraft({ ...draft, name: e.target.value }); }} />
              </div>
              <div>
                <Label htmlFor="tpl-title">Title printed on the sheet</Label>
                <Input id="tpl-title" value={c.title} maxLength={60} placeholder="Chess scoresheet" onChange={(e) => set("title", e.target.value)} />
              </div>
            </div>

            <fieldset>
              <legend className="mb-2 text-sm font-medium">Number of moves</legend>
              <div className="flex flex-wrap gap-2" role="radiogroup">
                {MOVES.map((m) => (
                  <Choice key={m} active={c.moves === m} onClick={() => set("moves", m)}>{m}</Choice>
                ))}
              </div>
            </fieldset>

            <fieldset>
              <legend className="mb-2 text-sm font-medium">Move columns side by side</legend>
              <div className="flex flex-wrap gap-2" role="radiogroup">
                {COLUMNS.map((n) => (
                  <Choice key={n} active={c.columns === n} onClick={() => set("columns", n)}>
                    {n} column{n > 1 ? "s" : ""} <span className="text-subtle">({Math.ceil(c.moves / n)} rows)</span>
                  </Choice>
                ))}
              </div>
            </fieldset>

            <fieldset>
              <legend className="mb-2 text-sm font-medium">Header boxes</legend>
              <div className="flex flex-wrap gap-2">
                {FIELDS.map((f) => (
                  <Choice key={f.value} active={c.fields.includes(f.value)} onClick={() => toggleField(f.value)} role="checkbox">
                    {f.label}
                  </Choice>
                ))}
              </div>
            </fieldset>

            <div className="space-y-3">
              <label className="flex items-center justify-between gap-3 text-sm">
                <span>Logo <span className="text-subtle">(placeholder: the Checkmate AI crown)</span></span>
                <Switch checked={c.logo} onCheckedChange={(v) => set("logo", v)} />
              </label>
              <label className="flex items-center justify-between gap-3 text-sm">Notes box at the bottom <Switch checked={c.notes} onCheckedChange={(v) => set("notes", v)} /></label>
              <label className="flex items-center justify-between gap-3 text-sm">Signature lines <Switch checked={c.signatures} onCheckedChange={(v) => set("signatures", v)} /></label>
            </div>

            {tooTight && (
              <p className="rounded-lg border border-warning/30 bg-warning-soft px-3 py-2 text-sm text-warning" role="status">
                {(preview.error as ApiError).message}
              </p>
            )}

            <div className="flex flex-wrap items-center gap-2 border-t border-border pt-4">
              <Button onClick={() => onSave(false)} disabled={save.isPending || tooTight || !draft.name.trim()}>
                {save.isPending ? <Loader2 className="animate-spin" /> : <Save />} {draft.id ? "Save changes" : "Save template"}
              </Button>
              {draft.id && (
                <Button variant="secondary" onClick={() => onSave(true)} disabled={save.isPending || tooTight || !draft.name.trim()}>
                  Save as new
                </Button>
              )}
              <Button variant="secondary" onClick={() => download("draft")} disabled={tooTight || downloading === "draft"}>
                {downloading === "draft" ? <Loader2 className="animate-spin" /> : <Download />} Download PDF
              </Button>
              {saved && <span className="text-xs text-success" role="status">Saved</span>}
            </div>
            <InlineError error={save.error} />
            <InlineError error={downloadError} />
            <p className="flex gap-2 text-xs text-subtle">
              <Printer className="mt-0.5 size-3.5 shrink-0" />
              <span>
                Print at 100% (&ldquo;Actual size&rdquo;) on A4. After the game, photograph the whole sheet with all four corner squares
                and the QR code visible, then scan it in <Link href="/import?tab=scan" className="text-accent hover:underline">Import → Scan scoresheet</Link>.
              </span>
            </p>
          </CardContent>
        </Card>

        <Card className="flex flex-col">
          <CardHeader>
            <div>
              <CardTitle>Preview</CardTitle>
              <CardDescription>{summary(c)}</CardDescription>
            </div>
            {preview.url && !tooTight && (
              <a href={preview.url} target="_blank" rel="noreferrer" className="inline-flex items-center gap-1 text-xs text-accent hover:underline">
                Open <ExternalLink className="size-3" />
              </a>
            )}
          </CardHeader>
          <CardContent className="relative flex-1">
            {preview.error && !tooTight ? (
              <ErrorState error={preview.error} />
            ) : preview.url ? (
              <iframe
                title="Scoresheet preview"
                src={`${preview.url}#toolbar=0&navpanes=0&view=FitH`}
                className={cn("aspect-[210/297] w-full rounded-lg border border-border bg-white transition-opacity", (preview.loading || tooTight) && "opacity-50")}
              />
            ) : (
              <div className="aspect-[210/297] w-full animate-pulse rounded-lg bg-elevated" />
            )}
            {preview.loading && <Loader2 className="absolute right-8 top-4 size-4 animate-spin text-muted" aria-label="Updating preview" />}
          </CardContent>
        </Card>
      </div>

      <section className="mt-10">
        <h2 className="mb-3 text-sm font-semibold">Saved templates</h2>
        {templates.isLoading ? (
          <LoadingCards count={2} />
        ) : templates.error ? (
          <ErrorState error={templates.error} onRetry={() => templates.refetch()} />
        ) : !templates.data?.length ? (
          <EmptyState icon={Printer} title="No saved templates yet" description="Design a scoresheet above and save it to print it again any time." />
        ) : (
          <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-3">
            {templates.data.map((t) => (
              <Card key={t.id} className={cn("p-4", draft.id === t.id && "border-accent/60")}>
                <p className="truncate text-sm font-medium">{t.name}</p>
                <p className="mt-0.5 truncate text-xs text-muted">{t.config.title}</p>
                <p className="mt-2 text-xs text-subtle">{summary(t.config)}</p>
                <p className="mt-0.5 text-xs text-subtle">Updated {formatRelative(t.updatedAt)}</p>
                <div className="mt-3 flex flex-wrap gap-2">
                  <Button size="sm" variant="secondary" onClick={() => download(t)} disabled={downloading === t.id}>
                    {downloading === t.id ? <Loader2 className="animate-spin" /> : <Download />} PDF
                  </Button>
                  <Button size="sm" variant="ghost" onClick={() => edit(t)}><Pencil /> Edit</Button>
                  <Button
                    size="sm"
                    variant="ghost"
                    aria-label={`Delete ${t.name}`}
                    disabled={remove.isPending}
                    onClick={() => {
                      if (!window.confirm(`Delete the template "${t.name}"?`)) return;
                      remove.mutate(t.id, { onSuccess: () => { if (draft.id === t.id) setDraft({ ...draft, id: undefined }); } });
                    }}
                  >
                    <Trash2 />
                  </Button>
                </div>
              </Card>
            ))}
          </div>
        )}
        <InlineError error={remove.error} />
      </section>
    </>
  );
}

function Choice({ active, onClick, children, role = "radio" }: {
  active: boolean;
  onClick: () => void;
  children: React.ReactNode;
  role?: "radio" | "checkbox";
}) {
  return (
    <button
      type="button"
      role={role}
      aria-checked={active}
      onClick={onClick}
      className={cn(
        "rounded-lg border px-3 py-1.5 text-sm transition-colors",
        active ? "border-accent bg-accent-soft text-fg" : "border-border text-muted hover:border-border-strong hover:text-fg",
      )}
    >
      {children}
    </button>
  );
}
