import { app, BrowserWindow, dialog, ipcMain, shell } from 'electron';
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

function createWindow() {
  const iconPath = path.join(__dirname, '..', 'build', 'icon.png');
  mainWindow = new BrowserWindow({
    width: 1380,
    height: 880,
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
            : { name: 'Resumen de notas (.md, .txt)', extensions: ['md', 'txt'] },
        ],
      });
      if (res.canceled || !res.filePath) return null;
      fs.writeFileSync(res.filePath, content, 'utf-8');
      return res.filePath;
    });

    ipcMain.handle('lumen:open-json-backup', async () => {
      const res = await dialog.showOpenDialog({
        title: 'Restaurar respaldo de LumenPDF (PC o Redmi Pad)',
        properties: ['openFile'],
        filters: [{ name: 'Respaldo JSON', extensions: ['json'] }],
      });
      if (res.canceled || !res.filePaths[0]) return null;
      return fs.readFileSync(res.filePaths[0], 'utf-8');
    });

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
    app.quit();
  });
}
