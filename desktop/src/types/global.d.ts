import type { LumenDatabaseState } from './lumen';
import type {
  AnkiAnswerResult,
  AnkiBrowseFilter,
  AnkiBrowseResult,
  AnkiCardView,
  AnkiDeckSummary,
  AnkiImportProgress,
  AnkiImportResult,
  AnkiQuizChoice,
  AnkiRating,
  AnkiStudyMode,
  AnkiStudyQueueResult,
  AnkiStudyStats,
} from './anki';

export interface PickedPdfInfo {
  filePath: string;
  title: string;
  fileSizeBytes: number;
}

export interface PickedImageInfo {
  filePath: string;
  name: string;
  bytes: Uint8Array;
}

export interface DetectedCloudFolder {
  provider: 'Google Drive' | 'OneDrive';
  label: string;
  folderPath: string;
}

export interface GoogleDriveAuthStatus {
  connected: boolean;
  email: string | null;
  displayName: string | null;
  hasSavedClientId: boolean;
  savedClientId: string;
}

export interface WifiServerStatus {
  running: boolean;
  ip: string;
  allIps: string[];
  port: number;
  pin: string;
  deviceName: string;
  activeDocTitle: string | null;
  activeDocPage: number;
  connectedClientsCount: number;
  lastPeerEvent: string | null;
  error: string | null;
}

export interface UpdateCheckResult {
  ok: boolean;
  hasUpdate: boolean;
  currentVersion: string;
  latestVersion: string;
  releaseUrl: string;
  downloadUrl: string | null;
  error: string | null;
}

export interface LumenDesktopBridge {
  loadState: () => Promise<LumenDatabaseState | null>;
  saveState: (state: LumenDatabaseState) => Promise<boolean>;
  pickPdfs: () => Promise<PickedPdfInfo[]>;
  pickFolder: () => Promise<PickedPdfInfo[]>;
  pickImages: () => Promise<PickedImageInfo[]>;
  inspectFiles: (filePaths: string[]) => Promise<PickedPdfInfo[]>;
  getPathForDroppedFile: (file: File) => string;
  readPdfBytes: (filePath: string) => Promise<Uint8Array>;
  readTextFile: (filePath: string) => Promise<string>;
  saveManagedPdf: (docId: string, bytes: Uint8Array) => Promise<{ filePath: string; fileSizeBytes: number }>;
  deleteManagedAssets: (docId: string, filePath?: string) => Promise<boolean>;
  saveThumbnail: (docId: string, dataUrl: string) => Promise<boolean>;
  readThumbnail: (docId: string) => Promise<string | null>;
  savePdfDialog: (defaultName: string, bytes: Uint8Array) => Promise<string | null>;
  saveTextDialog: (defaultName: string, content: string, ext: 'json' | 'md' | 'csv') => Promise<string | null>;
  openJsonBackup: () => Promise<string | null>;
  openPdfBytesForPrint: (suggestedName: string, bytes: Uint8Array) => Promise<boolean>;
  getAppVersion: () => Promise<string>;
  revealFile: (filePath: string) => Promise<boolean>;
  toggleFullscreen: () => Promise<boolean>;
  getPendingLaunchFiles: () => Promise<PickedPdfInfo[]>;
  setHardwareBrightness: (percent: number) => Promise<boolean>;
  onExternalPdfs: (callback: (files: PickedPdfInfo[]) => void) => () => void;

  detectCloudFolders: () => Promise<DetectedCloudFolder[]>;
  pickSyncFolder: () => Promise<string | null>;
  watchSyncFolder: (folderPath: string | null) => Promise<boolean>;
  readSyncFolder: (folderPath: string) => Promise<{ remoteJson: string | null; discoveredPdfs: PickedPdfInfo[] }>;
  writeSyncFolder: (
    folderPath: string,
    mergedJson: string,
    pdfPathsToMirror: Array<string | { filePath: string; title?: string }>,
  ) => Promise<{ mirroredCount: number }>;
  googleDriveStatus: () => Promise<GoogleDriveAuthStatus>;
  googleDriveConnect: (clientId: string, clientSecret: string) => Promise<GoogleDriveAuthStatus>;
  googleDriveDisconnect: () => Promise<GoogleDriveAuthStatus>;
  googleDrivePull: (
    folderName: string,
    existingTitlesLower: string[],
  ) => Promise<{ remoteJson: string | null; downloadedPdfs: PickedPdfInfo[] }>;
  googleDrivePush: (
    folderName: string,
    mergedJson: string,
    pdfPathsToUpload: Array<string | { filePath: string; title?: string }>,
  ) => Promise<{ uploadedPdfCount: number }>;
  openExternal: (url: string) => Promise<boolean>;
  onSyncFolderChanged: (callback: (folderPath: string) => void) => () => void;

