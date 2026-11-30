import { app, BrowserWindow, dialog, ipcMain, screen, shell } from 'electron';
import * as fs from 'node:fs';
import * as path from 'node:path';
import { execFile } from 'node:child_process';
import {
  clearGoogleAuth,
  detectCloudFolders,
  getGoogleAuthStatus,
  googleDrivePull,
  googleDrivePush,
  pickSyncFolder,
  readSyncFolderRemote,
  startGoogleDriveOAuth,
  startWatchingSyncFolder,
  stopWatchingSyncFolder,
  writeSyncFolderMerged,
} from './driveSync';
import {
  getWifiServerStatus,
  regenerateWifiPin,
  resolvePendingWifiMerge,
  startWifiSyncServer,
  stopWifiSyncServer,
  updateWifiSnapshot,
  WifiDocSummary,
} from './wifiSync';
import {
  pickWatchedFolder,
  scanFoldersForPdfs,
  setWatchedFolders,
  stopAllWatchedFolders,
} from './watchedFolders';

let mainWindow: BrowserWindow | null = null;
const pendingLaunchFiles: string[] = [];

function collectCliPdfArgs(argv: string[]): string[] {
  return argv
    .slice(1)
    .filter((arg) => !arg.startsWith('-') && arg.toLowerCase().endsWith('.pdf') && fs.existsSync(arg));
}

function getUserDataDirs() {
  const base = app.getPath('userData');
  const pdfsDir = path.join(base, 'pdfs');
  const thumbsDir = path.join(base, 'thumbnails');
  fs.mkdirSync(pdfsDir, { recursive: true });
  fs.mkdirSync(thumbsDir, { recursive: true });
  return {
    dbPath: path.join(base, 'lumen-db.json'),
    pdfsDir,
    thumbsDir,
  };
}

interface SavedWindowState {
  x?: number;
  y?: number;
  width: number;
  height: number;
  isMaximized?: boolean;
}

function getWindowStatePath() {
  return path.join(app.getPath('userData'), 'window-state.json');
}

function loadSavedWindowState(): SavedWindowState {
  const fallback: SavedWindowState = { width: 1380, height: 880, isMaximized: false };
  try {
    const raw = fs.readFileSync(getWindowStatePath(), 'utf-8');
    const parsed = JSON.parse(raw) as Partial<SavedWindowState>;
    const width = Math.max(960, Math.min(4096, Number(parsed.width) || fallback.width));
    const height = Math.max(640, Math.min(2560, Number(parsed.height) || fallback.height));
    const state: SavedWindowState = { width, height, isMaximized: Boolean(parsed.isMaximized) };
    if (typeof parsed.x === 'number' && typeof parsed.y === 'number') {
      const display = screen.getDisplayMatching({ x: parsed.x, y: parsed.y, width, height });
      const wa = display.workArea;
      const visible =
        parsed.x + 120 > wa.x &&
        parsed.x < wa.x + wa.width - 120 &&
        parsed.y + 80 > wa.y &&
        parsed.y < wa.y + wa.height - 80;
      if (visible) {
        state.x = parsed.x;
        state.y = parsed.y;
      }
    }
    return state;
  } catch {
    return fallback;
  }
}

function saveWindowState(win: BrowserWindow) {
  try {
    const isMaximized = win.isMaximized();
    const bounds = isMaximized ? win.getNormalBounds() : win.getBounds();
    const payload: SavedWindowState = {
      x: bounds.x,
      y: bounds.y,
      width: bounds.width,
      height: bounds.height,
      isMaximized,
    };
    fs.writeFileSync(getWindowStatePath(), JSON.stringify(payload), 'utf-8');
  } catch {
    // Ignore non-critical window persistence errors
  }
}

