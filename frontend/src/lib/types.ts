// Mirrors the backend DTOs (see docs/07_API_Design.md).

export type Color = "WHITE" | "BLACK";
export type Classification = "BEST" | "GOOD" | "INACCURACY" | "MISTAKE" | "BLUNDER";
export type AnalysisStatus = "NONE" | "QUEUED" | "RUNNING" | "DONE" | "FAILED";
export type Confidence = "LOW" | "MEDIUM" | "HIGH";
export type PatternStatus = "ESTABLISHED" | "EMERGING";
export type Trend = "IMPROVING" | "STABLE" | "WORSENING" | "INSUFFICIENT_DATA";

export interface Profile {
  id: number;
  displayName: string;
  rating: number | null;
  ratingType: string | null;
  usernames: string[];
}

export interface Settings {
  explanationLevel: "BEGINNER" | "INTERMEDIATE" | "ADVANCED";
  coachVerbosity: "CONCISE" | "BALANCED" | "DETAILED";
  analysisDepth: number;
  showCoordinates: boolean;
  autoAnalyze: boolean;
}

export interface ImportResult {
  importId: number;
  fileName: string;
  gamesFound: number;
  imported: number;
  duplicates: number;
  failed: number;
  unresolvedSide: number;
  importedGameIds: number[];
  errors: { gameIndex: number; white: string | null; black: string | null; message: string }[];
}

export interface ImportHistoryItem {
  id: number;
  fileName: string;
  gamesFound: number;
  imported: number;
  duplicates: number;
  failed: number;
  createdAt: string;
}

export interface GameSummary {
  id: number;
  white: string | null;
  black: string | null;
  whiteElo: number | null;
  blackElo: number | null;
  playerColor: Color | null;
  result: string;
  outcome: "WIN" | "LOSS" | "DRAW" | "UNKNOWN";
  date: string | null;
  rawDate: string | null;
  eco: string | null;
  opening: string | null;
  timeControl: string | null;
  plyCount: number;
  hasClockData: boolean;
  analysisStatus: AnalysisStatus;
  playerAccuracy: number | null;
  inaccuracies: number | null;
  mistakes: number | null;
  blunders: number | null;
  importedAt: string;
}

export interface GamePage {
  items: GameSummary[];
  page: number;
  size: number;
  total: number;
}

export interface MoveDto {
  ply: number;
  san: string;
  uci: string;
  fenBefore: string;
  fenAfter: string;
  clockMs: number | null;
}

export interface GameDetail {
  summary: GameSummary;
  event: string | null;
  site: string | null;
  termination: string | null;
  openingSource: "PGN" | "INFERRED" | null;
  baseTimeSeconds: number | null;
  incrementSeconds: number | null;
  startFen: string | null;
  moves: MoveDto[];
  pgn: string;
}

export interface MoveAnalysis {
  ply: number;
  color: Color;
  san: string;
  uci: string;
  fenBefore: string;
  fenAfter: string;
  evalBeforeCp: number | null;
  mateBefore: number | null;
  evalAfterCp: number | null;
  mateAfter: number | null;
  bestMoveUci: string | null;
  bestMoveSan: string | null;
  bestLineSan: string[];
  secondMoveSan: string | null;
  winBefore: number;
  winAfter: number;
  winLoss: number;
  accuracy: number;
  classification: Classification;
  critical: boolean;
  /** Stockfish's top candidate lines from the position before the move (up to 3). */
  engineLines: EngineLine[];
  /** The move actually played followed by the opponent's best reply line (rank 0). */
  playedLine: EngineLine | null;
  /** Rule-based plain-English explanation; only for inaccuracies, mistakes and blunders. */
  explanation: MoveExplanation | null;
}

/** A replayable line starting from the position before the move. Scores are White's point of view. */
export interface EngineLine {
  rank: number;
  moveSan: string | null;
  san: string[];
  uci: string[];
  evalCp: number | null;
  mate: number | null;
}

export interface MoveExplanation {
  problem: string;
  better: string | null;
}

export interface SideSummary {
  accuracy: number | null;
  best: number;
  good: number;
  inaccuracies: number;
  mistakes: number;
  blunders: number;
}

export interface Analysis {
  gameId: number;
  engineName: string;
  depth: number;
  playerColor: Color | null;
  white: SideSummary;
  black: SideSummary;
  initialEvalCp: number | null;
  initialMate: number | null;
  moves: MoveAnalysis[];
  thresholds: { inaccuracy: number; mistake: number; blunder: number; criticalGap: number };
  analyzedAt: string;
}

