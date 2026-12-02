export type AnkiCardState = 'NEW' | 'LEARNING' | 'REVIEW' | 'RELEARNING';

export type AnkiStudyMode = 'SRS' | 'CRAM' | 'FLAGGED' | 'QUIZ';

export type AnkiRating = 1 | 2 | 3 | 4;

export type AnkiStudyTheme = 'DARK' | 'LIGHT' | 'SEPIA' | 'OLED';

export interface AnkiDeckSummary {
  id: string;
  importId: string;
  name: string;
  shortName: string;
  parentName: string | null;
  description: string;
  totalCards: number;
  newCount: number;
  learningCount: number;
  reviewDueCount: number;
  matureCount: number;
  flaggedCount: number;
  suspendedCount: number;
  masteryPercent: number;
  importedAt: number;
  lastStudiedAt: number;
  sourceFileName: string;
  mediaCount: number;
}

export interface AnkiCardView {
  id: string;
  deckId: string;
  importId: string;
  noteId: string;
  ord: number;
  deckName: string;
  modelName: string;
  templateName: string;
  isCloze: boolean;
  css: string;
  qfmt: string;
  afmt: string;
  fields: Record<string, string>;
  fieldOrder: string[];
  tags: string[];
  state: AnkiCardState;
  dueAt: number;
  intervalDays: number;
  easeFactor: number;
  reps: number;
  lapses: number;
  flagged: boolean;
  suspended: boolean;
}

export interface AnkiIntervalPreview {
  again: string;
  hard: string;
  good: string;
  easy: string;
}

export interface AnkiQuizChoice {
  cardId: string;
  label: string;
  isCorrect: boolean;
}

export interface AnkiStudyQueueResult {
  deck: AnkiDeckSummary;
  mode: AnkiStudyMode;
  cards: AnkiCardView[];
  totalInMode: number;
}

export interface AnkiAnswerResult {
  card: AnkiCardView;
  reviewId: number;
  previousSnapshot: {
    state: AnkiCardState;
    dueAt: number;
    intervalDays: number;
    easeFactor: number;
    reps: number;
    lapses: number;
  };
}

export interface AnkiHeatmapDay {
  dayKey: string;
  count: number;
  correct: number;
}

export interface AnkiStudyStats {
  totalDecks: number;
  totalCards: number;
  dueToday: number;
  studiedToday: number;
  correctToday: number;
  accuracyPercent: number;
  streakDays: number;
  matureCards: number;
  learningCards: number;
  newCards: number;
  heatmap: AnkiHeatmapDay[];
}

export interface AnkiImportProgress {
  stage: 'SCANNING' | 'EXTRACTING' | 'PARSING' | 'INDEXING' | 'DONE' | 'ERROR';
  fileName: string;
  percent: number;
  message: string;
  processedEntries?: number;
  totalEntries?: number;
  importedCards?: number;
  importedMedia?: number;
  deckCount?: number;
}

export interface AnkiImportResult {
  importId: string;
  sourceFileName: string;
  deckCount: number;
  importedCards: number;
  importedMedia: number;
  formatVersion: 'LEGACY_V11' | 'MODERN_V18_ZSTD';
  decks: AnkiDeckSummary[];
}

export interface AnkiBrowseFilter {
  deckId?: string | null;
  query?: string;
  status?: 'ALL' | 'NEW' | 'DUE' | 'MATURE' | 'FLAGGED' | 'SUSPENDED';
  offset?: number;
  limit?: number;
}

export interface AnkiBrowseResult {
  total: number;
  offset: number;
  limit: number;
  cards: AnkiCardView[];
}
