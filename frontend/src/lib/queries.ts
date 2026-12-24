"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { api } from "./api";
import type {
  Account, Analysis, AnalysisJob, CheckResult, CoachStatus, Conversation, ConversationSummary, Dashboard, EngineStatus,
  GameDetail, GamePage, GameSummary, ImportHistoryItem, ImportResult, IntelligenceProfile, PatternDetail, PositionEval,
  Profile, Progress, Puzzle, PuzzleSummary, ScanDraft, ScanHeaders, ScanMoveInput, ScanStatus, ScoresheetTemplate,
  Settings, TemplateConfig, TrainingOverview,
} from "./types";

export const keys = {
  dashboard: ["dashboard"] as const,
  profile: ["profile"] as const,
  settings: ["settings"] as const,
  games: (filter: string, q: string, page: number) => ["games", filter, q, page] as const,
  game: (id: number) => ["game", id] as const,
  analysis: (id: number) => ["analysis", id] as const,
  jobs: ["jobs"] as const,
  imports: ["imports"] as const,
  intelligence: ["intelligence"] as const,
  pattern: (id: number) => ["pattern", id] as const,
  training: ["training"] as const,
  deck: (pattern?: string, theme?: string) => ["deck", pattern ?? "", theme ?? ""] as const,
  puzzle: (id: number) => ["puzzle", id] as const,
  progress: ["progress"] as const,
  coachStatus: ["coachStatus"] as const,
  conversations: ["conversations"] as const,
  conversation: (id: number) => ["conversation", id] as const,
  engine: ["engine"] as const,
  evaluation: (fen: string) => ["evaluation", fen] as const,
  me: ["me"] as const,
};

/** Everything derived from analysis; invalidated whenever games or analyses change. */
const derivedKeys = [["dashboard"], ["games"], ["game"], ["analysis"], ["intelligence"], ["training"], ["deck"], ["puzzle"], ["progress"], ["pattern"]];

export function useInvalidateDerived() {
  const qc = useQueryClient();
  return () => derivedKeys.forEach((k) => qc.invalidateQueries({ queryKey: k }));
}

export const useDashboard = () => useQuery({ queryKey: keys.dashboard, queryFn: () => api.get<Dashboard>("/dashboard") });
export const useProfile = () => useQuery({ queryKey: keys.profile, queryFn: () => api.get<Profile>("/profile") });
export const useSettings = () => useQuery({ queryKey: keys.settings, queryFn: () => api.get<Settings>("/settings") });
/** Stockfish evaluation of any position; a position's score never changes, so results are cached for good. */
export const useEvaluation = (fen: string | null) =>
  useQuery({
    queryKey: keys.evaluation(fen ?? ""),
    queryFn: () => api.post<PositionEval>("/engine/evaluate", { fen }),
    enabled: fen != null,
    staleTime: Infinity,
    gcTime: 30 * 60_000,
    placeholderData: (previous) => previous, // keep the bar steady while the next position is evaluated
    retry: 1,
  });

export const useEngineStatus = () =>
  useQuery({ queryKey: keys.engine, queryFn: () => api.get<EngineStatus>("/engine/status"), staleTime: 60_000 });

export function useGames(filter: string, q: string, page: number, poll: boolean) {
  const params = new URLSearchParams({ filter, page: String(page), size: "20" });
  if (q) params.set("q", q);
  return useQuery({
    queryKey: keys.games(filter, q, page),
    queryFn: () => api.get<GamePage>(`/games?${params}`),
    refetchInterval: poll ? 3000 : false,
  });
}

export const useGame = (id: number) =>
  useQuery({ queryKey: keys.game(id), queryFn: () => api.get<GameDetail>(`/games/${id}`) });

export const useAnalysis = (id: number, enabled: boolean) =>
  useQuery({ queryKey: keys.analysis(id), queryFn: () => api.get<Analysis>(`/games/${id}/analysis`), enabled, retry: false });

/** Active analysis jobs; polls while any are running. */
export function useActiveJobs() {
  return useQuery({
    queryKey: keys.jobs,
    queryFn: () => api.get<AnalysisJob[]>("/analysis/jobs?active=true"),
    refetchInterval: (q) => ((q.state.data?.length ?? 0) > 0 ? 2000 : 10_000),
  });
}

export const useImportHistory = () =>
  useQuery({ queryKey: keys.imports, queryFn: () => api.get<ImportHistoryItem[]>("/imports") });