function createWindow() {
  const iconPath = path.join(__dirname, '..', 'build', 'icon.png');
  const savedBounds = loadSavedWindowState();
  mainWindow = new BrowserWindow({
    x: savedBounds.x,
    y: savedBounds.y,
    width: savedBounds.width,
    height: savedBounds.height,
    minWidth: 960,
    minHeight: 640,
    backgroundColor: '#0F131B',
    title: 'LumenPDF Desktop',
    icon: fs.existsSync(iconPath) ? iconPath : undefined,
    autoHideMenuBar: true,
    webPreferences: {
      preload: path.join(__dirname, 'preload.cjs'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: false,
    },
  });

  if (savedBounds.isMaximized) {
    mainWindow.maximize();
  }

  let saveBoundsTimer: NodeJS.Timeout | null = null;
  const scheduleBoundsSave = () => {
    if (!mainWindow) return;
    if (saveBoundsTimer) clearTimeout(saveBoundsTimer);
    saveBoundsTimer = setTimeout(() => {
      if (mainWindow && !mainWindow.isDestroyed()) saveWindowState(mainWindow);
    }, 350);
  };
  mainWindow.on('resize', scheduleBoundsSave);
  mainWindow.on('move', scheduleBoundsSave);
  mainWindow.on('close', () => {
    if (mainWindow && !mainWindow.isDestroyed()) saveWindowState(mainWindow);
  });

  const devUrl = process.env.VITE_DEV_SERVER_URL;
  if (devUrl) {
    mainWindow.loadURL(devUrl);
  } else {
    mainWindow.loadFile(path.join(__dirname, '..', 'dist', 'index.html'));
  }

  mainWindow.on('closed', () => {
    mainWindow = null;
  });
}

function collectPdfsInFolder(dirPath: string, out: string[], maxFiles = 300) {
  if (out.length >= maxFiles) return;
  let entries: fs.Dirent[];
  try {
    entries = fs.readdirSync(dirPath, { withFileTypes: true });
  } catch {
    return;
  }
  for (const entry of entries) {
    if (out.length >= maxFiles) return;
    const full = path.join(dirPath, entry.name);
    if (entry.isDirectory()) {
      collectPdfsInFolder(full, out, maxFiles);
    } else if (entry.isFile() && entry.name.toLowerCase().endsWith('.pdf')) {
      out.push(full);
    }
  }
}

function fileInfoForPath(filePath: string) {
  const stat = fs.statSync(filePath);
  const parsed = path.parse(filePath);
  return {
    filePath,
    title: parsed.name,
    fileSizeBytes: stat.size,
  };
}

const gotLock = app.requestSingleInstanceLock();
if (!gotLock) {
  app.quit();
} else {
  pendingLaunchFiles.push(...collectCliPdfArgs(process.argv));

  app.on('second-instance', (_event, argv) => {
    const incoming = collectCliPdfArgs(argv);
    if (mainWindow) {
      if (mainWindow.isMinimized()) mainWindow.restore();
      mainWindow.focus();
      if (incoming.length > 0) {
        mainWindow.webContents.send('lumen:open-external-pdfs', incoming.map(fileInfoForPath));
      }
    }
  });

  app.whenReady().then(() => {
    createWindow();

    // --- State Persistence ---
    ipcMain.handle('lumen:load-state', () => {
      const { dbPath } = getUserDataDirs();
      if (!fs.existsSync(dbPath)) return null;
      try {
        return JSON.parse(fs.readFileSync(dbPath, 'utf-8'));
      } catch {
        return null;
      }
    });

    ipcMain.handle('lumen:save-state', (_event, state) => {
      const { dbPath } = getUserDataDirs();
      const tmp = `${dbPath}.tmp`;
      fs.writeFileSync(tmp, JSON.stringify(state), 'utf-8');
      fs.renameSync(tmp, dbPath);
      return true;
    });

    // --- File Pickers & Reading ---
    ipcMain.handle('lumen:pick-pdfs', async () => {
      const res = await dialog.showOpenDialog({
        title: 'Seleccionar archivos PDF',
        properties: ['openFile', 'multiSelections'],
        filters: [{ name: 'Documentos PDF', extensions: ['pdf'] }],
      });
      if (res.canceled) return [];
      return res.filePaths.filter((p) => fs.existsSync(p)).map(fileInfoForPath);
    });

    ipcMain.handle('lumen:pick-folder', async () => {
      const res = await dialog.showOpenDialog({
        title: 'Importar carpeta con PDFs',
        properties: ['openDirectory'],
      });
      if (res.canceled || !res.filePaths[0]) return [];
      const found: string[] = [];
      collectPdfsInFolder(res.filePaths[0], found, 300);
      return found.map(fileInfoForPath);
    });

    ipcMain.handle('lumen:pick-images', async () => {
      const res = await dialog.showOpenDialog({
        title: 'Seleccionar imágenes para convertir a PDF',
        properties: ['openFile', 'multiSelections'],
        filters: [{ name: 'Imágenes (PNG, JPG)', extensions: ['png', 'jpg', 'jpeg'] }],
      });
      if (res.canceled) return [];
      return res.filePaths.filter((p) => fs.existsSync(p)).map((p) => ({
        filePath: p,
        name: path.basename(p),
        bytes: new Uint8Array(fs.readFileSync(p)),
      }));
    });

    ipcMain.handle('lumen:inspect-files', (_event, filePaths: string[]) => {
      return filePaths
        .filter((p) => typeof p === 'string' && p.toLowerCase().endsWith('.pdf') && fs.existsSync(p))
        .map(fileInfoForPath);
    });

    ipcMain.handle('lumen:read-pdf-bytes', (_event, filePath: string) => {
      if (!filePath || !fs.existsSync(filePath)) {
        throw new Error('No se encontró el archivo PDF. Puede haberse movido o eliminado.');
      }
      return new Uint8Array(fs.readFileSync(filePath));
    });

    ipcMain.handle('lumen:save-managed-pdf', (_event, docId: string, bytes: Uint8Array) => {
      const { pdfsDir } = getUserDataDirs();
      const dest = path.join(pdfsDir, `${docId}.pdf`);
      fs.writeFileSync(dest, Buffer.from(bytes));
      return {
        filePath: dest,
        fileSizeBytes: bytes.byteLength,
      };
    });

    ipcMain.handle('lumen:delete-managed-assets', (_event, docId: string, filePath?: string) => {
      const { pdfsDir, thumbsDir } = getUserDataDirs();
      const thumbPath = path.join(thumbsDir, `${docId}.jpg`);
      if (fs.existsSync(thumbPath)) fs.unlinkSync(thumbPath);
      if (filePath && path.resolve(filePath).startsWith(path.resolve(pdfsDir)) && fs.existsSync(filePath)) {
        fs.unlinkSync(filePath);
      }
      return true;
    });

    // --- Thumbnails ---
    ipcMain.handle('lumen:save-thumbnail', (_event, docId: string, dataUrl: string) => {
      const { thumbsDir } = getUserDataDirs();
      const base64 = dataUrl.replace(/^data:image\/\w+;base64,/, '');
      fs.writeFileSync(path.join(thumbsDir, `${docId}.jpg`), Buffer.from(base64, 'base64'));
      return true;
    });

    ipcMain.handle('lumen:read-thumbnail', (_event, docId: string) => {
      const { thumbsDir } = getUserDataDirs();
      const thumbPath = path.join(thumbsDir, `${docId}.jpg`);
      if (!fs.existsSync(thumbPath)) return null;
      return `data:image/jpeg;base64,${fs.readFileSync(thumbPath).toString('base64')}`;
    });

    // --- Exports & Backups ---
    ipcMain.handle(
      'lumen:save-pdf-dialog',
      async (_event, defaultName: string, bytes: Uint8Array) => {
        const res = await dialog.showSaveDialog({
          title: 'Guardar archivo PDF',
          defaultPath: defaultName,
          filters: [{ name: 'Documento PDF', extensions: ['pdf'] }],
        });
        if (res.canceled || !res.filePath) return null;
        fs.writeFileSync(res.filePath, Buffer.from(bytes));
        return res.filePath;
      },
    );

    ipcMain.handle('lumen:save-text-dialog', async (_event, defaultName: string, content: string, ext: string) => {
      const res = await dialog.showSaveDialog({
        title: 'Guardar archivo',
        defaultPath: defaultName,
        filters: [
          ext === 'json'
            ? { name: 'Respaldo LumenPDF (.json)', extensions: ['json'] }
            : ext === 'csv'
              ? { name: 'Flashcards Anki (.csv)', extensions: ['csv'] }
              : { name: 'Resumen de notas (.md, .txt)', extensions: ['md', 'txt'] },
        ],
      });
      if (res.canceled || !res.filePath) return null;
      fs.writeFileSync(res.filePath, content, 'utf-8');
      return res.filePath;
    });

    ipcMain.handle('lumen:open-json-backup', async () => {
      const res = await dialog.showOpenDialog({
        title: 'Restaurar respaldo de LumenPDF (PC o Android)',
        properties: ['openFile'],
        filters: [{ name: 'Respaldo JSON', extensions: ['json'] }],
      });
      if (res.canceled || !res.filePaths[0]) return null;
      return fs.readFileSync(res.filePaths[0], 'utf-8');
    });

    ipcMain.handle('lumen:open-pdf-for-print', async (_event, suggestedName: string, bytes: Uint8Array) => {
      const safeName = suggestedName.replace(/[<>:"/\\|?*]+/g, '_').replace(/\.pdf$/i, '') || 'LumenPDF_print';
      const printDir = path.join(app.getPath('temp'), 'lumenpdf-print');
      fs.mkdirSync(printDir, { recursive: true });
      const target = path.join(printDir, `${safeName}_${Date.now()}.pdf`);
      fs.writeFileSync(target, Buffer.from(bytes));
      const errMsg = await shell.openPath(target);
      return errMsg === '';
    });

    ipcMain.handle('lumen:get-app-version', () => app.getVersion());

    // --- System Helpers ---
    ipcMain.handle('lumen:reveal-file', (_event, filePath: string) => {
      if (filePath && fs.existsSync(filePath)) {
        shell.showItemInFolder(filePath);
      }
      return true;
    });

    ipcMain.handle('lumen:toggle-fullscreen', () => {
      if (!mainWindow) return false;
      const next = !mainWindow.isFullScreen();
      mainWindow.setFullScreen(next);
      return next;
    });

    ipcMain.handle('lumen:get-pending-launch-files', () => {
      const files = pendingLaunchFiles.splice(0, pendingLaunchFiles.length);
      return files.filter((p) => fs.existsSync(p)).map(fileInfoForPath);
    });

    // --- Cloud & Google Drive Sync ---
    ipcMain.handle('lumen:detect-cloud-folders', () => detectCloudFolders());
    ipcMain.handle('lumen:pick-sync-folder', () => pickSyncFolder());
    ipcMain.handle('lumen:watch-sync-folder', (_event, folderPath: string | null) => {
      if (folderPath) startWatchingSyncFolder(folderPath, () => mainWindow);
      else stopWatchingSyncFolder();
      return true;
    });
    ipcMain.handle('lumen:read-sync-folder', (_event, folderPath: string) =>
      readSyncFolderRemote(folderPath),
    );
    ipcMain.handle(
      'lumen:write-sync-folder',
      (_event, folderPath: string, mergedJson: string, pdfPathsToMirror: string[]) =>
        writeSyncFolderMerged(folderPath, mergedJson, pdfPathsToMirror),
    );
    ipcMain.handle('lumen:gdrive-status', () => getGoogleAuthStatus());
    ipcMain.handle('lumen:gdrive-connect', (_event, clientId: string, clientSecret: string) =>
      startGoogleDriveOAuth(clientId, clientSecret),
    );
    ipcMain.handle('lumen:gdrive-disconnect', () => {
      clearGoogleAuth();
      return getGoogleAuthStatus();
    });
    ipcMain.handle('lumen:gdrive-pull', (_event, folderName: string, existingTitlesLower: string[]) =>
      googleDrivePull(folderName, existingTitlesLower),
    );
    ipcMain.handle(
      'lumen:gdrive-push',
      (_event, folderName: string, mergedJson: string, pdfPathsToUpload: string[]) =>
        googleDrivePush(folderName, mergedJson, pdfPathsToUpload),
    );
    ipcMain.handle('lumen:open-external', (_event, url: string) => {
      if (url.startsWith('https://')) shell.openExternal(url);
      return true;
    });

    // --- Direct Wi-Fi LAN Sync & Live Handoff ---
    ipcMain.handle('lumen:wifi-status', () => getWifiServerStatus());
    ipcMain.handle('lumen:wifi-toggle', async (_event, enabled: boolean) => {
      if (enabled) return startWifiSyncServer(() => mainWindow);
      return stopWifiSyncServer();
    });
    ipcMain.handle('lumen:wifi-regenerate-pin', () => {
      regenerateWifiPin();
      return getWifiServerStatus();
    });
    ipcMain.handle(
      'lumen:wifi-update-snapshot',
      (_event, docs: WifiDocSummary[], currentTitle: string | null, currentPage: number) => {
        updateWifiSnapshot(docs, currentTitle, currentPage);
        return true;
      },
    );
    ipcMain.handle('lumen:wifi-merge-response', (_event, reqId: string, mergedJson: string) => {
      resolvePendingWifiMerge(reqId, mergedJson);
      return true;
    });

    // --- Watched Local Folders (auto-import new PDFs) ---
    ipcMain.handle('lumen:pick-watched-folder', () => pickWatchedFolder());
    ipcMain.handle('lumen:set-watched-folders', (_event, folders: string[]) => {
      setWatchedFolders(folders, () => mainWindow);
      return true;
    });
    ipcMain.handle('lumen:scan-watched-folders', (_event, folders: string[]) =>
      scanFoldersForPdfs(folders),
    );

    // --- In-App GitHub Release Update Checker ---
    ipcMain.handle('lumen:check-updates', async () => {
      const currentVersion = app.getVersion();
      try {
        const resp = await fetch('https://api.github.com/repos/carrub-py/LumenPDF/releases/latest', {
          headers: { 'User-Agent': `LumenPDF-Desktop/${currentVersion}` },
        });
        if (!resp.ok) {
          return {
            ok: false,
            hasUpdate: false,
            currentVersion,
            latestVersion: currentVersion,
            releaseUrl: 'https://github.com/carrub-py/LumenPDF/releases',
            downloadUrl: null,
            error: resp.status === 404 ? 'Todavía no hay lanzamientos publicados en GitHub.' : `HTTP ${resp.status}`,
          };
        }
        const json = (await resp.json()) as {
          tag_name?: string;
          html_url?: string;
          assets?: Array<{ name?: string; browser_download_url?: string }>;
        };
        const latestVersion = (json.tag_name || currentVersion).replace(/^v/i, '');
        const parse = (v: string) => v.split('-')[0].split('.').map((n) => Number.parseInt(n, 10) || 0);
        const a = parse(latestVersion);
        const b = parse(currentVersion);
        let cmp = 0;
        for (let i = 0; i < Math.max(a.length, b.length, 3); i++) {
          if ((a[i] || 0) !== (b[i] || 0)) {
            cmp = (a[i] || 0) - (b[i] || 0);
            break;
          }
        }
        const setupAsset = (json.assets || []).find((as) =>
          (as.name || '').toLowerCase().endsWith('.exe'),
        );
        return {
          ok: true,
          hasUpdate: cmp > 0,
          currentVersion,
          latestVersion,
          releaseUrl: json.html_url || 'https://github.com/carrub-py/LumenPDF/releases/latest',
          downloadUrl: setupAsset?.browser_download_url || json.html_url || null,
          error: null,
        };
      } catch (err) {
        return {
          ok: false,
          hasUpdate: false,
          currentVersion,
          latestVersion: currentVersion,
          releaseUrl: 'https://github.com/carrub-py/LumenPDF/releases',
          downloadUrl: null,
          error: (err as Error).message,
        };
      }
    });

    // Optional Windows laptop WMI hardware brightness (gracefully no-ops on desktop monitors)
    ipcMain.handle('lumen:set-hardware-brightness', async (_event, percent: number) => {
      const clamped = Math.max(5, Math.min(100, Math.round(percent)));
      return new Promise<boolean>((resolve) => {
        execFile(
          'powershell.exe',
          [
            '-NoProfile',
            '-NonInteractive',
            '-Command',
            `(Get-WmiObject -Namespace root/WMI -Class WmiMonitorBrightnessMethods -ErrorAction Stop).WmiSetBrightness(1, ${clamped})`,
          ],
          { timeout: 1500, windowsHide: true },
          (err) => resolve(!err),
        );
      });
    });
  });

  app.on('window-all-closed', () => {
    stopWifiSyncServer();
    stopAllWatchedFolders();
    stopWatchingSyncFolder();
    app.quit();
  });
}
