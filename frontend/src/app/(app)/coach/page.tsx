"use client";

import { KeyRound, Loader2, MessageSquareText, Plus, Send, Trash2 } from "lucide-react";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { Suspense, useEffect, useRef, useState } from "react";
import ReactMarkdown from "react-markdown";
import { SourceLabel } from "@/components/shared/badges";
import { PageHeader } from "@/components/shared/page";
import { EmptyState, ErrorState, InlineError } from "@/components/shared/states";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { Select, Skeleton, Textarea } from "@/components/ui/form";
import { coachKeyName, cn, formatRelative } from "@/lib/format";
import {
  useCoachStatus, useConversation, useConversations, useCreateConversation, useDeleteConversation, useGames,
  useSendCoachMessage,
} from "@/lib/queries";

const SUGGESTIONS = [
  "What are my biggest recurring weaknesses, and what should I practise first?",
  "Which phase of the game costs me the most, according to my stats?",
  "Explain the key mistakes in this game in plain English.",
];

function CoachInner() {
  const params = useSearchParams();
  const router = useRouter();
  const status = useCoachStatus();
  const conversations = useConversations();
  const create = useCreateConversation();
  const remove = useDeleteConversation();
  const games = useGames("ANALYZED", "", 0, false);
  const [activeId, setActiveId] = useState<number | null>(null);
  const [newGameId, setNewGameId] = useState<string>("");
  const [draft, setDraft] = useState("");
  const [focusPly, setFocusPly] = useState<number | null>(null);
  const started = useRef(false);

  // Deep link from the analysis board: /coach?gameId=12&ply=24
  useEffect(() => {
    const gameId = params.get("gameId");
    if (!gameId || started.current) return;
    started.current = true;
    const ply = params.get("ply");
    create.mutateAsync({ gameId: Number(gameId) }).then((c) => {
      setActiveId(c.id);
      if (ply && Number(ply) > 0) {
        const n = Math.ceil(Number(ply) / 2);
        setFocusPly(Number(ply));
        setDraft(`Why was move ${n}${Number(ply) % 2 === 1 ? "" : "…"} a problem, and what did I overlook?`);
      }
      router.replace("/coach");
    });
  }, [params, create, router]);

  useEffect(() => {
    if (activeId == null && conversations.data && conversations.data.length > 0 && !params.get("gameId")) {
      setActiveId(conversations.data[0].id);
    }
  }, [conversations.data, activeId, params]);

  async function startNew() {
    const c = await create.mutateAsync({ gameId: newGameId ? Number(newGameId) : null });
    setActiveId(c.id);
    setFocusPly(null);
    setDraft("");
  }

  return (
    <>
      <PageHeader
        title="AI coach"
        description="Ask about your games and habits. Answers are grounded in your Stockfish analysis and detected patterns; engine facts and coaching advice are shown separately."
      />

      {status.data && !status.data.configured && (
        <div className="mb-6 flex items-start gap-3 rounded-[var(--radius-card)] border border-warning/30 bg-warning-soft px-4 py-3 text-sm">
          <KeyRound className="mt-0.5 size-4 shrink-0 text-warning" />
          <div>
            <p className="font-medium">The AI coach is not configured</p>
            <p className="text-muted">Set <span className="font-mono">{coachKeyName(status.data.provider)}</span> in the <span className="font-mono">.env</span> file and restart the backend. Everything else (analysis, insights, training) works without it.</p>
          </div>
        </div>
      )}

      <div className="grid gap-5 lg:grid-cols-[260px_1fr]">
        <aside className="space-y-3">
          <Card className="space-y-2 p-3">
            <Select aria-label="Conversation context" value={newGameId} onChange={(e) => setNewGameId(e.target.value)}>
              <option value="">General (whole profile)</option>
              {games.data?.items.map((g) => (
                <option key={g.id} value={g.id}>{g.white ?? "?"} vs {g.black ?? "?"}</option>
              ))}
            </Select>
            <Button className="w-full" variant="secondary" onClick={startNew} disabled={create.isPending}><Plus /> New conversation</Button>
          </Card>
          <div className="space-y-1">
            {conversations.isLoading && <Skeleton className="h-16 w-full" />}
            {conversations.data?.map((c) => (
              <div key={c.id} className={cn("group flex items-center gap-1 rounded-lg pr-1", activeId === c.id ? "bg-elevated" : "hover:bg-elevated/60")}>
                <button className="min-w-0 flex-1 px-3 py-2 text-left" onClick={() => { setActiveId(c.id); setFocusPly(null); }}>
                  <p className="truncate text-sm">{c.title}</p>
                  <p className="text-[11px] text-subtle">{c.messageCount} messages · {formatRelative(c.updatedAt)}</p>
                </button>
                <button
                  aria-label="Delete conversation"
                  className="rounded p-1.5 text-subtle opacity-0 group-hover:opacity-100 hover:text-error focus:opacity-100"
                  onClick={() => { if (confirm("Delete this conversation?")) { remove.mutate(c.id); if (activeId === c.id) setActiveId(null); } }}
                >
                  <Trash2 className="size-3.5" />
                </button>
              </div>
            ))}
          </div>
        </aside>

        {activeId == null ? (
          <EmptyState
            icon={MessageSquareText}
            title="Start a conversation"
            description="Pick a game for move-by-move questions, or ask about your overall profile."
            action={<Button onClick={startNew} disabled={create.isPending}>Start</Button>}
          />
        ) : (
          <ChatPanel
            id={activeId}
            draft={draft}
            setDraft={setDraft}
            focusPly={focusPly}
            clearFocus={() => setFocusPly(null)}
            configured={status.data?.configured ?? false}
          />
        )}
      </div>
    </>
  );
}

