import { contextBridge, ipcRenderer, webUtils } from 'electron';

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

contextBridge.exposeInMainWorld('lumenApi', {
  loadState: () => ipcRenderer.invoke('lumen:load-state'),
  saveState: (state: unknown) => ipcRenderer.invoke('lumen:save-state', state),
  pickPdfs: (): Promise<PickedPdfInfo[]> => ipcRenderer.invoke('lumen:pick-pdfs'),
  pickFolder: (): Promise<PickedPdfInfo[]> => ipcRenderer.invoke('lumen:pick-folder'),
  pickImages: (): Promise<PickedImageInfo[]> => ipcRenderer.invoke('lumen:pick-images'),
  inspectFiles: (filePaths: string[]): Promise<PickedPdfInfo[]> =>
    ipcRenderer.invoke('lumen:inspect-files', filePaths),
  getPathForDroppedFile: (file: File): string => {
    try {
      return webUtils.getPathForFile(file);
    } catch {
      return '';
    }
  },
  readPdfBytes: (filePath: string): Promise<Uint8Array> =>
    ipcRenderer.invoke('lumen:read-pdf-bytes', filePath),
  readTextFile: (filePath: string): Promise<string> =>
    ipcRenderer.invoke('lumen:read-text-file', filePath),
  saveManagedPdf: (docId: string, bytes: Uint8Array): Promise<{ filePath: string; fileSizeBytes: number }> =>
    ipcRenderer.invoke('lumen:save-managed-pdf', docId, bytes),
  deleteManagedAssets: (docId: string, filePath?: string) =>
    ipcRenderer.invoke('lumen:delete-managed-assets', docId, filePath),
  saveThumbnail: (docId: string, dataUrl: string) =>
    ipcRenderer.invoke('lumen:save-thumbnail', docId, dataUrl),
  readThumbnail: (docId: string): Promise<string | null> =>
    ipcRenderer.invoke('lumen:read-thumbnail', docId),
  savePdfDialog: (defaultName: string, bytes: Uint8Array): Promise<string | null> =>
    ipcRenderer.invoke('lumen:save-pdf-dialog', defaultName, bytes),
  saveTextDialog: (defaultName: string, content: string, ext: 'json' | 'md' | 'csv'): Promise<string | null> =>
    ipcRenderer.invoke('lumen:save-text-dialog', defaultName, content, ext),
  openJsonBackup: (): Promise<string | null> => ipcRenderer.invoke('lumen:open-json-backup'),
  openPdfBytesForPrint: (suggestedName: string, bytes: Uint8Array): Promise<boolean> =>
    ipcRenderer.invoke('lumen:open-pdf-for-print', suggestedName, bytes),
  getAppVersion: (): Promise<string> => ipcRenderer.invoke('lumen:get-app-version'),
  revealFile: (filePath: string) => ipcRenderer.invoke('lumen:reveal-file', filePath),
  toggleFullscreen: (): Promise<boolean> => ipcRenderer.invoke('lumen:toggle-fullscreen'),
  getPendingLaunchFiles: (): Promise<PickedPdfInfo[]> =>
    ipcRenderer.invoke('lumen:get-pending-launch-files'),
  setHardwareBrightness: (percent: number): Promise<boolean> =>
    ipcRenderer.invoke('lumen:set-hardware-brightness', percent),
  onExternalPdfs: (callback: (files: PickedPdfInfo[]) => void) => {
    const listener = (_event: Electron.IpcRendererEvent, files: PickedPdfInfo[]) => callback(files);
    ipcRenderer.on('lumen:open-external-pdfs', listener);
    return () => ipcRenderer.removeListener('lumen:open-external-pdfs', listener);
  },

  // Cloud & Google Drive Sync
  detectCloudFolders: () => ipcRenderer.invoke('lumen:detect-cloud-folders'),
  pickSyncFolder: (): Promise<string | null> => ipcRenderer.invoke('lumen:pick-sync-folder'),
  watchSyncFolder: (folderPath: string | null) =>
    ipcRenderer.invoke('lumen:watch-sync-folder', folderPath),
  readSyncFolder: (folderPath: string) => ipcRenderer.invoke('lumen:read-sync-folder', folderPath),
  writeSyncFolder: (
    folderPath: string,
    mergedJson: string,
    pdfPathsToMirror: Array<string | { filePath: string; title?: string }>,
  ) => ipcRenderer.invoke('lumen:write-sync-folder', folderPath, mergedJson, pdfPathsToMirror),
  googleDriveStatus: () => ipcRenderer.invoke('lumen:gdrive-status'),
  googleDriveConnect: (clientId: string, clientSecret: string) =>
    ipcRenderer.invoke('lumen:gdrive-connect', clientId, clientSecret),
  googleDriveDisconnect: () => ipcRenderer.invoke('lumen:gdrive-disconnect'),
  googleDrivePull: (folderName: string, existingTitlesLower: string[]) =>
    ipcRenderer.invoke('lumen:gdrive-pull', folderName, existingTitlesLower),
  googleDrivePush: (
    folderName: string,
    mergedJson: string,
    pdfPathsToUpload: Array<string | { filePath: string; title?: string }>,
  ) => ipcRenderer.invoke('lumen:gdrive-push', folderName, mergedJson, pdfPathsToUpload),
  openExternal: (url: string) => ipcRenderer.invoke('lumen:open-external', url),
  onSyncFolderChanged: (callback: (folderPath: string) => void) => {
    const listener = (_event: Electron.IpcRendererEvent, fp: string) => callback(fp);
    ipcRenderer.on('lumen:sync-folder-changed', listener);
    return () => ipcRenderer.removeListener('lumen:sync-folder-changed', listener);
  },

  // Wi-Fi Local Direct Sync & Handoff
  wifiGetStatus: () => ipcRenderer.invoke('lumen:wifi-status'),
  wifiToggle: (enabled: boolean) => ipcRenderer.invoke('lumen:wifi-toggle', enabled),
  wifiRegeneratePin: () => ipcRenderer.invoke('lumen:wifi-regenerate-pin'),
  wifiUpdateSnapshot: (docs: unknown[], currentTitle: string | null, currentPage: number) =>
    ipcRenderer.invoke('lumen:wifi-update-snapshot', docs, currentTitle, currentPage),
  wifiSendMergeResponse: (reqId: string, mergedJson: string) =>
    ipcRenderer.invoke('lumen:wifi-merge-response', reqId, mergedJson),
  onWifiMergeRequest: (callback: (payload: { reqId: string; remoteBackupJson: string | null }) => void) => {
    const listener = (
      _event: Electron.IpcRendererEvent,
      payload: { reqId: string; remoteBackupJson: string | null },
    ) => callback(payload);
    ipcRenderer.on('lumen:wifi-merge-request', listener);
    return () => ipcRenderer.removeListener('lumen:wifi-merge-request', listener);
  },
  onWifiPdfReceived: (
    callback: (payload: PickedPdfInfo & { openNow?: boolean; pageIndex?: number }) => void,
  ) => {
    const listener = (
      _event: Electron.IpcRendererEvent,
      payload: PickedPdfInfo & { openNow?: boolean; pageIndex?: number },
    ) => callback(payload);
    ipcRenderer.on('lumen:wifi-pdf-received', listener);
    return () => ipcRenderer.removeListener('lumen:wifi-pdf-received', listener);
  },
  onWifiHandoffOpen: (callback: (payload: { title: string; pageIndex: number }) => void) => {
    const listener = (
      _event: Electron.IpcRendererEvent,
      payload: { title: string; pageIndex: number },
    ) => callback(payload);
    ipcRenderer.on('lumen:wifi-handoff-open', listener);
    return () => ipcRenderer.removeListener('lumen:wifi-handoff-open', listener);
  },

  // Watched Local Folders
  pickWatchedFolder: (): Promise<string | null> => ipcRenderer.invoke('lumen:pick-watched-folder'),
  setWatchedFolders: (folders: string[]) => ipcRenderer.invoke('lumen:set-watched-folders', folders),
  scanWatchedFolders: (folders: string[]): Promise<PickedPdfInfo[]> =>
    ipcRenderer.invoke('lumen:scan-watched-folders', folders),
  onWatchedFolderPdfs: (callback: (files: PickedPdfInfo[]) => void) => {
    const listener = (_event: Electron.IpcRendererEvent, files: PickedPdfInfo[]) => callback(files);
    ipcRenderer.on('lumen:watched-folder-pdfs', listener);
    return () => ipcRenderer.removeListener('lumen:watched-folder-pdfs', listener);
  },

  // In-app Update Checker
  checkForUpdates: () => ipcRenderer.invoke('lumen:check-updates'),

  // Anki Studio (.apkg / .colpkg streaming import + disk-backed SQLite SRS)
  ankiPickPackages: (): Promise<string[]> => ipcRenderer.invoke('lumen:anki-pick-package'),
  ankiGetPendingFiles: (): Promise<string[]> => ipcRenderer.invoke('lumen:anki-pending-files'),
  ankiImportPackage: (filePath: string) => ipcRenderer.invoke('lumen:anki-import-package', filePath),
  ankiListDecks: () => ipcRenderer.invoke('lumen:anki-list-decks'),
  ankiGetQueue: (deckId: string, mode: string, limit?: number) =>
    ipcRenderer.invoke('lumen:anki-get-queue', deckId, mode, limit),
  ankiGetQuizChoices: (deckId: string, cardId: string, correctLabel: string) =>
    ipcRenderer.invoke('lumen:anki-get-quiz-choices', deckId, cardId, correctLabel),
  ankiAnswerCard: (cardId: string, rating: number, studyMode: string, durationMs: number) =>
    ipcRenderer.invoke('lumen:anki-answer-card', cardId, rating, studyMode, durationMs),
  ankiUndoReview: (cardId: string, reviewId: number, previousSnapshot: unknown) =>
    ipcRenderer.invoke('lumen:anki-undo-review', cardId, reviewId, previousSnapshot),
  ankiToggleFlag: (cardId: string) => ipcRenderer.invoke('lumen:anki-toggle-flag', cardId),
  ankiToggleSuspend: (cardId: string) => ipcRenderer.invoke('lumen:anki-toggle-suspend', cardId),
  ankiDeleteCard: (cardId: string) => ipcRenderer.invoke('lumen:anki-delete-card', cardId),
  ankiResetDeck: (deckId: string) => ipcRenderer.invoke('lumen:anki-reset-deck', deckId),
  ankiDeleteDeck: (deckId: string) => ipcRenderer.invoke('lumen:anki-delete-deck', deckId),
  ankiCreateCard: (input: {
    deckName: string;
    front: string;
    back: string;
    tags?: string[];
    isCloze?: boolean;
  }) => ipcRenderer.invoke('lumen:anki-create-card', input),
  ankiBrowseCards: (filter: unknown) => ipcRenderer.invoke('lumen:anki-browse-cards', filter),
  ankiGetStats: () => ipcRenderer.invoke('lumen:anki-get-stats'),
  onAnkiImportProgress: (callback: (progress: unknown) => void) => {
    const listener = (_event: Electron.IpcRendererEvent, progress: unknown) => callback(progress);
    ipcRenderer.on('lumen:anki-import-progress', listener);
    return () => ipcRenderer.removeListener('lumen:anki-import-progress', listener);
  },
  onExternalAnkiPackages: (callback: (filePaths: string[]) => void) => {
    const listener = (_event: Electron.IpcRendererEvent, filePaths: string[]) => callback(filePaths);
    ipcRenderer.on('lumen:open-external-anki', listener);
    return () => ipcRenderer.removeListener('lumen:open-external-anki', listener);
  },
});