  wifiGetStatus: () => Promise<WifiServerStatus>;
  wifiToggle: (enabled: boolean) => Promise<WifiServerStatus>;
  wifiRegeneratePin: () => Promise<WifiServerStatus>;
  wifiUpdateSnapshot: (
    docs: Array<{
      id: string;
      title: string;
      filePath: string;
      format?: 'PDF' | 'MARKDOWN';
      pageCount: number;
      currentPage: number;
      fileSizeBytes: number;
    }>,
    currentTitle: string | null,
    currentPage: number,
  ) => Promise<boolean>;
  wifiSendMergeResponse: (reqId: string, mergedJson: string) => Promise<boolean>;
  onWifiMergeRequest: (
    callback: (payload: { reqId: string; remoteBackupJson: string | null }) => void,
  ) => () => void;
  onWifiPdfReceived: (
    callback: (payload: PickedPdfInfo & { format?: 'PDF' | 'MARKDOWN'; openNow?: boolean; pageIndex?: number }) => void,
  ) => () => void;
  onWifiHandoffOpen: (
    callback: (payload: { title: string; pageIndex: number }) => void,
  ) => () => void;

  pickWatchedFolder: () => Promise<string | null>;
  setWatchedFolders: (folders: string[]) => Promise<boolean>;
  scanWatchedFolders: (folders: string[]) => Promise<PickedPdfInfo[]>;
  onWatchedFolderPdfs: (callback: (files: PickedPdfInfo[]) => void) => () => void;

  checkForUpdates: () => Promise<UpdateCheckResult>;

  ankiPickPackages: () => Promise<string[]>;
  ankiGetPendingFiles: () => Promise<string[]>;
  ankiImportPackage: (filePath: string) => Promise<AnkiImportResult>;
  ankiListDecks: () => Promise<AnkiDeckSummary[]>;
  ankiGetQueue: (deckId: string, mode: AnkiStudyMode, limit?: number) => Promise<AnkiStudyQueueResult>;
  ankiGetQuizChoices: (
    deckId: string,
    cardId: string,
    correctLabel: string,
  ) => Promise<AnkiQuizChoice[]>;
  ankiAnswerCard: (
    cardId: string,
    rating: AnkiRating,
    studyMode: AnkiStudyMode,
    durationMs: number,
  ) => Promise<AnkiAnswerResult>;
  ankiUndoReview: (
    cardId: string,
    reviewId: number,
    previousSnapshot: AnkiAnswerResult['previousSnapshot'],
  ) => Promise<boolean>;
  ankiToggleFlag: (cardId: string) => Promise<boolean>;
  ankiToggleSuspend: (cardId: string) => Promise<boolean>;
  ankiDeleteCard: (cardId: string) => Promise<boolean>;
  ankiResetDeck: (deckId: string) => Promise<number>;
  ankiDeleteDeck: (deckId: string) => Promise<boolean>;
  ankiCreateCard: (input: {
    deckName: string;
    front: string;
    back: string;
    tags?: string[];
    isCloze?: boolean;
  }) => Promise<AnkiCardView>;
  ankiBrowseCards: (filter: AnkiBrowseFilter) => Promise<AnkiBrowseResult>;
  ankiGetStats: () => Promise<AnkiStudyStats>;
  onAnkiImportProgress: (callback: (progress: AnkiImportProgress) => void) => () => void;
  onExternalAnkiPackages: (callback: (filePaths: string[]) => void) => () => void;
}

declare global {
  interface Window {
    lumenApi: LumenDesktopBridge;
  }
}