function ChatPanel({
  id, draft, setDraft, focusPly, clearFocus, configured,
}: {
  id: number;
  draft: string;
  setDraft: (v: string) => void;
  focusPly: number | null;
  clearFocus: () => void;
  configured: boolean;
}) {
  const conv = useConversation(id);
  const send = useSendCoachMessage(id);
  const [pending, setPending] = useState<string | null>(null);
  const bottom = useRef<HTMLDivElement>(null);

  useEffect(() => {
    bottom.current?.scrollIntoView({ behavior: "smooth", block: "end" });
  }, [conv.data?.messages.length, pending]);

  async function submit(text?: string) {
    const content = (text ?? draft).trim();
    if (!content || send.isPending) return;
    setPending(content);
    setDraft("");
    try {
      await send.mutateAsync({ content, focusPly });
    } catch {
      setDraft(content); // keep the question so it can be retried
    } finally {
      setPending(null);
    }
  }

  if (conv.isLoading) return <Skeleton className="h-96 w-full rounded-[var(--radius-card)]" />;
  if (conv.error || !conv.data) return <ErrorState error={conv.error} onRetry={() => conv.refetch()} />;

  const c = conv.data;
  return (
    <Card className="flex min-h-[520px] flex-col">
      <div className="flex items-center justify-between border-b border-border px-5 py-3">
        <p className="truncate text-sm font-medium">{c.title}</p>
        {c.gameId && <Link href={`/games/${c.gameId}`} className="shrink-0 text-xs text-accent hover:underline">Open game</Link>}
      </div>
      <div className="flex-1 space-y-4 overflow-y-auto px-5 py-5">
        {c.messages.length === 0 && !pending && (
          <div className="space-y-2">
            <p className="text-sm text-muted">Try asking:</p>
            {SUGGESTIONS.filter((s) => c.gameId || !s.includes("this game")).map((s) => (
              <button key={s} disabled={!configured} onClick={() => submit(s)} className="block w-full rounded-lg border border-border px-3 py-2 text-left text-sm text-muted hover:border-border-strong hover:text-fg disabled:opacity-50">
                {s}
              </button>
            ))}
          </div>
        )}
        {c.messages.map((m) =>
          m.role === "user" ? (
            <div key={m.id} className="ml-auto max-w-[85%] rounded-xl bg-accent-soft px-4 py-2.5 text-sm">
              {m.focusPly != null && <p className="mb-1 font-mono text-[10px] text-accent">About move {Math.ceil(m.focusPly / 2)}</p>}
              {m.content}
            </div>
          ) : (
            <div key={m.id} className="max-w-[92%]">
              <div className="mb-1 flex items-center gap-2"><SourceLabel source="ai" /><span className="text-[10px] text-subtle">{m.model}</span></div>
              <div className="prose-coach text-sm text-fg/90"><ReactMarkdown>{m.content}</ReactMarkdown></div>
            </div>
          ),
        )}
        {pending && (
          <>
            <div className="ml-auto max-w-[85%] rounded-xl bg-accent-soft px-4 py-2.5 text-sm opacity-70">{pending}</div>
            <div className="flex items-center gap-2 text-sm text-muted"><Loader2 className="size-4 animate-spin" /> The coach is reviewing your analysis…</div>
          </>
        )}
        <div ref={bottom} />
      </div>
      <div className="border-t border-border p-4">
        <InlineError error={send.error} />
        {focusPly != null && (
          <p className="mb-2 flex items-center gap-2 text-xs text-accent">
            Focused on move {Math.ceil(focusPly / 2)} <button onClick={clearFocus} className="text-subtle hover:text-fg">clear</button>
          </p>
        )}
        <div className="flex gap-2">
          <Textarea
            aria-label="Message the coach"
            rows={2}
            maxLength={4000}
            value={draft}
            disabled={!configured}
            placeholder={configured ? "Ask about a move, a pattern, or what to practise…" : "The AI coach is not configured yet"}
            onChange={(e) => setDraft(e.target.value)}
            onKeyDown={(e) => { if (e.key === "Enter" && !e.shiftKey) { e.preventDefault(); submit(); } }}
            className="resize-none"
          />
          <Button size="icon" className="h-auto w-11" aria-label="Send" onClick={() => submit()} disabled={!configured || !draft.trim() || send.isPending}>
            <Send />
          </Button>
        </div>
      </div>
    </Card>
  );
}

export default function CoachPage() {
  return (
    <Suspense>
      <CoachInner />
    </Suspense>
  );
}