export const useIntelligence = () =>
  useQuery({ queryKey: keys.intelligence, queryFn: () => api.get<IntelligenceProfile>("/intelligence") });

export const usePatternDetail = (id: number | null) =>
  useQuery({ queryKey: keys.pattern(id ?? 0), queryFn: () => api.get<PatternDetail>(`/intelligence/patterns/${id}`), enabled: id != null });

export const useTrainingOverview = () =>
  useQuery({ queryKey: keys.training, queryFn: () => api.get<TrainingOverview>("/training/overview") });

export function useDeck(pattern?: string, theme?: string) {
  const params = new URLSearchParams();
  if (pattern) params.set("pattern", pattern);
  if (theme) params.set("theme", theme);
  return useQuery({ queryKey: keys.deck(pattern, theme), queryFn: () => api.get<PuzzleSummary[]>(`/training/puzzles?${params}`) });
}

export const usePuzzle = (id: number | null) =>
  useQuery({ queryKey: keys.puzzle(id ?? 0), queryFn: () => api.get<Puzzle>(`/training/puzzles/${id}`), enabled: id != null });

export const useProgress = () => useQuery({ queryKey: keys.progress, queryFn: () => api.get<Progress>("/progress") });

export const useCoachStatus = () =>
  useQuery({ queryKey: keys.coachStatus, queryFn: () => api.get<CoachStatus>("/coach/status"), staleTime: 60_000 });
export const useConversations = () =>
  useQuery({ queryKey: keys.conversations, queryFn: () => api.get<ConversationSummary[]>("/coach/conversations") });
export const useConversation = (id: number | null) =>
  useQuery({ queryKey: keys.conversation(id ?? 0), queryFn: () => api.get<Conversation>(`/coach/conversations/${id}`), enabled: id != null });

// ---------------------------------------------------------------- mutations

export function useImportPgn() {
  const invalidate = useInvalidateDerived();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ file, username }: { file: File; username?: string }) => {
      const form = new FormData();
      form.append("file", file);
      if (username) form.append("username", username);
      return api.upload<ImportResult>("/imports", form);
    },
    onSuccess: () => {
      invalidate();
      qc.invalidateQueries({ queryKey: keys.imports });
      qc.invalidateQueries({ queryKey: keys.jobs });
      qc.invalidateQueries({ queryKey: keys.profile });
    },
  });
}

export function useEnqueueAnalysis() {
  const qc = useQueryClient();
  const invalidate = useInvalidateDerived();
  return useMutation({
    mutationFn: (args: { gameIds?: number[]; force?: boolean; pending?: boolean }) =>
      args.pending
        ? api.post<{ queued: number; skipped: number }>("/analysis/jobs/pending")
        : api.post<{ queued: number; skipped: number }>("/analysis/jobs", { gameIds: args.gameIds, force: !!args.force }),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: keys.jobs });
      invalidate();
    },
  });
}

// ---------------------------------------------------------------- scoresheet scanning
export const useScanStatus = () =>
  useQuery({ queryKey: ["scan-status"], queryFn: () => api.get<ScanStatus>("/scoresheets/status"), staleTime: 60_000 });

/** Sends a scoresheet photo to be read. Nothing is saved until the confirmed PGN is imported. */
export function useScanScoresheet() {
  return useMutation({
    mutationFn: (file: File) => {
      const form = new FormData();
      form.append("file", file);
      return api.upload<ScanDraft>("/scoresheets/read", form);
    },
  });
}

/** Re-checks the player's edited move list against the rules of chess. */
export function useValidateScoresheet() {
  return useMutation({
    mutationFn: (body: { headers: ScanHeaders; moves: ScanMoveInput[] }) =>
      api.post<ScanDraft>("/scoresheets/validate", body),
  });
}

export function useSetPlayerColor() {
  const invalidate = useInvalidateDerived();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ id, color }: { id: number; color: "WHITE" | "BLACK" }) =>
      api.patch<GameSummary>(`/games/${id}`, { playerColor: color }),
    onSuccess: (_d, v) => {
      invalidate();
      qc.invalidateQueries({ queryKey: keys.game(v.id) });
      qc.invalidateQueries({ queryKey: keys.analysis(v.id) });
      // the profile rebuild runs in the background on the server; refresh again shortly
      setTimeout(invalidate, 4000);
    },
  });
}