export interface AnalysisJob {
  id: number;
  gameId: number;
  status: AnalysisStatus;
  depth: number;
  progressDone: number;
  progressTotal: number;
  error: string | null;
  createdAt: string;
  finishedAt: string | null;
}

/** The logged-in account (GET /api/auth/me). */
export interface Account {
  email: string;
  displayName: string;
  playerId: number;
}

/** Stockfish evaluation of one position, White's point of view. mate 0 = already checkmate (cp sign = winner). */
export interface PositionEval {
  cp: number | null;
  mate: number | null;
  bestMove: string | null;
  depth: number;
}

export interface EngineStatus {
  available: boolean;
  name: string | null;
  message: string;
}

export interface Pattern {
  id: number;
  code: string;
  category: string;
  title: string;
  description: string;
  phase: string | null;
  piece: string | null;
  occurrences: number;
  distinctGames: number;
  opportunities: number;
  rate: number;
  baselineRate: number | null;
  rateUnit: string;
  confidence: Confidence;
  status: PatternStatus;
  firstSeenGameId: number | null;
  firstSeenDate: string | null;
  lastSeenGameId: number | null;
  lastSeenDate: string | null;
  updatedAt: string;
}

export interface BreakdownRow {
  key: string;
  moves: number;
  inaccuracies: number;
  mistakes: number;
  blunders: number;
  errorRate: number;
  avgAccuracy: number | null;
}

export interface IntelligenceProfile {
  gamesImported: number;
  gamesAnalyzed: number;
  gamesNeedingSide: number;
  movesAnalyzed: number;
  avgAccuracy: number | null;
  errorsPer100: number;
  blundersPer100: number;
  established: Pattern[];
  emerging: Pattern[];
  phases: BreakdownRow[];
  pieces: BreakdownRow[];
  timePressure: {
    gamesWithClock: number;
    pressureMoves: number;
    pressureErrors: number;
    pressureErrorRate: number | null;
    normalMoves: number;
    normalErrors: number;
    normalErrorRate: number | null;
  } | null;
  lastUpdated: string | null;
}

export interface Evidence {
  gameId: number;
  ply: number;
  moveNumber: number;
  color: Color;
  san: string;
  fenBefore: string;
  bestMoveSan: string | null;
  classification: Classification;
  winLoss: number;
  phase: string;
  piece: string;
  opponent: string | null;
  date: string | null;
  tags: string;
}

export interface PatternDetail {
  pattern: Pattern;
  evidence: Evidence[];
  history: { computedAt: string; gamesAnalyzed: number; occurrences: number; opportunities: number; rate: number; confidence: Confidence; status: PatternStatus }[];
}

export interface CoachStatus {
  configured: boolean;
  model: string | null;
  provider: string;
}

export interface CoachMessage {
  id: number;
  role: "user" | "assistant";
  content: string;
  focusPly: number | null;
  model: string | null;
  createdAt: string;
}

export interface Conversation {
  id: number;
  title: string;
  gameId: number | null;
  createdAt: string;
  messages: CoachMessage[];
}

export interface ConversationSummary {
  id: number;
  title: string;
  gameId: number | null;
  updatedAt: string;
  messageCount: number;
}

export interface PatternRef {
  id: number;
  code: string;
  title: string;
}

export interface Recommendation {
  patternId: number;
  code: string;
  title: string;
  category: string;
  confidence: Confidence;
  status: PatternStatus;
  advice: string;
  puzzleCount: number;
  puzzlesAttempted: number;
  puzzlesSolved: number;
  solveRate: number | null;
  nextPuzzleId: number | null;
}

export interface TrainingOverview {
  totalPuzzles: number;
  tacticalPuzzles: number;
  positionalPuzzles: number;
  attemptedPuzzles: number;
  totalAttempts: number;
  solvedAttempts: number;
  solveRate: number | null;
  dueCount: number;
  nextPuzzleId: number | null;
  recommendations: Recommendation[];
}

export interface PuzzleSummary {
  id: number;
  theme: "TACTICAL" | "POSITIONAL";
  phase: string;
  piece: string;
  tags: string[];
  playerMoves: number;
  sourceClassification: Classification;
  gameId: number;
  moveNumber: number;
  opponent: string | null;
  gameDate: string | null;
  attempts: number;
  solved: number;
  lastResult: "SOLVED" | "FAILED" | null;
  lastAttemptAt: string | null;
  due: boolean;
  patterns: PatternRef[];
}

