import { BrowserWindow, dialog } from 'electron';
import * as fs from 'node:fs';
import * as path from 'node:path';

export interface WatchedPdfInfo {
  filePath: string;
  title: string;
  fileSizeBytes: number;
}

const activeWatchers = new Map<string, fs.FSWatcher>();
const debounceTimers = new Map<string, NodeJS.Timeout>();

export async function pickWatchedFolder(): Promise<string | null> {
  const res = await dialog.showOpenDialog({
    title: 'Elegí una carpeta para vigilar automáticamente (ej. Descargas o Facultad)',
    properties: ['openDirectory'],
  });
  if (res.canceled || !res.filePaths[0]) return null;
  return res.filePaths[0];
}

function isWatchedDocFile(name: string): boolean {
  const lower = name.toLowerCase();
  return lower.endsWith('.pdf') || lower.endsWith('.md') || lower.endsWith('.markdown') || lower.endsWith('.mdown');
}

export function scanFoldersForPdfs(folders: string[], maxPerFolder = 150): WatchedPdfInfo[] {
  const found: WatchedPdfInfo[] = [];
  for (const folder of folders) {
    if (!folder || !fs.existsSync(folder)) continue;
    let entries: fs.Dirent[] = [];
    try {
      entries = fs.readdirSync(folder, { withFileTypes: true });
    } catch {
      continue;
    }
    let count = 0;
    for (const e of entries) {
      if (count >= maxPerFolder) break;
      if (e.isFile() && isWatchedDocFile(e.name)) {
        const full = path.join(folder, e.name);
        try {
          const stat = fs.statSync(full);
          if (stat.size > 0) {
            found.push({
              filePath: full,
              title: path.parse(full).name,
              fileSizeBytes: stat.size,
            });
            count++;
          }
        } catch {
          // ignore
        }
      }
    }
  }
  return found;
}

export function stopAllWatchedFolders() {
  for (const w of activeWatchers.values()) {
    try {
      w.close();
    } catch {
      // ignore
    }
  }
  activeWatchers.clear();
  for (const t of debounceTimers.values()) {
    clearTimeout(t);
  }
  debounceTimers.clear();
}

export function setWatchedFolders(folders: string[], getWindow: () => BrowserWindow | null) {
  stopAllWatchedFolders();
  const unique = Array.from(new Set(folders.filter((f) => f && fs.existsSync(f))));
  for (const folder of unique) {
    try {
      const watcher = fs.watch(folder, { persistent: false }, (_eventType, filename) => {
        if (!filename || !isWatchedDocFile(filename)) return;
        const full = path.join(folder, filename);
        const existingTimer = debounceTimers.get(full);
        if (existingTimer) clearTimeout(existingTimer);

        debounceTimers.set(
          full,
          setTimeout(() => {
            debounceTimers.delete(full);
            if (!fs.existsSync(full)) return;
            try {
              const stat = fs.statSync(full);
              if (stat.size <= 0) return;
              const info: WatchedPdfInfo = {
                filePath: full,
                title: path.parse(full).name,
                fileSizeBytes: stat.size,
              };
              const win = getWindow();
              if (win && !win.isDestroyed()) {
                win.webContents.send('lumen:watched-folder-pdfs', [info]);
              }
            } catch {
              // ignore transient lock while browser finishes downloading
            }
          }, 1500),
        );
      });
      watcher.on('error', () => {
        // Gracefully ignore disconnected USB/network/cloud drive watcher errors
      });
      activeWatchers.set(folder, watcher);
    } catch {
      // Ignore inaccessible folder
    }
  }
}
