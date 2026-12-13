export type ReadingTheme = 'NORMAL' | 'SEPIA' | 'NIGHT' | 'LOW_CONTRAST';
export type ReadingMode = 'VERTICAL_SCROLL' | 'SINGLE_PAGE' | 'DOUBLE_PAGE';
export type ComfortProfile = 'DAY' | 'WARM' | 'NIGHT' | 'STUDY';
export type LibrarySort = 'RECENT' | 'TITLE' | 'ADDED' | 'PROGRESS';
export type LibrarySection = 'ALL' | 'RECENT' | 'FAVORITES' | 'ANNOTATED';

export type AnnotationTool =
  | 'TEXT_SELECT'
  | 'HIGHLIGHTER_FREE'
  | 'HIGHLIGHTER_STRAIGHT'
  | 'UNDERLINE_STRAIGHT'
  | 'RECTANGLE_BOX'
  | 'PEN'
  | 'ERASER'
  | 'STICKY_NOTE'
  | 'TEXT_BOX'
  | 'SIGNATURE';

export interface NormalizedPoint {
  x: number;
  y: number;
}

export interface SavedSignature {
  strokes: NormalizedPoint[][];
  updatedAt: number;
}

export interface AnnotationStroke {
  id: string;
  documentId: string;
  pageIndex: number;
  tool: Exclude<AnnotationTool, 'TEXT_SELECT' | 'ERASER' | 'STICKY_NOTE' | 'TEXT_BOX' | 'SIGNATURE'>;
  colorArgb: number; // Signed 32-bit ARGB matching Android LumenPDF
  widthNormalized: number;
  alpha: number;
  points: NormalizedPoint[];
  createdAt: number;
}

export type NoteDisplayKind = 'PIN' | 'TEXT';

export interface StickyNote {
  id: string;
  documentId: string;
  pageIndex: number;
  normX: number;
  normY: number;
  colorArgb: number;
  content: string;
  kind?: NoteDisplayKind;
  createdAt: number;
  updatedAt: number;
}

export interface PdfBookmark {
  id: string;
  documentId: string;
  pageIndex: number;
  label: string;
  createdAt: number;
}

export interface PdfCollection {
  id: string;
  name: string;
  colorArgb: number;
  createdAt: number;
}

export type DocumentFormat = 'PDF' | 'MARKDOWN';

export interface PdfDocumentRecord {
  id: string;
  title: string;
  filePath: string;
  sourceUri: string; // Kept for 100% Redmi Pad backup compatibility
  format?: DocumentFormat;
  collectionId: string | null;
  pageCount: number;
  currentPage: number;
  fileSizeBytes: number;
  isFavorite: boolean;
  addedAt: number;
  lastOpenedAt: number;
  totalReadSeconds: number;
}

export function isMarkdownPath(p: string | null | undefined): boolean {
  if (!p) return false;
  const clean = p.split('?')[0].split('#')[0].trim().toLowerCase();
  return clean.endsWith('.md') || clean.endsWith('.markdown') || clean.endsWith('.mdown');
}

export function isMarkdownDocument(
  doc: Pick<PdfDocumentRecord, 'format' | 'filePath' | 'sourceUri'> | null | undefined,
): boolean {
  if (!doc) return false;
  if (doc.format === 'MARKDOWN') return true;
  if (doc.format === 'PDF') return false;
  return isMarkdownPath(doc.filePath) || isMarkdownPath(doc.sourceUri);
}

export interface TocItem {
  title: string;
  pageIndex: number;
  depth: number;
}

export interface SearchResultItem {
  pageIndex: number;
  snippet: string;
  matchCount: number;
}

export interface ReadingStatsSummary {
  todaySeconds: number;
  totalSeconds: number;
  streakDays: number;
  totalDocuments: number;
  totalAnnotations: number;
}

export interface ReaderPreferences {
  brightness: number; // 0.15..1.0 (software dimmer + optional WMI laptop sync)
  syncHardwareBrightness: boolean;
  extraDimAlpha: number; // 0..0.72
  warmFilterAlpha: number; // 0..0.42
  readingTheme: ReadingTheme;
  readingMode: ReadingMode;
  cropMarginsEnabled: boolean;
  autoScrollSpeedPxPerSec: number; // 25..260
  ttsSpeechRate: number; // 0.75..1.75
  activeTool: AnnotationTool;
  activeColorArgb: number;
  highlighterWidthNorm: number; // 0.014..0.065
  highlighterAlpha: number; // 0.22..0.68
  penWidthNorm: number; // 0.002..0.015
  appDarkMode: boolean;
}

export type SyncMode = 'NONE' | 'FOLDER' | 'GOOGLE_DRIVE_API';

