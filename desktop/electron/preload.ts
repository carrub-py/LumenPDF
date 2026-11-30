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
  saveTextDialog: (defaultName: string, content: string, ext: 'json' | 'md'): Promise<string | null> =>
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
  writeSyncFolder: (folderPath: string, mergedJson: string, pdfPathsToMirror: string[]) =>
    ipcRenderer.invoke('lumen:write-sync-folder', folderPath, mergedJson, pdfPathsToMirror),
  googleDriveStatus: () => ipcRenderer.invoke('lumen:gdrive-status'),
  googleDriveConnect: (clientId: string, clientSecret: string) =>
    ipcRenderer.invoke('lumen:gdrive-connect', clientId, clientSecret),
  googleDriveDisconnect: () => ipcRenderer.invoke('lumen:gdrive-disconnect'),
  googleDrivePull: (folderName: string, existingTitlesLower: string[]) =>
    ipcRenderer.invoke('lumen:gdrive-pull', folderName, existingTitlesLower),
  googleDrivePush: (folderName: string, mergedJson: string, pdfPathsToUpload: string[]) =>
    ipcRenderer.invoke('lumen:gdrive-push', folderName, mergedJson, pdfPathsToUpload),
  openExternal: (url: string) => ipcRenderer.invoke('lumen:open-external', url),
  onSyncFolderChanged: (callback: (folderPath: string) => void) => {
    const listener = (_event: Electron.IpcRendererEvent, fp: string) => callback(fp);
    ipcRenderer.on('lumen:sync-folder-changed', listener);
    return () => ipcRenderer.removeListener('lumen:sync-folder-changed', listener);
  },
});