export interface Puzzle {
  id: number;
  fen: string;
  sideToMove: Color;
  playerMoves: number;
  theme: "TACTICAL" | "POSITIONAL";
  phase: string;
  tags: string[];
  sourceClassification: Classification;
  gameId: number;
  moveNumber: number;
  opponent: string | null;
  gameDate: string | null;
  playedMoveSan: string;
  validatedDepth: number;
  attempts: number;
  solved: number;
  patterns: PatternRef[];
}

export interface CheckResult {
  status: "CONTINUE" | "SOLVED" | "INCORRECT";
  opponentReplyUci: string | null;
  opponentReplySan: string | null;
  solutionUci: string[] | null;
  solutionSan: string[] | null;
  /** Solution followed by Stockfish's best continuation. */
  lineUci: string[] | null;
  lineSan: string[] | null;
}

export interface GameBucket {
  index: number;
  from: string;
  to: string;
  games: number;
  moves: number;
  accuracy: number | null;
  errorsPer100: number;
  blundersPer100: number;
}

export interface WeaknessTrend {
  patternId: number;
  code: string;
  title: string;
  status: PatternStatus;
  confidence: Confidence;
  rateUnit: string;
  earlier: { games: number; occurrences: number; opportunities: number; rate: number | null; from: string | null; to: string | null };
  recent: { games: number; occurrences: number; opportunities: number; rate: number | null; from: string | null; to: string | null };
  trend: Trend;
  explanation: string;
}

export interface Progress {
  gamesAnalyzed: number;
  gameTrend: GameBucket[];
  weaknesses: WeaknessTrend[];
  puzzles: {
    totalAttempts: number;
    solved: number;
    solveRate: number | null;
    earlierSolveRate: number | null;
    recentSolveRate: number | null;
    trend: Trend;
    weeks: { weekStart: string; attempts: number; solved: number; solveRate: number }[];
  };
  profileHistory: { computedAt: string; gamesAnalyzed: number; established: number; emerging: number }[];
  method: string;
}

export interface Dashboard {
  profile: Profile;
  counts: { gamesImported: number; gamesAnalyzed: number; gamesPendingAnalysis: number; gamesNeedingSide: number; activeJobs: number };
  recentGames: GameSummary[];
  topWeaknesses: Pattern[];
  establishedWeaknesses: number;
  emergingSignals: number;
  avgAccuracy: number | null;
  training: {
    totalPuzzles: number;
    dueCount: number;
    solveRate: number | null;
    totalAttempts: number;
    nextPuzzleId: number | null;
    recommendations: Recommendation[];
  };
  trend: GameBucket[];
  engine: EngineStatus;
  coach: CoachStatus;
}

// ---------------------------------------------------------------- scoresheet scanning
export type ScanMoveStatus = "OK" | "CORRECTED" | "UNCLEAR" | "UNCHECKED";

export interface ScanStatus {
  configured: boolean;
  provider: string;
  model: string;
  maxImageMb: number;
}

export interface ScanHeaders {
  white: string;
  black: string;
  event: string;
  date: string;
  result: string;
}

export interface ScanMove {
  ply: number;
  moveNumber: number;
  side: "white" | "black";
  /** What was written on the sheet. */
  read: string;
  /** The legal move used (null when nothing legal fits, or not checked yet). */
  san: string | null;
  uci: string | null;
  fenBefore: string | null;
  status: ScanMoveStatus;
  candidates: string[];
  note: string | null;
}

export interface ScanDraft {
  headers: ScanHeaders;
  moves: ScanMove[];
  counts: { ok: number; corrected: number; unclear: number; unchecked: number };
  complete: boolean;
  pgn: string;
  provider: string;
  model: string;
}

/** A half-move as sent back for re-checking; unclear keeps an unconfirmed move flagged. */
export interface ScanMoveInput {
  text: string;
  unclear: boolean;
}

// ---------------------------------------------------------------- printable scoresheet templates
export type TemplateField =
  | "EVENT" | "ROUND" | "BOARD" | "DATE" | "WHITE" | "BLACK" | "WHITE_RATING" | "BLACK_RATING" | "TIME_CONTROL" | "RESULT";

export interface TemplateConfig {
  title: string;
  moves: 40 | 60 | 80 | 100;
  columns: 1 | 2 | 3;
  fields: TemplateField[];
  notes: boolean;
  signatures: boolean;
  /** Logo box at the top left; shows the Checkmate AI crown as a placeholder. */
  logo: boolean;
}

export interface ScoresheetTemplate {
  id: number;
  name: string;
  config: TemplateConfig;
  createdAt: string;
  updatedAt: string;
}
