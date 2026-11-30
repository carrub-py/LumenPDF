import type { LumenDatabaseState } from './lumen';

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

export interface LumenDesktopBridge {
  loadState: () => Promise<LumenDatabaseState | null>;
  saveState: (state: LumenDatabaseState) => Promise<boolean>;
  pickPdfs: () => Promise<PickedPdfInfo[]>;
  pickFolder: () => Promise<PickedPdfInfo[]>;
  pickImages: () => Promise<PickedImageInfo[]>;
  inspectFiles: (filePaths: string[]) => Promise<PickedPdfInfo[]>;
  getPathForDroppedFile: (file: File) => string;
  readPdfBytes: (filePath: string) => Promise<Uint8Array>;
  saveManagedPdf: (docId: string, bytes: Uint8Array) => Promise<{ filePath: string; fileSizeBytes: number }>;
  deleteManagedAssets: (docId: string, filePath?: string) => Promise<boolean>;
  saveThumbnail: (docId: string, dataUrl: string) => Promise<boolean>;
  readThumbnail: (docId: string) => Promise<string | null>;
  savePdfDialog: (defaultName: string, bytes: Uint8Array) => Promise<string | null>;
  saveTextDialog: (defaultName: string, content: string, ext: 'json' | 'md') => Promise<string | null>;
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
    pdfPathsToMirror: string[],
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
    pdfPathsToUpload: string[],
  ) => Promise<{ uploadedPdfCount: number }>;
  openExternal: (url: string) => Promise<boolean>;
  onSyncFolderChanged: (callback: (folderPath: string) => void) => () => void;
}

declare global {
  interface Window {
    lumenApi: LumenDesktopBridge;
  }
}