export interface SyncConfig {
  mode: SyncMode;
  folderPath: string | null;
  syncPdfsInFolder: boolean;
  autoSyncEnabled: boolean;
  googleDriveFolderName: string;
  googleConnectedEmail: string | null;
  lastSyncedAt: number | null;
  lastSyncSummary: string | null;
}

export interface LumenDatabaseState {
  version: number;
  collections: PdfCollection[];
  documents: PdfDocumentRecord[];
  strokes: AnnotationStroke[];
  notes: StickyNote[];
  bookmarks: PdfBookmark[];
  readingDays: Record<string, number>;
  preferences: ReaderPreferences;
  syncConfig?: SyncConfig;
  watchedFolders?: string[];
  wifiSyncEnabled?: boolean;
  savedSignature?: SavedSignature | null;
  deletedIds?: Record<string, number>;
}

// 100% schema-compatible with Android LumenPDF 2.0 BackupManager.kt
export interface LumenBackupPayload {
  version: number;
  exportedAt: number;
  collections: Array<{
    id: string;
    name: string;
    colorArgb: number;
    createdAt: number;
  }>;
  documents: Array<{
    id: string;
    title: string;
    sourceUri: string;
    format?: DocumentFormat;
    collectionId?: string | null;
    currentPage?: number;
    isFavorite?: boolean;
    totalReadSeconds?: number;
  }>;
  strokes: Array<{
    id: string;
    documentId: string;
    pageIndex: number;
    tool: string;
    colorArgb: number;
    widthNormalized: number;
    alpha: number;
    pointsXY: number[];
    createdAt: number;
  }>;
  notes: Array<{
    id: string;
    documentId: string;
    pageIndex: number;
    normX: number;
    normY: number;
    colorArgb: number;
    content: string;
    kind?: NoteDisplayKind;
    createdAt: number;
    updatedAt: number;
  }>;
  bookmarks: Array<{
    id: string;
    documentId: string;
    pageIndex: number;
    label: string;
    createdAt: number;
  }>;
  readingDays: Record<string, number>;
  deletedIds?: Record<string, number>;
}

export interface MarkerColorOption {
  name: string;
  hex: string;
  argb: number;
  shortcut: string;
}

export const LUMEN_MARKER_COLORS: MarkerColorOption[] = [
  { name: 'Amarillo', hex: '#FFEB3B', argb: -5317, shortcut: '1' },
  { name: 'Verde', hex: '#69F0AE', argb: -9834322, shortcut: '2' },
  { name: 'Celeste', hex: '#40C4FF', argb: -12532481, shortcut: '3' },
  { name: 'Rosa', hex: '#FF80AB', argb: -32597, shortcut: '4' },
  { name: 'Naranja', hex: '#FFAB40', argb: -21696, shortcut: '5' },
  { name: 'Violeta', hex: '#CE93D8', argb: -3238952, shortcut: '6' },
  { name: 'Rojo', hex: '#FF5252', argb: -44462, shortcut: '7' },
];

export const LUMEN_COLLECTION_COLORS: number[] = [
  0xFF4F7DF3 | 0,
  0xFFF5A623 | 0,
  0xFF2BB673 | 0,
  0xFFE85D75 | 0,
  0xFF9B6BFF | 0,
  0xFF26B6C6 | 0,
];

export const DEFAULT_PREFERENCES: ReaderPreferences = {
  brightness: 0.9,
  syncHardwareBrightness: false,
  extraDimAlpha: 0,
  warmFilterAlpha: 0,
  readingTheme: 'NORMAL',
  readingMode: 'VERTICAL_SCROLL',
  cropMarginsEnabled: false,
  autoScrollSpeedPxPerSec: 75,
  ttsSpeechRate: 1.0,
  activeTool: 'TEXT_SELECT',
  activeColorArgb: LUMEN_MARKER_COLORS[0].argb,
  highlighterWidthNorm: 0.028,
  highlighterAlpha: 0.44,
  penWidthNorm: 0.0042,
  appDarkMode: true,
};

export const DEFAULT_SYNC_CONFIG: SyncConfig = {
  mode: 'NONE',
  folderPath: null,
  syncPdfsInFolder: true,
  autoSyncEnabled: true,
  googleDriveFolderName: 'LumenPDF Sync',
  googleConnectedEmail: null,
  lastSyncedAt: null,
  lastSyncSummary: null,
};

export const EMPTY_DB_STATE: LumenDatabaseState = {
  version: 2,
  collections: [],
  documents: [],
  strokes: [],
  notes: [],
  bookmarks: [],
  readingDays: {},
  preferences: DEFAULT_PREFERENCES,
  syncConfig: DEFAULT_SYNC_CONFIG,
  watchedFolders: [],
  wifiSyncEnabled: true,
  savedSignature: null,
  deletedIds: {},
};