export function useDeleteGame() {
  const invalidate = useInvalidateDerived();
  return useMutation({
    mutationFn: (id: number) => api.delete<void>(`/games/${id}`),
    onSuccess: () => {
      invalidate();
      setTimeout(invalidate, 3000);
    },
  });
}

export function useUpdateProfile() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (p: Omit<Profile, "id">) => api.put<Profile>("/profile", p),
    onSuccess: (data) => {
      qc.setQueryData(keys.profile, data);
      qc.invalidateQueries({ queryKey: keys.dashboard });
    },
  });
}

export function useUpdateSettings() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (s: Settings) => api.put<Settings>("/settings", s),
    onSuccess: (data) => qc.setQueryData(keys.settings, data),
  });
}

export function useCheckPuzzle() {
  return useMutation({
    mutationFn: ({ id, moves, timeMs }: { id: number; moves: string[]; timeMs: number }) =>
      api.post<CheckResult>(`/training/puzzles/${id}/check`, { moves, timeMs }),
  });
}

export function useRevealPuzzle() {
  return useMutation({
    mutationFn: ({ id, timeMs }: { id: number; timeMs: number }) =>
      api.post<CheckResult>(`/training/puzzles/${id}/reveal`, { timeMs }),
  });
}

export function useCreateConversation() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (body: { gameId?: number | null; title?: string }) => api.post<Conversation>("/coach/conversations", body),
    onSuccess: () => qc.invalidateQueries({ queryKey: keys.conversations }),
  });
}

export function useDeleteConversation() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (id: number) => api.delete<void>(`/coach/conversations/${id}`),
    onSuccess: () => qc.invalidateQueries({ queryKey: keys.conversations }),
  });
}

export function useSendCoachMessage(conversationId: number | null) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (body: { content: string; focusPly?: number | null }) =>
      api.post<{ userMessage: Conversation["messages"][number]; reply: Conversation["messages"][number] }>(
        `/coach/conversations/${conversationId}/messages`,
        body,
      ),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: keys.conversation(conversationId ?? 0) });
      qc.invalidateQueries({ queryKey: keys.conversations });
    },
  });
}

// ---------------------------------------------------------------- accounts

/**
 * The logged-in account. Errors with 401 when nobody is logged in, and with 404 when the backend
 * runs without accounts (AUTH_ENABLED=false, single local player).
 */
export const useMe = () =>
  useQuery({ queryKey: keys.me, queryFn: () => api.get<Account>("/auth/me"), retry: false, staleTime: Infinity });

/** After login, register or logout every cached answer belonged to someone else: drop them all. */
function useStartFresh() {
  const qc = useQueryClient();
  return (account: Account | null) => {
    qc.clear();
    if (account) qc.setQueryData(keys.me, account);
  };
}

export function useLogin() {
  const startFresh = useStartFresh();
  return useMutation({
    mutationFn: (body: { email: string; password: string }) => api.post<Account>("/auth/login", body),
    onSuccess: (account) => startFresh(account),
  });
}

export function useRegister() {
  const startFresh = useStartFresh();
  return useMutation({
    mutationFn: (body: { email: string; password: string; displayName: string }) => api.post<Account>("/auth/register", body),
    onSuccess: (account) => startFresh(account),
  });
}

export function useLogout() {
  const startFresh = useStartFresh();
  return useMutation({
    mutationFn: () => api.post<void>("/auth/logout"),
    onSettled: () => startFresh(null),
  });
}

// ---------------------------------------------------------------- printable scoresheet templates
export const useTemplates = () =>
  useQuery({ queryKey: ["templates"], queryFn: () => api.get<ScoresheetTemplate[]>("/scoresheet-templates") });

export const useTemplateDefaults = () =>
  useQuery({ queryKey: ["template-defaults"], queryFn: () => api.get<TemplateConfig>("/scoresheet-templates/defaults"), staleTime: Infinity });

/** Creates a template, or updates it when an id is given. */
export function useSaveTemplate() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ id, name, config }: { id?: number; name: string; config: TemplateConfig }) =>
      id == null
        ? api.post<ScoresheetTemplate>("/scoresheet-templates", { name, config })
        : api.put<ScoresheetTemplate>(`/scoresheet-templates/${id}`, { name, config }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ["templates"] }),
  });
}

export function useDeleteTemplate() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (id: number) => api.delete<void>(`/scoresheet-templates/${id}`),
    onSuccess: () => qc.invalidateQueries({ queryKey: ["templates"] }),
  });
}
